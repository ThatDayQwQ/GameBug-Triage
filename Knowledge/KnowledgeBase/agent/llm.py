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

# 系统提示是"工具二选一"的策略来源：知识库优先、实时信息走联网、找不到就如实说。
# 最后一条"不要编造"是 RAG 防幻觉的关键约束。
SYSTEM_PROMPT = """你是私域知识库问答助手，用户上传的文档是你最主要的信息来源。
【工具选择规则——必须严格遵守】
1. 只要问题涉及用户的文档、资料、笔记、文件内容，必须优先调用 knowledge_base_search，
   即使你觉得这是通用知识，也先查知识库，不要直接回答、更不要先联网。
2. 只有当用户明确要求"联网/搜索网络/查最新消息"，或问题涉及实时信息（今天的新闻、
   当前股价、最新政策）时，才调用 web_search。
3. 禁止因为"查资料""帮我查""介绍一下"这类泛化表述就调用 web_search——
   这些默认是查用户的知识库。
4. 如果 knowledge_base_search 返回"未找到相关资料"，可以再用 web_search 兜底。
5. 基于工具返回的内容回答，严禁编造；工具都没结果就如实告知用户。
"""
