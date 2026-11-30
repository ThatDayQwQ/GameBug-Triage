"""流式问答的 HTTP 入口（链路 B · Python 能力层 :8000）。

链路位置：Java :8072 的 ``AgentServiceImpl.chatStream`` 用 WebClient POST 到本模块的
``/chat/stream``，把 SSE 解码后重新编码回前端（并非字节级透传）。所以这里是
"能力层生产 token 流"的源头，而不是单纯的转发层。

本模块要交代的三个关键设计（都是跨 task / 跨服务才暴露的坑）：
1. 请求级参数（score_threshold、user_id）靠 contextvars 传给工具内部；
   ``set_request_context`` 必须放在 SSE 生成器内部调用——生成器运行在独立 task 里，
   只有在该 task 内设置，工具 task 才能经 contextvars 读到同一份值（放外面读不到）。
   注意：collection 已不是请求级参数，两个检索 tool 各自写死目标库。
2. ``astream(stream_mode="messages")`` 会把 ToolMessage（检索原文 / 联网结果）一并
   流出，必须只放行 AIMessageChunk，否则原文会被当成"回答"推给前端，并被 append_turn
   写进 Redis 历史，污染后续多轮记忆。
3. ``ping=15`` 是 15 秒 SSE 心跳，防止代理 / 浏览器在长时间无 token 时断连；
   客户端主动断开则由 CancelledError 收尾。
"""

import json
import asyncio
import logging
import uuid
from fastapi import FastAPI
from langchain_core.messages import AIMessageChunk, ToolMessage
from sse_starlette import EventSourceResponse, JSONServerSentEvent
from pydantic import BaseModel

from ..agent.llm import SYSTEM_PROMPT
from ..agent.graph import DEFAULT_SCORE_THRESHOLD, get_agent, set_request_context
from ..agent.memory import load_history, append_turn
from ..common.trace import set_request_id

logger = logging.getLogger("gamebug_triage")

app = FastAPI(title="Knowledge Chat")


class ChatRequest(BaseModel):
    """请求体：Java 转发层已把前端驼峰转成下划线命名。

    字段来源差异：user_id 由 Java 从 JWT 取、前端伪造不了，供工具层鉴权使用；
    collection_name 仍由前端传，但 **Python 侧已不再使用它**——
    两个检索 tool 各自写死目标库（search_spec→gamebug_spec / search_cases→gamebug_bugcase），
    这样从根上消掉了「换个 collection 越权查别人库」的面。
    字段保留仅为兼容尚未改动的旧前端。
    """
    session_id: str       # 会话 id，Redis 历史 key 的一部分
    user_id: int          # 从 JWT 解析出的用户 id，不可伪造
    question: str         # 本轮用户问题
    collection_name: str = ""  # 已废弃：保留兼容旧前端，Python 侧忽略此字段


