"""Agent 编排层：用 LangGraph ``create_agent`` 把 LLM 与三个工具接起来。

链路位置：chat.py 的 ``chat_stream`` 取本模块的 ``get_agent()``，流式跑这个 Agent；
Agent 根据 SYSTEM_PROMPT 在三个工具之间自主选择：
    - ``search_spec``   → 查「Bug 分类判定规范」（gamebug_spec）
    - ``search_cases``  → 查「历史 Bug 案例」（gamebug_bugcase）
    - ``web_search``    → 实时联网（Tavily）

关键设计一：**collection 写死在 tool 里，不由请求传入**。
    这样模型和前端都无法指定要查哪个库，从根上消掉「换个 collection 越权查别人库」的面。
    对比改造前：collection 由前端 `ChatRequest.collectionName` 直传，Python 侧不校验访问权。

关键设计二：HTTP 层与工具层之间靠 contextvars 传请求级参数（score_threshold、user_id），
    而不是模块全局变量——多个 SSE 请求并发时各自跑在独立 task 里，contextvars 按 task 隔离，
    避免 A 用户的阈值串到 B 用户的检索中。这也要求 ``set_request_context`` 必须在
    SSE 生成器内部调用（见 chat.py）。
"""

from langchain.agents import create_agent

from langchain_core.tools import tool
from pymilvus import MilvusClient
from ..retrieval.retriever import retrieve
from ..retrieval.web_search import web_search as tavily_web_search
from ..common.trace import get_request_id
from ..common.security import is_allowed
from .llm import llm
import logging
import os
import contextvars

# 两个检索目标集合名：写死为常量，tool 内部引用，不接受外部传入。
# gamebug_spec：Bug 分类判定规范（运营/策划维护的判定手册，由知识库文档页上传）
# gamebug_bugcase：历史 Bug 案例（种子案例 + 管理员纠正后回流的新案例）
SPEC_COLLECTION = "gamebug_spec"
CASE_COLLECTION = "gamebug_bugcase"

# rerank 分数阈值 —— 决定工具返回哪些文档(分数低于此值即丢弃)。
#
# 必须与当前使用的 rerank 模型匹配: 不同模型的分数尺度差异很大, 沿用旧值会让
# "无关文档被保留"的比例隐性漂移。实测: 从 bge-reranker-v2-m3 换到
# Qwen3-Reranker-8B 后, 若沿用 0.25, 无关文档的平均返回条数由 0.47 升到 1.01;
# 取 0.5 时回到 0.53, 与旧模型在 0.25 时相当, 同时保留精排带来的收益。
# 注意: 更换 rerank 模型后必须重新标定此值。
DEFAULT_SCORE_THRESHOLD = 0.5

# 用 ContextVar 而非全局变量：每个请求 task 一份独立值，并发不串号。
# 注意：collection 已不再是请求级参数（改为 tool 内常量），故这里没有 _current_collection。
# 阈值带默认值，保证即使请求没显式设置，工具也有一个可用的标定值
_current_threshold: contextvars.ContextVar[float] = contextvars.ContextVar(
    "current_threshold", default=DEFAULT_SCORE_THRESHOLD
)
# 当前请求的用户 id：由 chat.py 从 JWT 解析出的 req.user_id 写入，供工具鉴权
# 默认 None —— 未设置上下文时 is_allowed 会拒绝，避免"忘记传 user_id 反而放行"
_current_user_id: contextvars.ContextVar[int | None] = contextvars.ContextVar(
    "current_user_id", default=None
)

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s [%(levelname)s] %(name)s: %(message)s",
)
logger = logging.getLogger("gamebug_triage")


@tool
async def search_spec(query: str):
    """当需要查询「Bug 分类判定规范」时调用。

    适用问题：什么情况该判成哪个分类、两个易混分类怎么区分、某个分类的判定标准是什么、
    边界情况（如"加载黑屏算崩溃还是卡顿"）。

    Args:
        query: 检索用语。尽量写具体、且与规范原文用词接近的描述，
                不要只写一两个关键词（如「加载阶段黑屏但进程没退出算哪个分类」）。
    """
    return await _search(query, SPEC_COLLECTION, k=4, tool_name="search_spec")


@tool
async def search_cases(query: str):
    """当需要查询「历史 Bug 案例」时调用。

    适用问题：历史上这类问题被判成了什么分类、有没有类似工单、某个分类下有哪些实际案例。

    Args:
        query: 检索用语。尽量描述症状与场景（如「充值成功但月卡没到账」），
                不要只写分类名。
    """
    return await _search(query, CASE_COLLECTION, k=4, tool_name="search_cases")


