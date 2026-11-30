"""入库链路的向量化环节：定义一个全局共享的 Embeddings 客户端。

链路位置：chunker.split → 【本模块提供嵌入函数】 → vectorstore.Milvus。
vectorstore 建集合时把这里的 embeddings 作为 embedding_function 传入，
写入时由 Milvus 调用它把文本转成向量；全进程只建这一个客户端实例。

坑：model/api_key/base_url 都在 import 时读环境变量，属于"导入即读配置"，
所以 .env 必须在任何子模块被 import 之前加载——这正是包顶层 __init__.py
统一 load_dotenv() 的原因（决策 16）。本模块保留的 load_dotenv() 是历史
冗余，主要为兼容被单独 import 的场景，正常情况下顶层已经加载过。
"""

import os
from dotenv import load_dotenv
from langchain_openai import OpenAIEmbeddings
load_dotenv()

# OpenAIEmbeddings 走的是 OpenAI 兼容协议：base_url 指到自建/代理的推理服务，
# 默认嵌入模型 bge-m3（中文效果好）。api_key / base_url 全部来自 .env，
# 不硬编码，便于换服务商而不改代码。
embeddings = OpenAIEmbeddings(
    model=os.getenv("EMBEDDING_MODEL","BAAI/bge-m3"),
    api_key=os.getenv("OPENAI_API_KEY"),
    base_url=os.getenv("OPENAI_BASE_URL"),
)
