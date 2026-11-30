"""分诊核心逻辑：检索相似案例 → LLM 受限分类 → 三信号置信度 → 候选/证据/降级。

链路位置：api/triage.py → triage() → retrieve("gamebug_bugcase") → LLM → TriageResponse。

设计要点（对应设计文档 7.2~7.6）：
- retrieve 直接复用现有混合检索（向量 + BM25 → RRF → rerank），只换 collection 名。
- score_threshold 传 None：Top-k 截断即可，避免 rerank 分数与降级分数尺度不一致的坑。
- LLM 必须非流式（输出一次性 JSON），故本模块自建 ChatOpenAI 实例，
  不改 agent/llm.py 里那个 streaming=True 的实例——否则会破坏 /chat/stream。
- 置信度 = 0.6*llm_p + 0.3*sim_top1 + 0.1*vote_ratio，只决定队列排序，不自动确认。
- 降级矩阵：rerank 失败由 retrieve 内部兜底；LLM 失败重试 1 次再兜底证据多数分类；
  检索/Milvus 失败则证据为空继续 LLM；全失败返回 OTHER + degraded + HIGH。

坑：LLM 可能输出不存在的 code，必须校验在请求分类白名单内；
JSON 解析失败不能抛异常打断工单提交，要吞掉并兜底。
"""

import logging
import os
import uuid

from langchain_openai import ChatOpenAI

from ..retrieval.retriever import retrieve
from ..common.trace import set_request_id, get_request_id
from .schemas import TriageRequest, TriageResponse, Candidate, Evidence
from .prompt import build_user_prompt, SYSTEM_RULES, parse_llm_json

logger = logging.getLogger("gamebug_triage")

# 非流式 LLM 实例：与 agent/llm.py 的 streaming 实例隔离，专供分诊输出一次性 JSON。
# temperature=0 保证分类稳定；max_retries=0 避免LangGraph默认重试拖慢同步链路（我们自己重试1次）。
_triage_llm = ChatOpenAI(
    model=os.getenv("MODEL_NAME"),
    api_key=os.getenv("OPENAI_API_KEY"),
    base_url=os.getenv("OPENAI_BASE_URL"),
    streaming=False,
    temperature=0,
    max_retries=0,
    timeout=120,
)

# 案例库 collection 名：与知识库 gamebug_kb 隔离
CASE_COLLECTION = "gamebug_bugcase"


async def triage(request: TriageRequest) -> TriageResponse:
    """对一条工单做 AI 分诊。

    <p>参数来源：api/triage.py 转发的 TriageRequest（工单文本 + 全量分类 + 版本号）。

    <p>关键行为：
    <ol>
      <li>设置 traceId，日志串联全链路；</li>
      <li>retrieve 检索 Top-5 案例（hybrid=True，score_threshold=None）；</li>
      <li>拼 prompt → LLM 输出 JSON → 解析 + 白名单校验；</li>
      <li>LLM 失败重试 1 次，再失败用证据多数分类兜底；</li>
      <li>三信号算置信度 → priority；组装 candidates/evidence。</li>
    </ol>

    <p>异常/边界：检索失败证据为空继续 LLM；LLM 全失败返回 OTHER + degraded + HIGH，
    绝不抛异常打断 Java 的工单提交。

    参数:
        request: 分诊请求。
    返回:
        TriageResponse，Java 据此回写 ai_* 字段。
    """
    rid = uuid.uuid4().hex[:12]
    set_request_id(rid)
    logger.info("[trace=%s] triage start ticket=%s categories=%d", rid, request.ticketNo, len(request.categories))

    # ① 检索相似案例：失败不中断，证据为空继续走 LLM
    cases = await _safe_retrieve(request.title + "\n" + request.content, rid)
    logger.info("[trace=%s] retrieve done hits=%d", rid, len(cases))

    # ② LLM 分类：最多 2 次（首次 + 重试 1 次）
    parsed = await _call_llm_with_retry(request, cases, rid)
    degraded = parsed is None
    if degraded:
        # LLM 全失败：用证据里同分类占比最高的兜底，无证据则 OTHER
        code = _majority_code(cases, request)
        parsed = {"categoryCode": code, "confidence": 0.1, "reason": "LLM 不可用，按相似案例多数分类兜底"}
        logger.warning("[trace=%s] LLM failed, fallback code=%s", rid, code)

    # ③ 白名单校验：LLM 给的 code 不在分类里就归 OTHER
    valid_codes = {c.code for c in request.categories}
    code = parsed.get("categoryCode")
    if code not in valid_codes:
        logger.warning("[trace=%s] LLM code=%s not in whitelist, fallback OTHER", rid, code)
        code = "OTHER"
        degraded = True

    category_name = next((c.name for c in request.categories if c.code == code), code)

    # ④ 三信号置信度
    llm_p = _to_float(parsed.get("confidence"), 0.0)
    sim_top1 = _to_float(cases[0].get("score")) if cases else 0.0
    vote_ratio = _vote_ratio(cases, code)
    score = 0.6 * llm_p + 0.3 * sim_top1 + 0.1 * vote_ratio
    priority = _priority(score, sim_top1, code, degraded)

    # ⑤ 候选与证据
    candidates = _build_candidates(cases, code, valid_codes)
    evidence = _build_evidence(cases)

    logger.info("[trace=%s] triage done code=%s score=%.3f priority=%s degraded=%s",
                rid, code, score, priority, degraded)
    return TriageResponse(
        categoryCode=code,
        categoryName=category_name,
        confidence=round(score, 4),
        priority=priority,
        reason=str(parsed.get("reason") or "")[:500],
        candidates=candidates,
        evidence=evidence,
        degraded=degraded,
    )


