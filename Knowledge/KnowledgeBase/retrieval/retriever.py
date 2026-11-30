"""混合检索管线：本模块是知识库检索的唯一入口，被 agent/graph.py 的
``knowledge_base_search`` 工具调用。

完整管线（``retrieve``）：
    向量召回 Top-recall_k(100) + BM25 召回 Top-100
      → RRF 排名融合（rank_constant=60，按 content[:200] 近似去重）
      → rerank 精排取 Top-6
      → rerank 失败则降级为"双塔"排序（直接取融合结果前 k 条）。

两个必须讲清楚的坑：
1. ``_rerank`` 必须用异步客户端 + 长指数退避：同步 httpx 会把事件循环阻塞，
   并发退化为串行；接口在持续负载下返回 429 且限流是账户级的，短退避无效。
   rerank 一旦失败会静默降级，丢失精排效果并让评测指标失真。
2. ``score_threshold`` 的阈值过滤（2026-11-29 修复）：原实现只写在 rerank 失败的
   降级分支，正常精排分支不过滤，主路径的 Top-k 会混入低分文档。现已提到两分支
   的公共收尾统一过滤。但注意两支 score 尺度不同：精排是 rerank 相关性分(0~1)，
   降级是向量距离/补 0——降级分支用同一阈值 0.5 会滤掉 BM25 候选(补 0)，属已知待优化点。
"""

import asyncio
import logging
import os
import time
import httpx
from ..ingestion.vectorstore import build_vs
from ..common.trace import get_request_id
from .bm25_index import get_bm25

logger = logging.getLogger(__name__)

# rerank 服务地址/模型：默认指向 SiliconFlow，可用环境变量覆盖
RERANK_API = os.getenv("OPENAI_BASE_URL", "https://api.siliconflow.cn/v1").rstrip("/")
RERANK_MODEL = os.getenv("RERANK_MODEL", "BAAI/bge-reranker-v2-m3")

# 复用连接池; 按事件循环缓存, 避免跨 loop 复用报 "Event loop is closed"
_client: "httpx.AsyncClient | None" = None
_client_loop = None


def _get_client() -> httpx.AsyncClient:
    """取得当前事件循环专属的异步 httpx 客户端。

    按 loop 缓存：asyncio 的客户端绑定到底层事件循环，跨 loop 复用会报
    "Event loop is closed"，所以 loop 变了就重建，而不是只建一次当全局单例。
    """
    global _client, _client_loop
    loop = asyncio.get_running_loop()
    # 池不存在 / 已关闭 / 属于别的 loop → 重建，保证连接只在本 loop 内使用
    if _client is None or _client.is_closed or _client_loop is not loop:
        _client = httpx.AsyncClient(timeout=30)
        _client_loop = loop
    return _client


async def _rerank(query: str, docs: list[str], top_n: int, retries: int = 5):
    """调用 rerank API, 返回 [{"index": i, "relevance_score": s}, ...]; 失败返回 None

    【必须用异步客户端】同步 httpx.post 会阻塞事件循环, 使调用方并发退化为串行:
    实测吞吐 0.71/s(同步) vs 9.58/s(异步), 差 10 倍; 且高并发下超时失败率上升,
    而调用方(_rerank 失败即降级)拿不到 score, 会引起下游 KeyError。

    【必须指数退避重试】该接口在持续负载下会返回 429 Too Many Requests, 且限流是
    "账户级/持续一段时间"而非单次抖动 —— 短退避(0.4s)完全无效, 实测连续 3 次全失败。
    一旦最终失败, 调用方会静默降级为 RRF 排序: 分数被补成 0.0、丢失精排效果,
    评测指标随之失真(实测降级率可达 15%~63%)。故退避需足够长以跨过限流窗口。

    Args:
        query: 原始用户问题，作为 rerank 的 query。
        docs: 候选文档正文列表（来自向量 + BM25 的融合结果）。
        top_n: 精排保留条数（这里传 k=6）。
        retries: 重试次数，配合 1/2/4/8/16s 退避。

    Returns:
        成功时返回带 index 与 relevance_score 的结果列表；重试耗尽返回 None，
        由调用方降级为双塔排序。
    """
    last_err = None
    for attempt in range(retries + 1):
        try:
            resp = await _get_client().post(
                f"{RERANK_API}/rerank",
                headers={"Authorization": f"Bearer {os.getenv('OPENAI_API_KEY')}"},
                json={
                    "model": RERANK_MODEL,
                    "query": query,
                    "documents": docs,
                    "top_n": top_n,
                    "return_documents": False,  # 只回 index/score，正文本地按 index 取回
                },
            )
            resp.raise_for_status()
            return resp.json()["results"]
        except Exception as e:
            # 记录最后一次错误，重试耗尽后用于日志定位（超时 / 429 / 解析失败都走这里）
            last_err = e
            if attempt < retries:
                # 指数退避: 1,2,4,8,16s, 用于跨过 429 的限流窗口
                await asyncio.sleep(min(2 ** attempt, 16))
    logger.warning("rerank 连续 %d 次失败, 降级为 RRF 排序: %s: %s",
                   retries + 1, type(last_err).__name__, last_err)
    return None  # 失败时降级为双塔排序


