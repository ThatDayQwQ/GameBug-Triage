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
from pymilvus import MilvusClient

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

# 两个检索目标集合名：与对话助手的 tool 保持一致
# gamebug_bugcase：历史 Bug 案例（种子案例 + 管理员纠正后回流的新案例）
# gamebug_spec：Bug 分类判定规范（运营/策划维护的判定手册，经知识库文档页上传）
CASE_COLLECTION = "gamebug_bugcase"
SPEC_COLLECTION = "gamebug_spec"


async def triage(request: TriageRequest) -> TriageResponse:
    """对一条工单做 AI 分诊：检索案例与规范 → LLM 受限分类 → 三信号置信度。

    行为分六步：
        1. 生成 traceId 并写入 contextvars，让本次分诊的所有日志可串联；
        2. 用「标题 + 正文」检索 Top-5 相似案例（gamebug_bugcase，判例证据）；
        3. 用同一个 query 检索 Top-3 分类规范（gamebug_spec，法条依据）；
        4. 拼 prompt 调 LLM 拿 JSON，解析失败重试 1 次，全失败则按证据多数分类兜底；
        5. 校验 LLM 给的 code 是否在请求的分类白名单内，不在则归 OTHER；
        6. 算置信度 0.6*llm + 0.3*相似度 + 0.1*投票比，推出 priority，组装候选与证据。

    Args:
        request: 分诊请求。由 Java `AgentServiceImpl.triage` 序列化而来，含：
            - ticketNo: 工单号，仅用于日志串联，不参与分类；
            - title/content: 工单原文，分类的主要依据；
            - platform/appVersion: 平台与版本，进 prompt 作为场景信息；
            - playerCategoryCode: 玩家自报分类，prompt 里标注为低可信参考；
            - taxonomyVersion: 分类体系版本，仅随响应透传，Python 不用它做判断；
            - categories: 全量启用分类卡（26 叶子 + OTHER），同时充当 code 白名单。

    Returns:
        TriageResponse，Java 据此回写 bug_ticket 的 ai_* 字段。降级时
        categoryCode 为 OTHER 或证据多数分类、degraded=True、priority=HIGH。

    Note:
        本函数不抛异常给调用方——检索/LLM/解析的失败都在内部消化成降级结果，
        因为 Java 侧 `FeedbackServiceImpl` 依赖「Python 总能返回」来保证工单不丢。
    """
    rid = uuid.uuid4().hex[:12]
    set_request_id(rid)
    logger.info("[trace=%s] triage start ticket=%s categories=%d", rid, request.ticketNo, len(request.categories))

    # ① 检索相似案例：失败不中断，证据为空继续走 LLM
    cases = await _safe_retrieve(request.title + "\n" + request.content, rid)
    logger.info("[trace=%s] case retrieve done hits=%d", rid, len(cases))

    # ①.5 检索分类规范：与案例并行取用，失败同样不中断（规范库可能还没上传文档）
    specs = await _safe_retrieve_spec(request.title + "\n" + request.content, rid)
    logger.info("[trace=%s] spec retrieve done hits=%d", rid, len(specs))

    # ② LLM 分类：最多 2 次（首次 + 重试 1 次）
    parsed = await _call_llm_with_retry(request, cases, specs, rid)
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
    """包一层 retrieve，任何异常都吞掉返回空列表——检索挂了不能阻断工单提交。

    Args:
        query: 检索用的自然语言查询串，调用方传「工单标题 + 换行 + 正文」。
        rid: 当前请求的 traceId，仅用于日志前缀，不参与检索。

    Returns:
        混合检索命中的案例列表，每项含 content / score / case_id / category_code 等键；
        检索失败或 Milvus 不可用时返回空列表（不抛异常）。
    """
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
        logger.warning("[trace=%s] case retrieve failed: %s", rid, repr(e))
        return []


async def _safe_retrieve_spec(query: str, rid: str) -> list[dict]:
    """检索「Bug 分类判定规范」，任何异常都吞掉返回空列表。

    规范库 gamebug_spec 可能还没上传任何文档（运营尚未提供判定手册），
    此时 Milvus 集合不存在，retrieve 会抛异常——必须降级为空证据，
    不能因此让整条分诊链路失败。

    这里先用 MilvusClient 探测集合是否存在再检索：直接调 retrieve 时，
    pymilvus 内部会先打一条 `_log_rpc_error` 的 ERROR + Traceback 到日志，
    虽然被我们的 except 捕获了，但日志看着像真出故障，容易误导排查。

    Args:
        query: 检索用的自然语言查询串，与案例检索用同一个（标题 + 正文）。
        rid: 当前请求的 traceId，仅用于日志前缀。

    Returns:
        命中的规范条文列表，每项含 content / score / file_name；
        规范库不存在或检索失败时返回空列表（不抛异常）。
    """
    try:
        # 探测集合是否存在：不存在时静默返回，避免 pymilvus 打误导性 ERROR 日志
        if not _collection_exists(SPEC_COLLECTION):
            logger.info("[trace=%s] spec collection %s not ready, skip", rid, SPEC_COLLECTION)
            return []
        return await retrieve(
            query,
            SPEC_COLLECTION,
            k=3,                    # 规范条文占 token 多，取 3 条足够
            recall_k=20,
            hybrid=True,
            score_threshold=None,   # Top-k 截断即可，不过滤（尺度坑）
        )
    except Exception as e:
        logger.warning("[trace=%s] spec retrieve failed: %s", rid, repr(e))
        return []


