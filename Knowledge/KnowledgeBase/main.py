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
from .api.triage import app as triage_app
from .api.cases import app as cases_app

app = FastAPI(title="GameBug-Triage AI Service")
# 挂载入库路由：POST /documents/ingest，Java 同步调用，回写 document.status
app.include_router(ingest_app.router)
# 挂载问答路由：POST /chat/stream，跨服务 SSE 流式返回
app.include_router(chat_app.router)
# 挂载分诊路由：POST /triage，Java 同步调用，返回分类建议（P3）
app.include_router(triage_app.router)
# 挂载案例回流路由：POST /index/cases，管理员纠正后 upsert 案例（P4）
app.include_router(cases_app.router)


@app.get("/healthz")
def healthz():
    """健康检查：Java 联调与脚本探测用，返回固定 ok。

    Args:
        无。不接收任何查询参数或请求体。

    Returns:
        {"status": "ok"}。不查数据库、不调 LLM、不碰 Milvus，只回答「进程还活着」，
        用于联调时二分「服务没起」与「服务起了但业务报错」。
    """
    return {"status": "ok"}

# 直接运行本文件时用 uvicorn 起服务；0.0.0.0 便于容器/局域网访问
if __name__ == "__main__":
    import uvicorn
    uvicorn.run(app, host="0.0.0.0", port=8000)


#venv\Scripts\python.exe -m uvicorn KnowledgeBase.main:app --reload
