"""文档入库的 HTTP 入口（链路 A · Python 能力层 :8000）。

链路位置：Java :8072 的 ``AgentServiceImpl.ingestDocument`` 用 RestClient **同步**
POST 到 ``/documents/ingest``，阻塞等待返回的 chunk_count 再回写 document 表
（status=1 成功 / status=2 失败）。Python 侧只负责解析、分块、向量化并落 Milvus，
文档元数据与 OSS 直链都在 Java 侧。

关键坑（链路 A 全程同步、无事务、无补偿）：这里用 try/except 把异常吞成
``success=False`` 返回，而不是让 HTTP 失败。Java 侧据此回写 status=2，但如果
异常发生在更上游，会留下 status=0 的僵尸记录和 OSS 孤儿对象，没有自动补偿。
"""

import traceback

from fastapi import FastAPI
from ..ingestion.schemas import IngestRequest, IngestResponse
from ..ingestion.pipeline import run_ingest


app = FastAPI(title="Knowledge Ingest")


@app.post("/documents/ingest", response_model=IngestResponse)
async def ingest(request: IngestRequest):
    """执行一次文档入库，返回分块数供 Java 回写 document 表。

    Args:
        request: Java 转发来的入库请求（含 file_url、collection_name 等，下划线命名）。

    Returns:
        IngestResponse：成功带 chunk_count；失败不抛 HTTP 异常，而是 success=False、
        chunk_count=0、message 为异常 repr——调用方靠 success 判断，不靠状态码。

    坑：traceback.print_exc() 打到标准输出而非日志框架；异常被吞掉后由 Java 侧
    决定状态回写，Python 侧不保证与 MySQL / OSS 的一致性。
    """
    try:
        # 真正的解析/分块/向量化在 pipeline 里，这里只做薄封装
        chunk_count = await run_ingest(request)
        return IngestResponse(success=True, chunk_count=chunk_count)
    except Exception as e:
        # 吞异常转业务失败响应：不让 Java 的 RestClient 拿到 5xx
        traceback.print_exc()
        return IngestResponse(success=False, chunk_count=0, message=repr(e))


# 启动命令：uvicorn KnowledgeBase.api.ingest:app --reload