async def _safe_retrieve(query: str, rid: str) -> list[dict]:
    """包一层 retrieve，任何异常都吞掉返回空列表——检索挂了不能阻断工单提交。"""
    try:
        return await retrieve(
            query,
            CASE_COLLECTION,
            k=5,
            recall_k=20,
            hybrid=True,
            score_threshold=None,   # Top-k 截断即可，不过滤（尺度坑）
        )
    except Exception as e:
        logger.warning("[trace=%s] retrieve failed: %s", rid, repr(e))
        return []


async def _call_llm_with_retry(request: TriageRequest, cases: list[dict], rid: str) -> dict | None:
    """调 LLM 拿 JSON，解析失败重试 1 次；仍失败返回 None 由上层兜底。"""
    prompt = build_user_prompt(request, cases)
    for attempt in range(2):
        try:
            reply = await _triage_llm.ainvoke([
                {"role": "system", "content": SYSTEM_RULES},
                {"role": "user", "content": prompt},
            ])
            text = reply.content if isinstance(reply.content, str) else str(reply.content)
            parsed = parse_llm_json(text)
            if parsed is not None:
                return parsed
            logger.warning("[trace=%s] LLM json parse failed, attempt=%d", rid, attempt + 1)
        except Exception as e:
            logger.warning("[trace=%s] LLM call failed, attempt=%d: %s", rid, attempt + 1, repr(e))
    return None


def _majority_code(cases: list[dict], request: TriageRequest) -> str:
    """证据里同分类占比最高的 code；无证据返回 OTHER。"""
    from collections import Counter
    valid = {c.code for c in request.categories}
    votes = Counter(
        c.get("category_code") or c.get("categoryCode")
        for c in cases
        if (c.get("category_code") or c.get("categoryCode")) in valid
    )
    return votes.most_common(1)[0][0] if votes else "OTHER"


def _vote_ratio(cases: list[dict], code: str) -> float:
    """Top-5 证据中与预测同分类的占比。"""
    if not cases:
        return 0.0
    same = sum(
        1 for c in cases
        if (c.get("category_code") or c.get("categoryCode")) == code
    )
    return same / len(cases)


def _priority(score: float, sim_top1: float, code: str, degraded: bool) -> str:
    """置信度只决定队列排序：高置信 + 高相似才 HIGH；低置信/OTHER/降级也是 HIGH（标红优先人工看）。"""
    if degraded or code == "OTHER" or score < 0.5:
        return "HIGH"
    if score >= 0.8 and sim_top1 >= 0.55:
        return "HIGH"
    return "NORMAL"


def _build_candidates(cases: list[dict], predicted: str, valid: set[str]) -> list[Candidate]:
    """按证据分类聚合取 Top-3 候选，注入预测分类。"""
    from collections import defaultdict
    scores: dict[str, list[float]] = defaultdict(list)
    for c in cases:
        code = c.get("category_code") or c.get("categoryCode")
        if code in valid:
            scores[code].append(_to_float(c.get("score"), 0.0))
    if predicted in valid:
        scores.setdefault(predicted, [])
    ranked = sorted(
        scores.items(),
        key=lambda kv: (max(kv[1]) if kv[1] else 0.0),
        reverse=True,
    )[:3]
    return [
        Candidate(code=code, score=round(max(vals) if vals else 0.0, 4))
        for code, vals in ranked
    ]


def _build_evidence(cases: list[dict]) -> list[Evidence]:
    """把检索命中转成前端可展示的证据（caseId / 摘要 / 相似度）。"""
    out = []
    for c in cases:
        case_id = str(c.get("case_id") or c.get("caseId") or "")
        snippet = (c.get("content") or "")[:200]
        out.append(Evidence(caseId=case_id, snippet=snippet,
                            similarity=round(_to_float(c.get("score"), 0.0), 4)))
    return out


def _to_float(value, default: float = 0.0) -> float:
    """安全转 float：None / 非法值回落 default。"""
    try:
        return float(value)
    except (TypeError, ValueError):
        return default
