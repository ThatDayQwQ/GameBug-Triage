"""对话历史存储：以 Redis List 保存每个 (user, session) 的多轮问答。

链路位置：chat.py 在生成前调 ``load_history`` 取上下文、把本轮 user turn 写入，
流结束后用 ``append_turn`` 落 assistant turn；历史拼进 messages 交给 Agent。

两个关键设计：
1. 读取策略是"首条 + 最近 (n-1) 条"（chat.py 传 n=6，即首条 + 最近 5 条）——
   首条 user 消息承载原始问题/材料，轮次多了不能被挤出窗口。
2. 整段历史带 TTL（默认 1800s），每次追加都刷新；过期即自动消失，属"短期记忆"，
   不做持久化归档。本模块自己也调 load_dotenv()，与包 __init__.py 的调用并存。
"""

import os
import json
from dotenv import load_dotenv

load_dotenv()

import redis

# 连接参数显式拆分（不再用单一 REDIS_URL）：host/port/db 带默认值，
# username/password 可空——本机无密码 Redis 直接留空即可，远端带密码的填环境变量。
# decode_responses=True：取出即 str，省去后续 json.loads 前 manual decode
_redis = redis.Redis(
    host=os.getenv("REDIS_HOST", "localhost"),
    port=int(os.getenv("REDIS_PORT", "6379")),
    db=int(os.getenv("REDIS_DB", "0")),
    username=os.getenv("REDIS_USERNAME") or None,   # Redis 6+ ACL 用户；无则 None
    password=os.getenv("REDIS_PASSWORD") or None,   # 无密码时 None，避免空串触发 AUTH
    decode_responses=True,
)

# 历史 TTL（秒），默认 30 分钟；每次 append_turn 都会刷新
HISTORY_TTL = int(os.getenv("CHAT_HISTORY_TTL", "1800"))


def _key(user_id: int, session_id: str) -> str:
    """拼 Redis List 的 key：user + session 二级隔离，避免不同用户/会话串历史。"""
    return f"user_memory:{user_id}:{session_id}"


def load_history(user_id: int, session_id: str, n: int = 10) -> list[dict]:
    """取对话历史, 按时间正序返回 [{role, content}]

    【首条常驻】会话的第一条 user 消息往往承载最关键的背景信息(用户最初的问题、
    原始材料), 后续轮次多半只是追问。若只取"最近 n 条", 轮次一多首条就会被挤出
    窗口, 模型从此丢失原始上下文。故策略为: 首条 + 最近 (n-1) 条。

    Args:
        user_id: 用户 id，来自 JWT。
        session_id: 会话 id。
        n: 窗口大小（chat.py 传 6 → 实际首条 + 最近 5 条）。

    Returns:
        按时间正序的 [{role, content}]；损坏的 JSON 条目跳过。
    """
    key = _key(user_id, session_id)
    total = _redis.llen(key)
    if total <= n:
        # 总量不超过窗口，全部返回
        raw = _redis.lrange(key, 0, -1)
    else:
        # 超窗口：首条 + 最近 (n-1) 条，中间的追问丢弃但保住原始上下文
        raw = _redis.lrange(key, 0, 0) + _redis.lrange(key, -(n - 1), -1)

    out = []
    for item in raw:
        try:
            out.append(json.loads(item))
        except json.JSONDecodeError:
            # 半写入/损坏条目直接跳过，不让一条脏数据打断整个历史加载
            continue
    # 保证序列不以 assistant 开头(流式中断会留下不配对的尾巴)
    # 生成中途断连会留下"有 user 无 assistant"的孤立尾，剥掉开头的 assistant 尾巴
    while out and out[0].get("role") != "user":
        out.pop(0)
    return out


def append_turn(user_id: int, session_id: str, role: str, content: str) -> None:
    """追加一条对话，并刷新TTL"""
    # ensure_ascii=False：中文原文落库，读出来可直接拼进 prompt
    _redis.rpush(
        _key(user_id, session_id),
        json.dumps({"role": role, "content": content}, ensure_ascii=False),
    )

    # 每次写入都续期，活跃会话不因 TTL 到期而丢历史
    _redis.expire(_key(user_id, session_id), HISTORY_TTL)
