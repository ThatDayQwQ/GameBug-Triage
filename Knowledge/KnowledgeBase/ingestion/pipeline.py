"""入库管线的总调度：串起"下载 → 解析 → 切块 → 向量化入库"四步。

链路位置：POST /documents/ingest → api/ingest.py → 【本模块】。
本模块本身不干实事，只按固定次序调用各专职模块，并把 chunk_count 返回给
上层——Java 侧据此把 document 表 status 从 0（待处理）回写成 1（成功）/2（失败）。

坑：整条管线是同步阻塞、无事务、无补偿的。任一步抛异常都直接冒泡，
不会回滚已写入的向量；配合 vectorstore 无按 doc_id 删除的设计（决策 17），
重复上传或失败重试都会堆出重复向量。
"""

from .schemas import IngestRequest
from .loaders import download_file, parse_bytes
from .chunker import split
from .vectorstore import store_chunks


async def run_ingest(req: IngestRequest) -> int:
    """跑一次完整入库，返回切块数供上层回写 document 表。

    Args:
        req: 入库请求，携带 doc_id / file_url / file_name / file_type /
            collection_name，字段含义见 schemas.IngestRequest。
    Returns:
        chunk_count（切出的块数）。Java 用它判断入库成功与否并回写 status。
    坑：四步里任何一步失败都直接抛异常，没有中间状态落库、没有重试兜底；
    调用方拿到异常时，Milvus 里可能已经留下部分向量且旧向量无法清理。
    """
    # ① 下载：从 OSS 公网直链把文件字节拉回内存
    raw = await download_file(req.file_url)
    # ② 解析：按 file_type 把字节转成纯文本
    text = parse_bytes(raw, req.file_type)
    # ③ 切块：400 字符/120 重叠，切成适合向量化的小段
    chunks = split(text)
    # 块数即 Java 侧要回写的 chunk_count
    chunk_count = len(chunks)
    # ④ 入库：逐块向量化写入 Milvus 的 collection_name 集合
    # 注意这里只增不删——同一 doc_id 再入库会叠加新向量（决策 17）
    await store_chunks(
        chunks,
        doc_id=req.doc_id,
        file_name=req.file_name,
        collection_name=req.collection_name,
    )
    return chunk_count
