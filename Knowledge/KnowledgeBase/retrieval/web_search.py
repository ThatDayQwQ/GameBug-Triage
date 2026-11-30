"""联网检索通道：封装 Tavily，供 agent/graph.py 的 ``web_search`` 工具调用。

在整条链路里承担"知识库兜底"角色——当用户问实时/互联网信息，或
``knowledge_base_search`` 找不到相关内容时，由 Agent 二选一调用本工具。
返回的是拼好的纯文本，直接作为 ToolMessage 交回模型；因此 chat.py 必须过滤
ToolMessage，否则这段联网原文会被当成回答推给前端。
"""

import os
from tavily import TavilyClient

# 进程级单例客户端，密钥来自环境变量；无 KEY 时 Tavily 会在调用时报错
_client = TavilyClient(api_key=os.getenv("TAVILY_API_KEY"))


async def web_search(query: str) -> str:
    """调用 Tavily 检索并把结果拼成可读文本。

    Args:
        query: 检索用语，由 Agent 根据问题生成。

    Returns:
        命中时返回 "标题/来源/摘要" 三段式文本（最多 5 条）；
        无命中返回固定提示语 "(联网搜索未找到相关内容)"。

    坑：这里虽是 async 函数，但底层 ``_client.search`` 是同步调用，会阻塞事件循环；
    max_results=5、search_depth="basic" 是为了压低延迟与成本。
    """
    resp = _client.search(
        query=query,
        max_results=5,        # 只取前 5 条，控制 Token 量与延迟
        search_depth="basic", # 基础检索，不做深度抓取
        topic="general",
    )
    results = resp.get("results", [])

    if not results:
        # 无结果也返回字符串而非空/异常，保证工具永远有稳定输出给模型
        return "(联网搜索未找到相关内容)"
    # 拼成"标题/来源/摘要"三段式，来源 URL 便于模型在回答里引用
    return "\n\n".join(
        f"标题:{r.get('title','')}\n来源:{r.get('url','')}\n摘要:{r.get('content','')}"
        for r in results
    )
