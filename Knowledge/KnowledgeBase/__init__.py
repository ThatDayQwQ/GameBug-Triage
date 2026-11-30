"""RAG Agent Service 包初始化：必须在任何子模块被 import 之前运行。

原因：多个模块在 import 时就读 os.getenv()——llm.py 的 ChatOpenAI、
retriever.py 的 RERANK_*、vectorstore.py 的 MILVUS_URI、web_search.py 的
TavilyClient、memory.py 的 REDIS_HOST/REDIS_PORT/REDIS_DB/REDIS_USERNAME/REDIS_PASSWORD。环境变量若没先加载，这些值会是 None。

在旧的扁平布局里，这靠 main.py 先 import 入库链、间接触发
embeddings.load_dotenv() 才碰巧成立；改成包结构后这条隐式顺序断了，
所以在这里显式、统一地 load_dotenv()，拆掉各模块的 import 顺序地雷（决策 16）。

约定：请从 Knowledge/ 目录启动进程，因为 load_dotenv() 从 cwd 向上找 .env。
"""
from dotenv import load_dotenv

load_dotenv()