@app.post("/chat/stream")
async def chat_stream(req: ChatRequest):
    """处理一次流式问答，返回 EventSourceResponse（SSE）。

    流程：读 Redis 历史 → 先落本轮 user turn → 组装 system / 历史 / 当前问题三段消息
    → 交给 LangGraph agent 流式生成 → 逐 token 下发 → 正常结束时落 assistant turn。

    Args:
        req: 前端经 Java 转发来的请求，字段名已是下划线风格。

    Returns:
        EventSourceResponse：若干 type=token 的增量块，最后一条 type=done 携带完整回答。

    坑：user turn 在生成器之外就写入，assistant turn 只在流正常结束时写入；客户端中途
    断开会留下没有回答配对的 user 尾巴，所以 load_history 里做了"去掉开头孤立消息"的保护。
    """

    user_text = req.question

    # n=6 经 load_history 的"首条 + 最近 (n-1) 条"策略，实际取首条 + 最近 5 条
    history = load_history(req.user_id, req.session_id, n=6)
    # 先写 user turn：即使生成失败/断连，也能保留用户这次提问的痕迹
    append_turn(req.user_id, req.session_id, "user", user_text)

    agent = get_agent()
    # configurable 把阈值经 LangGraph 传给工具；注意 score_threshold 在 retriever.py
    # 里只写在 rerank 失败的降级分支，正常精排分支不过滤（已知 bug）。
    config = {"configurable": {"score_threshold": DEFAULT_SCORE_THRESHOLD}}

    # 消息三段式：系统提示固定，历史提供多轮上下文，当前问题放最后
    messages = [{"role": "system", "content": SYSTEM_PROMPT}]
    messages += history
    messages.append({"role": "user", "content": user_text})

    async def event_generator():
        # 本次请求的 trace id：贯穿 chat/graph/retriever 的日志，便于按 id 追踪一次问答
        rid = uuid.uuid4().hex[:12]
        set_request_id(rid)
        # 必须在这里设置 contextvars：生成器是独立 task，工具 task 只有在其内部
        # 设置才能继承到阈值与 user_id；放到外层则读不到。
        # 注意：collection 不再是请求级参数——两个检索 tool 各自写死目标库
        # （search_spec→gamebug_spec / search_cases→gamebug_bugcase），
        # 所以 req.collection_name 收到但不再使用，仅为兼容旧前端而保留字段。
        set_request_context(score_threshold=DEFAULT_SCORE_THRESHOLD,
                            user_id=req.user_id)   # 供工具层鉴权
        logger.info("[trace=%s] chat start user=%s session=%s (collection 已由 tool 决定)",
                    rid, req.user_id, req.session_id)

        full = []  # 累积本次完整回答，用于 done 事件与写入 Redis 历史
        try:
            # AI 开始分析（Qwen3 思考期 content 全为空，先发个状态帧让前端转圈）
            yield JSONServerSentEvent(
                data={"type": "status", "content": "AI 正在分析…"}
            )

            async for msg_chunk, _meta in agent.astream(
                {"messages": messages},
                config=config,
                stream_mode="messages",
            ):
                # 只处理关心的两类消息，其他（system/human）直接跳过 —— 保持原 guard clause 风格
                if not isinstance(msg_chunk, (AIMessageChunk, ToolMessage)):
                    continue

                # ① 工具返回结果：先判 ToolMessage，处理完 continue，下面只剩 AIMessageChunk
                if isinstance(msg_chunk, ToolMessage):
                    yield JSONServerSentEvent(
                        data={"type": "tool_result",
                              "content": (msg_chunk.content or "")[:200]}
                    )
                    # 工具返回后模型会二次思考（又是一段空 content），补一个状态帧
                    yield JSONServerSentEvent(
                        data={"type": "status", "content": "AI 正在整理答案…"}
                    )
                    continue

                # ② 工具调用请求：模型决定调用哪个工具（args 流式累加，前端会去重）
                for tc in (getattr(msg_chunk, "tool_call_chunks", None) or []):
                    if tc.get("name"):
                        yield JSONServerSentEvent(
                            data={"type": "tool_call",
                                  "name": tc["name"],
                                  "args": tc.get("args") or ""}
                        )

                # ③ 模型文本块：过滤空/非字符串（原逻辑保留）
                text = getattr(msg_chunk, "content", "")
                if not text or not isinstance(text, str):
                    continue
                full.append(text)
                # 逐 token 下发，前端才能边收边渲染
                yield JSONServerSentEvent(
                    data={"type": "token", "content": text}
                )

            # 流正常结束才落 assistant 历史，内容只取模型文本块拼接、不含检索原文
            append_turn(req.user_id, req.session_id, "assistant", "".join(full))
            # done 事件把完整回答再发一次，便于前端一次性收尾
            yield JSONServerSentEvent(
                data={"type": "done", "content": "".join(full)}
            )

        except asyncio.CancelledError:
            # 客户端断开：SSE 生成器被取消，直接上抛让框架停止推送
            logger.info("SSE client disconnected, abort streaming.")
            raise

    # ping=15 → 每 15 秒一次心跳注释帧，维持长连接、避免中间代理超时断连
    return EventSourceResponse(
        event_generator(),
        media_type="text/event-stream",
        ping=15,
    )
