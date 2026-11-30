"""collection 访问控制（ACL）：回答"这个用户能不能查这个知识库"。

为什么放在工具执行前，而不是只在 Java 层校验：
    Python :8000 无鉴权，可以绕过 Java 直接打这个端口。Java 只挡住走正门的请求，
    工具执行前的校验才是最后一道防线。

配置来源：JSON 文件（演示够用）；生产应落库并支持管理端维护。
判定语义：
    - 配置文件缺失/损坏 → 全部拒绝（fail-closed，安全默认）
    - collection 未登记  → 拒绝
    - 值为 ["*"]        → 允许所有已登录用户（演示用）
    - 值为 [1, 2]       → 只允许这些 user_id
"""

import json
import logging
import os

logger = logging.getLogger(__name__)

# 相对路径按启动目录（Knowledge/）解析，与 .env 的约定一致
ACL_FILE = os.getenv("COLLECTION_ACL_FILE", "collection_acl.json")


def _load_acl() -> dict:
    """读取 ACL 配置；文件缺失或解析失败返回空 dict（调用方据此拒绝全部）。"""
    try:
        with open(ACL_FILE, encoding="utf-8") as f:
            return json.load(f)
    except FileNotFoundError:
        logger.warning("[ACL] 配置文件 %s 不存在，全部拒绝（fail-closed）", ACL_FILE)
        return {}
    except Exception as e:
        logger.error("[ACL] 解析 %s 失败: %s，全部拒绝", ACL_FILE, e)
        return {}


def is_allowed(user_id: int | None, collection: str) -> bool:
    """判断 user_id 是否有权访问 collection。"""
    if user_id is None:
        # 上下文没设置 user_id（例如 MCP 直接调用）→ 拒绝
        return False
    allowed = _load_acl().get(collection)
    if not allowed:
        # collection 未登记 → 拒绝（默认拒绝，不是默认放行）
        return False
    return "*" in allowed or user_id in allowed