def _collection_exists(collection_name: str) -> bool:
    """探测 Milvus 集合是否存在（避免对不存在的库检索时刷误导性 ERROR 日志）。

    Args:
        collection_name: 要探测的集合名，如 "gamebug_spec"。

    Returns:
        集合存在返回 True；Milvus 连不上或探测异常时返回 False（按不存在处理，
        让调用方走空证据降级路径）。
    """
    try:
        client = MilvusClient(uri=os.getenv("MILVUS_URI"))
        return client.has_collection(collection_name)
    except Exception:
        return False


async def _call_llm_with_retry(request: TriageRequest, cases: list[dict], specs: list[dict], rid: str) -> dict | None:
    """调 LLM 拿 JSON，解析失败重试 1 次；仍失败返回 None 由上层兜底。

    Args:
        request: 分诊请求，提供分类卡与工单原文，用于拼 prompt。
        cases: `_safe_retrieve` 返回的相似案例，作为 prompt 里的判例证据。
        specs: `_safe_retrieve_spec` 返回的分类规范条文，作为 prompt 里的法条依据；
            规范库为空时传空列表，prompt 会标注「无规范条文」。
        rid: 当前请求的 traceId，仅用于日志前缀。

    Returns:
        LLM 输出的 dict（至少含 categoryCode，可能含 confidence/reason），
        解析成功即返回；两次尝试都失败（网络异常或 JSON 非法）返回 None。
    """
    prompt = build_user_prompt(request, cases, specs)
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
    """证据里同分类占比最高的 code；无证据返回 OTHER。

    Args:
        cases: 检索命中的案例列表，按 metadata 里的 category_code 投票。
        request: 分诊请求，只用它的 categories 做白名单——投票结果必须落在合法分类内。

    Returns:
        得票最高的分类 code；证据为空或所有 code 都不在合法分类内时返回 "OTHER"。
    """
    from collections import Counter
    valid = {c.code for c in request.categories}
    votes = Counter(
        c.get("category_code") or c.get("categoryCode")
        for c in cases
        if (c.get("category_code") or c.get("categoryCode")) in valid
    )
    return votes.most_common(1)[0][0] if votes else "OTHER"


def _vote_ratio(cases: list[dict], code: str) -> float:
    """Top-5 证据中与预测同分类的占比。

    Args:
        cases: 检索命中的案例列表。
        code: 本次预测的分类 code，用来统计有多少条证据与它同类。

    Returns:
        0.0~1.0 的比值；证据为空时返回 0.0。
    """
    if not cases:
        return 0.0
    same = sum(
        1 for c in cases
        if (c.get("category_code") or c.get("categoryCode")) == code
    )
    return same / len(cases)


def _priority(score: float, sim_top1: float, code: str, degraded: bool) -> str:
    """置信度只决定队列排序：高置信 + 高相似才 HIGH；低置信/OTHER/降级也是 HIGH（标红优先人工看）。

    Args:
        score: 三信号融合后的置信度（0~1）。
        sim_top1: Top-1 证据的 rerank 相似度（0~1），用于避免「LLM 自信但无证据支撑」被判成 HIGH。
        code: 预测的分类 code，为 "OTHER" 时一律 HIGH（兜底分类需要人看）。
        degraded: 是否降级（检索/LLM 有环节失败），降级时一律 HIGH。

    Returns:
        "HIGH" / "NORMAL" / "LOW" 之一；当前实现只会返回 HIGH 或 NORMAL。
    """
    if degraded or code == "OTHER" or score < 0.5:
        return "HIGH"
    if score >= 0.8 and sim_top1 >= 0.55:
        return "HIGH"
    return "NORMAL"


def _build_candidates(cases: list[dict], predicted: str, valid: set[str]) -> list[Candidate]:
    """按证据分类聚合取 Top-3 候选，注入预测分类。

    Args:
        cases: 检索命中的案例列表，按各自的 category_code 分组、取组内最高分作为该分类得分。
        predicted: 本次预测的分类 code；即使它没出现在证据里也强制放进候选列表，
            保证前端「候选」里总能看到最终结论。
        valid: 合法分类 code 集合（来自请求的 categories），过滤掉不在白名单的脏 code。

    Returns:
        Top-3 的 Candidate 列表，按分数倒序；证据为空且 predicted 合法时返回单条 predicted（score=0）。
    """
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
    """把检索命中转成前端可展示的证据（caseId / 摘要 / 相似度）。

    Args:
        cases: 检索命中的案例列表，每项含 content / score / case_id（或 caseId）。

    Returns:
        Evidence 列表，snippet 截取正文前 200 字避免响应体过大；
        caseId 缺失时填空串，similarity 取该案例的 rerank 分数。
    """
    out = []
    for c in cases:
        case_id = str(c.get("case_id") or c.get("caseId") or "")
        snippet = (c.get("content") or "")[:200]
        out.append(Evidence(caseId=case_id, snippet=snippet,
                            similarity=round(_to_float(c.get("score"), 0.0), 4)))
    return out


def _to_float(value, default: float = 0.0) -> float:
    """安全转 float：None / 非法值回落 default。

    Args:
        value: 待转换的值，可能来自 LLM 输出的字符串、检索结果的 float、或 None。
        default: 转换失败时的兜底值，默认 0.0。

    Returns:
        转换后的 float；无法转换时返回 default。
    """
    try:
        return float(value)
    except (TypeError, ValueError):
        return default
