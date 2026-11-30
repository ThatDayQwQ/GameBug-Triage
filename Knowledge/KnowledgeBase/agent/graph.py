"""Agent 编排层：用 LangGraph ``create_agent`` 把 LLM 与两个检索工具接起来。

链路位置：chat.py 的 ``chat_stream`` 取本模块的 ``get_agent()``，流式跑这个 Agent；
Agent 根据 SYSTEM_PROMPT 在 ``knowledge_base_search``（私人知识库）和
``web_search``（实时联网）之间二选一调用，拿到 ToolMessage 后再生成回答。

关键设计：HTTP 层与工具层之间靠 contextvars 传请求级参数（collection_name、
score_threshold），而不是模块全局变量——多个 SSE 请求并发时各自跑在独立 task 里，
contextvars 按 task 隔离，避免 A 用户的 collection_name 串到 B 用户的检索中。
但这也要求 ``set_request_context`` 必须在 SSE 生成器内部调用（见 chat.py）。
"""

from langchain.agents import create_agent

from langchain_core.tools import tool
from ..retrieval.retriever import retrieve
from ..retrieval.web_search import web_search as tavily_web_search
from ..common.trace import get_request_id
from ..common.security import is_allowed
from .llm import llm
import logging
import contextvars

# rerank 分数阈值 —— 决定工具返回哪些文档(分数低于此值即丢弃)。
#
# 必须与当前使用的 rerank 模型匹配: 不同模型的分数尺度差异很大, 沿用旧值会让
# "无关文档被保留"的比例隐性漂移。实测: 从 bge-reranker-v2-m3 换到
# Qwen3-Reranker-8B 后, 若沿用 0.25, 无关文档的平均返回条数由 0.47 升到 1.01;
# 取 0.5 时回到 0.53, 与旧模型在 0.25 时相当, 同时保留精排带来的收益。
# 注意: 更换 rerank 模型后必须重新标定此值。
DEFAULT_SCORE_THRESHOLD = 0.5

# 用 ContextVar 而非全局变量：每个请求 task 一份独立值，并发不串号。
# collection 无默认值——工具在被正确设置上下文前调用会抛 LookupError，属于故意的
# 显式约束，避免退回某个默认库造成跨用户数据混淆。
_current_collection: contextvars.ContextVar[str] = contextvars.ContextVar(
    "current_collection"
)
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
async def knowledge_base_search(query: str):
    """当用户需要私人知识库信息时调用。

    Args:
        query: 检索用语。尽量写具体、且与资料原文用词接近的描述，
                不要只写一两个关键词。
    """
    # ① Parse：模型可能传空串或超长文本，先做参数校验
    if not query or not query.strip():
        return '{"error": "参数非法：query 不能为空"}'
    query = query.strip()[:500]

    # ② Validate：服务端鉴权。不信任模型/前端传入的身份，user_id 与 collection
    #    都取自 ContextVar（由 chat.py 从 JWT 解析后写入）
    collection_name = _current_collection.get()
    score_threshold = _current_threshold.get()
    user_id = _current_user_id.get()
    if not is_allowed(user_id, collection_name):
        logger.warning(
            "[trace=%s] AUDIT tool=knowledge_base_search DENIED user=%s collection=%s query=%r",
            get_request_id(), user_id, collection_name, query[:80],
        )
        return '{"error": "权限拒绝：当前用户无权访问该知识库"}'

    # ③ Execute：校验通过才真正检索
    logger.info("[trace=%s] [TOOL CALLED] knowledge_base_search query=%r",
                get_request_id(), query)
    results = await retrieve(
        query,
        collection_name,
        k=6,
        hybrid=True,          # 向量 + BM25 混合, 单一向量通道对专有术语偏弱
        recall_k=100,         # 先宽召回再精排, 保证候选池覆盖
        score_threshold=score_threshold,  # 精排/降级两分支统一过滤（已修复）
    )
    logger.info(
        "[trace=%s] [TOOL RETURNED] %d docs (threshold=%.2f)",
        get_request_id(), len(results), score_threshold
    )
    if not results:
        # 无命中也返回字符串，让模型据此改写问题或转用 web_search
        return "(知识库中未找到相关资料)"
    # 拼成"来源 + 正文"，作为 ToolMessage 交回模型；chat.py 必须过滤掉它
    return "\n\n".join(f"来源:{r['file_name']}\n{r['content']}" for r in results)


@tool
async def web_search(query: str):
    """当需要实时/互联网信息，或知识库无相关内容时调用，返回联网检索结果"""
    logger.info("[trace=%s] [TOOL CALLED] web_search query=%r",
                get_request_id(), query)
    # 转发给 Tavily 封装；与 knowledge_base_search 构成 Agent 的二选一
    result = await tavily_web_search(query)
    # 补一条返回日志：原来只有 CALLED，排查时看不出联网到底拿到多少内容
    logger.info("[trace=%s] [TOOL RETURNED] web_search %d chars",
                get_request_id(), len(result or ""))
    return result


def set_request_context(collection_name: str,
                        score_threshold: float = DEFAULT_SCORE_THRESHOLD,
                        user_id: int | None = None):
    """把本次请求的 collection / 阈值 / 用户 id 写入当前 task 的 contextvars。

    必须在 SSE 生成器内部调用：生成器运行在独立 task 中，工具 task 只能继承
    该 task 内设置的值；在生成器之外设置，工具读到的是空/旧上下文。
    user_id 供工具层鉴权使用——它是服务端从 JWT 解出的，模型与前端都接触不到。
    """
    _current_collection.set(collection_name)
    _current_threshold.set(score_threshold)
    if user_id is not None:
        _current_user_id.set(user_id)


# 全局唯一 Agent；工具列表即 Agent 可二选一调用的能力集合
AGENT = create_agent(llm, tools=[web_search, knowledge_base_search])


def get_agent():
    """返回全局唯一agent实例"""
    return AGENT
