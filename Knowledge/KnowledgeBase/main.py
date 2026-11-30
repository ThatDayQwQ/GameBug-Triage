"""Python 能力层的进程入口：FastAPI 应用在此组装并挂载两组路由。

双服务架构：Java :8072 是业务层（用户/JWT/OSS/元数据），本服务 :8000 是
AI 能力层（解析分块、向量化、混合检索、Agent 流式生成），Java 只做转发。
本模块把 api.ingest（入库链路 A）与 api.chat（流式问答链路 B）两个 router
挂到同一个 app 上，对外提供统一的 HTTP 入口。

启动：python -m uvicorn KnowledgeBase.main:app --reload（需从 Knowledge/ 目录执行，
否则包顶层 __init__.py 的 load_dotenv() 找不到 .env）。
"""

from fastapi import FastAPI
from .api.ingest import app as ingest_app
from .api.chat import app as chat_app

app = FastAPI(title="GameBug-Triage AI Service")
# 挂载入库路由：POST /documents/ingest，Java 同步调用，回写 document.status
app.include_router(ingest_app.router)
# 挂载问答路由：POST /chat/stream，跨服务 SSE 流式返回
app.include_router(chat_app.router)

# 直接运行本文件时用 uvicorn 起服务；0.0.0.0 便于容器/局域网访问
if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="0.0.0.0", port=8000)


#venv\Scripts\python.exe -m uvicorn KnowledgeBase.main:app --reload