def _rrf_fusion(lists: list[list[dict]], rank_constant: int = 60) -> list[dict]:
    """按排名融合多路检索结果（Reciprocal Rank Fusion）。

    对每条候选取各路排名的倒数秩求和：score = Σ 1/(rank_constant + rank + 1)。
    rank_constant=60 压低头部名次的权重差，让两路的排名更"平滑"地融合。

    Args:
        lists: 多路候选列表（向量一路、BM25 一路），各自已按相关度降序。
        rank_constant: RRF 平滑常数，默认 60。

    Returns:
        按融合分降序的去重候选。去重 key 用 content[:200]——同一文档在不同通道
        可能字段不同，用正文前缀近似去重，避免同一段内容占两个名额。
    """
    scores: dict[str, float] = {}
    items: dict[str, dict] = {}
    for lst in lists:
        for rank, item in enumerate(lst):
            # 按正文前 200 字做近似去重键
            key = item["content"][:200]
            # 多一路命中就多一份倒数秩分，排名越靠前贡献越大
            scores[key] = scores.get(key, 0.0) + 1.0 / (rank_constant + rank + 1)
            items[key] = item
    ordered = sorted(scores, key=lambda k: -scores[k])
    return [items[k] for k in ordered]


async def retrieve(
    question: str,
    collection_name: str,
    k: int = 4,
    score_threshold: float | None = None,
    recall_k: int = 20,
    hybrid: bool = False,
) -> list[dict]:
    """两阶段检索: 向量召回 Top-recall_k → rerank 精排 → 取 Top-k

    Args:
        question: 用户问题（工具里用的是改写后的 query）。
        collection_name: Milvus 集合名，来自 contextvars。
        k: 最终返回条数（工具传 6）。
        score_threshold: 分数阈值——精排/降级两条分支统一过滤。
            精排分支按 rerank 相关性分过滤，降级分支按向量距离/补 0 分过滤（尺度不同，见代码注释）。
        recall_k: 向量召回条数（工具传 100），先宽召回再精排。
        hybrid: 是否启用向量 + BM25 混合；False 时只走向量单通道。

    Returns:
        命中列表 [dict]，每条含 content / file_name / source_file / score。
    """
    vs = build_vs(collection_name)
    rid = get_request_id()   # 本次检索的 trace id，四个阶段的日志都用它串起来
    # ① 向量召回：拿 Top-recall_k 个候选， Milvus 返回的是 (文档, 距离分数)
    _t0 = time.perf_counter()
    docs_and_scores = await vs.asimilarity_search_with_score(question, k=recall_k)
    vec_cands = []
    for d, s in docs_and_scores:
        meta = dict(d.metadata or {})
        # 来源字段命名兼容: 有的库写 file_name, 有的写 source_file
        src = meta.get("file_name") or meta.get("source_file") or "未知"
        vec_cands.append(
            {
                **meta,                 # 透传库里的业务字段
                "content": d.page_content,
                "file_name": src,       # 统一命中字段
                "source_file": src,
                "score": float(s),
            }
        )
    logger.info("[trace=%s] stage=vec cost=%dms hits=%d",
                rid, int((time.perf_counter() - _t0) * 1000), len(vec_cands))

    # ② 融合：hybrid 时把 BM25 通道也拉进来，用 RRF 合并两路排名
    _t1 = time.perf_counter()
    if hybrid:
        bm_cands = get_bm25(collection_name).search(question, k=recall_k)
        logger.info("[trace=%s] stage=bm25 cost=%dms hits=%d",
                    rid, int((time.perf_counter() - _t1) * 1000), len(bm_cands))
        _t2 = time.perf_counter()
        candidates = _rrf_fusion([vec_cands, bm_cands])[:recall_k]
        logger.info("[trace=%s] stage=rrf cost=%dms hits=%d",
                    rid, int((time.perf_counter() - _t2) * 1000), len(candidates))
    else:
        candidates = vec_cands

    if not candidates:
        logger.info("[trace=%s] stage=recall EMPTY, return []", rid)
        return []

    # ③ 精排：rerank 取 Top-k；失败返回 None 走下面的降级分支
    _t3 = time.perf_counter()
    ranked = await _rerank(question, [c["content"] for c in candidates], k)
    _rerank_cost = int((time.perf_counter() - _t3) * 1000)
    if ranked is not None:
        results = []
        for r in ranked:
            # 按 index 取回本地候选，分数改写为 rerank 的相关性分（不是向量距离）
            c = dict(candidates[r["index"]])
            c["score"] = float(r["relevance_score"])
            results.append(c)
        logger.info("[trace=%s] stage=rerank cost=%dms hits=%d degraded=false",
                    rid, _rerank_cost, len(results))
    else:
        # ④ 降级：rerank 不可用时直接取融合结果前 k 条（"双塔"排序）
        results = candidates[:k]  # 降级: 双塔
        # BM25 通道进来的候选没有 score 字段, 补默认值, 否则下游 res[0]["score"] 会 KeyError
        for r in results:
            r.setdefault("score", 0.0)
        logger.warning("[trace=%s] stage=rerank cost=%dms hits=%d degraded=true (RRF 双塔兜底)",
                       rid, _rerank_cost, len(results))

    # 统一阈值过滤：精排/降级两条分支都要过，不能只写在降级分支。
    # 原来只放在降级分支，导致主路径（rerank 成功，占绝大多数请求）完全不过滤——
    # Top-k 只保证相对排名、不保证绝对相关，低分文档会硬凑进 k 条塞给 LLM。
    # 注意两支 score 尺度不同：精排是 rerank 相关性分(0~1)，降级是向量距离/补 0。
    if score_threshold is not None:
        before = len(results)
        results = [r for r in results if r["score"] >= score_threshold]
        if before != len(results):
            logger.info("[trace=%s] stage=threshold dropped %d -> %d (th=%.2f)",
                        rid, before, len(results), score_threshold)
    return results