async def _search(query: str, collection: str, k: int, tool_name: str) -> str:
    """三个检索 tool 的公共实现：参数校验 → 鉴权 → 检索 → 拼「来源+正文」。

    Args:
        query: 模型传入的检索用语，可能为空串或超长文本，函数内做裁剪。
        collection: 目标 Milvus 集合名。**由各 tool 内部写死**，不接受模型/前端传入，
            因此不存在"换个 collection 越权查别人库"的可能。
        k: 返回文档条数上限。
        tool_name: 调用方 tool 名，仅用于日志与审计前缀。

    Returns:
        拼好的字符串（每条为「来源:文件名\\n正文」），作为 ToolMessage 交回模型；
        参数非法/鉴权失败/无命中时返回带 error 或提示语的中文串，不抛异常。
    """
    # ① Parse：模型可能传空串或超长文本，先做参数校验
    if not query or not query.strip():
        return '{"error": "参数非法：query 不能为空"}'
    query = query.strip()[:500]

    # ② Validate：服务端鉴权。user_id 取自 ContextVar（由 chat.py 从 JWT 解析后写入），
    #    collection 是 tool 内常量——两层都不信任模型/前端输入。
    score_threshold = _current_threshold.get()
    user_id = _current_user_id.get()
    if not is_allowed(user_id, collection):
        logger.warning(
            "[trace=%s] AUDIT tool=%s DENIED user=%s collection=%s query=%r",
            get_request_id(), tool_name, user_id, collection, query[:80],
        )
        return '{"error": "权限拒绝：当前用户无权访问该知识库"}'

    # ②.5 集合存在性探测：gamebug_spec 要等运营上传判定手册后才会被创建。
    #     不先探测就直接 retrieve，hybrid=True 会走到 get_bm25() → describe_collection()
    #     抛 DescribeCollectionException，该异常在工具层没被捕获，会直接打断整条 SSE 流
    #     （P4 实测踩过：模型正确调了 search_spec，但流因集合不存在而崩）。
    if not _collection_exists(collection):
        logger.info("[trace=%s] collection %s not ready, tool=%s returns empty",
                    get_request_id(), collection, tool_name)
        return "(该资料库尚未建立，暂无内容)"

    # ③ Execute：校验通过才真正检索
    logger.info("[trace=%s] [TOOL CALLED] %s collection=%s query=%r",
                get_request_id(), tool_name, collection, query)
    results = await retrieve(
        query,
        collection,
        k=k,
        hybrid=True,          # 向量 + BM25 混合, 单一向量通道对专有术语偏弱
        recall_k=100,         # 先宽召回再精排, 保证候选池覆盖
        score_threshold=score_threshold,  # 精排/降级两分支统一过滤（已修复）
    )
    logger.info(
        "[trace=%s] [TOOL RETURNED] %s %d docs (threshold=%.2f)",
        get_request_id(), tool_name, len(results), score_threshold
    )
    if not results:
        # 无命中也返回字符串，让模型据此改写问题或改用另一个 tool / web_search
        return "(未找到相关资料)"
    # 拼成"来源 + 正文"，作为 ToolMessage 交回模型；chat.py 必须过滤掉它
    return "\n\n".join(f"来源:{r['file_name']}\n{r['content']}" for r in results)


@tool
async def web_search(query: str):
    """当需要实时/互联网信息，或知识库无相关内容时调用，返回联网检索结果。

    Args:
        query: 检索关键词或问题，交给 Tavily 联网搜索。
    """
    logger.info("[trace=%s] [TOOL CALLED] web_search query=%r",
                get_request_id(), query)
    # 转发给 Tavily 封装；与两个检索 tool 构成 Agent 的三选一
    result = await tavily_web_search(query)
    # 补一条返回日志：原来只有 CALLED，排查时看不出联网到底拿到多少内容
    logger.info("[trace=%s] [TOOL RETURNED] web_search %d chars",
                get_request_id(), len(result or ""))
    return result


def _collection_exists(collection_name: str) -> bool:
    """探测 Milvus 集合是否存在。

    用途：gamebug_spec 在运营上传判定手册前并不存在。若直接对不存在的集合做
    hybrid 检索，`get_bm25` 会在 describe_collection 处抛异常并打断 SSE 流。

    Args:
        collection_name: 要探测的集合名，如 "gamebug_spec" / "gamebug_bugcase"。

    Returns:
        存在返回 True；Milvus 连不上或探测异常返回 False（按不存在处理，走空结果分支）。
    """
    try:
        client = MilvusClient(uri=os.getenv("MILVUS_URI"))
        return client.has_collection(collection_name)
    except Exception:
        return False


def set_request_context(score_threshold: float = DEFAULT_SCORE_THRESHOLD,
                        user_id: int | None = None):
    """把本次请求的阈值 / 用户 id 写入当前 task 的 contextvars。

    必须在 SSE 生成器内部调用：生成器运行在独立 task 中，工具 task 只能继承
    该 task 内设置的值；在生成器之外设置，工具读到的是空/旧上下文。
    user_id 供工具层鉴权使用——它是服务端从 JWT 解出的，模型与前端都接触不到。

    Args:
        score_threshold: rerank 分数阈值，低于该值的文档被丢弃。
        user_id: 当前登录管理员 id，供 `is_allowed` 做 collection 鉴权；None 表示未登录。
    """
    _current_threshold.set(score_threshold)
    if user_id is not None:
        _current_user_id.set(user_id)


# 全局唯一 Agent；三个 tool 让模型按问题类型自主选择检索目标
AGENT = create_agent(llm, tools=[search_spec, search_cases, web_search])


def get_agent():
    """返回全局唯一agent实例"""
    return AGENT
