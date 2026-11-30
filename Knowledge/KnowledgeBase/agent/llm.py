"""Agent 的"大脑"：LLM 实例 + 系统提示词，被 agent/graph.py 的 create_agent 使用。

所有连接参数来自环境变量（.env 在包 __init__.py 里统一 load_dotenv 加载），
便于同一份代码切模型 / 切网关而不改源码。

注意 streaming=True 只服务于在线 SSE 链路（chat.py 逐 token 下发）；离线评测
（self_correct.py）刻意另建非流式客户端，以避开高并发下流式实例的 ReadError。
"""

import os
from langchain_openai import ChatOpenAI

llm = ChatOpenAI(
    model=os.getenv("MODEL_NAME"),
    api_key=os.getenv("OPENAI_API_KEY"),
    base_url=os.getenv("OPENAI_BASE_URL"),
    streaming=True,      # 在线链路要逐 token 推给前端，故开流式
    temperature=0.3,     # 略高于 0，兼顾答案稳定与表达自然
)

# 系统提示是"三工具选择"的策略来源：问规范走 search_spec、问历史走 search_cases、
# 实时信息走 web_search，找不到就如实说。最后一条"不要编造"是 RAG 防幻觉的关键约束。
SYSTEM_PROMPT = """你是游戏 Bug 分类助手，帮助管理员判断玩家反馈的 Bug 应该归入哪个分类。

【工具选择规则——必须严格遵守】
1. 问题涉及「什么情况该判成什么分类」「两类怎么区分」「判定标准/边界」时，
   必须调用 search_spec 查询分类判定规范。即使你觉得这是常识，也先查规范。
2. 问题涉及「历史上这类问题判成什么」「有没有类似案例」「这个分类下有哪些工单」时，
   调用 search_cases 查询历史案例。
3. 问题同时涉及规范和案例时（如"CLIENT_CRASH 和 CLIENT_FREEZE 历史上怎么区分"），
   先调 search_spec 拿到判定标准，再调 search_cases 找实际案例，两边对照回答。
4. 只有当用户明确要求"联网/搜索网络/查最新消息"，或问题涉及实时信息（今天的新闻、
   当前股价、最新政策）时，才调用 web_search。
5. 禁止因为"查资料""帮我查""介绍一下"这类泛化表述就调用 web_search——
   这些默认是查规范和案例。
6. 基于工具返回的内容回答，严禁编造；工具都没结果就如实告知用户"资料中没有相关内容"。
7. 回答时注明依据来源：引用规范时说"根据分类规范"，引用案例时说"案例 k001 中"。
"""
