"""请求级 trace 上下文：让一次问答的所有日志能用同一个 request_id 串起来。

为什么要独立成一个包，而不是挂在 agent/graph.py：
    依赖方向是 ``api -> agent -> retrieval``。retriever.py 需要在各检索阶段打日志，
    若它反过来 ``from ..agent.graph import get_request_id``，就会形成
    ``agent -> retrieval -> agent`` 的循环依赖。放在 common 里谁都能引，零环。

实现方式：contextvars（而非全局变量）——每个 SSE 请求跑在独立 task 里，
各持一份 request_id，并发请求之间不会串号。
"""

import contextvars

# 默认值 "-"：未设置时的兜底，保证日志格式始终一致
_current_request_id: contextvars.ContextVar[str] = contextvars.ContextVar(
    "current_request_id", default="-"
)


def get_request_id() -> str:
    """取当前请求的 trace id（未设置时返回 "-"）。"""
    return _current_request_id.get()


def set_request_id(rid: str) -> None:
    """设置当前 task 的 trace id；必须在请求自己的 task 内调用才有效（同 set_request_context）。"""
    _current_request_id.set(rid)
