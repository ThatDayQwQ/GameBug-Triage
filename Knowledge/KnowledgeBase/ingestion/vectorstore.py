"""入库链路的落库环节：把文本块写入 Milvus 集合（collection）。

链路位置：chunker.split / embeddings → 【本模块】 → 检索侧 retrieval。
collection_name 是 Milvus 的向量隔离单位，类比 MySQL 的表名；不同业务/用户
用不同集合互相隔离。索引用 AUTOINDEX + 余弦相似度，省去手调 HNSW 参数。

坑（决策 17）：本模块只有 add_texts(auto_id=True)，没有按 doc_id 删除的
接口，也没有下架流程。同一文档重复上传、或失败重试，都会在集合里堆出
重复向量；系统层面不存在"删除某文档"的能力。
"""

import os
from langchain_milvus import Milvus
from langchain_core.documents import Document
from .embeddings import embeddings

# import 时读环境变量（决策 16）：因此 .env 必须在 import 本模块前加载，
# 这正是包顶层 __init__.py 统一 load_dotenv() 的原因。默认连本机 19530。
MILVUS_URI = os.getenv("MILVUS_URI", "localhost:19530")


def build_vs(collection_name: str) -> Milvus:
    """构建/打开一个 Milvus 集合句柄，供读写向量使用。

    Args:
        collection_name: 集合名（向量隔离单位）；不存在时由 Milvus 客户端创建。
    Returns:
        配置好的 Milvus 实例：以全局 embeddings 作为 embedding_function，
        用 AUTOINDEX + COSINE 建索引、按 COSINE 检索。
    关键参数：
        auto_id=True   —— 向量主键由 Milvus 自动生成，调用方不指定 pk；
                           这也意味着无法按业务 doc_id 定位并删除某条向量（决策 17）。
        drop_old=False —— 打开集合时不清空旧数据，历史向量会一直累积；
                           配合无删除接口，重复入库必然堆叠重复向量。
    """
    return Milvus(
        embedding_function=embeddings,
        collection_name=collection_name,
        connection_args={"uri": MILVUS_URI},
        auto_id=True,                 
        index_params={"index_type": "AUTOINDEX", "metric_type": "COSINE"},
        search_params={"metric_type": "COSINE"},
        drop_old=False,               
    )




async def store_chunks(chunks, *, doc_id, file_name, collection_name) -> None:
    """把文本块连同来源 metadata 一起异步写入 Milvus。

    Args:
        chunks: 切块后的字符串列表（来自 chunker.split）。
        doc_id: MySQL document 表主键，仅作为 metadata，不参与主键/删除。
        file_name: 原文件名，作为 metadata 让检索结果能标注来源。
        collection_name: 目标集合名。
    Returns:
        None；写入通过 vs.aadd_texts 异步完成。
    坑：这里只做"追加"，没有去重、没有覆盖、没有按 doc_id 删除。
        同一 doc_id 再入库会叠加新向量，旧向量仍在被检索（决策 17）。
    """
    # 每块包成 Document，并把 doc_id/file_name 塞进 metadata；检索时据此还原来源
    docs = [
        Document(page_content=c, metadata={"doc_id": doc_id, "file_name": file_name})
        for c in chunks
    ]
    # 拿到集合句柄（不存在则建），索引/度量参数都在 build_vs 里定死
    vs = build_vs(collection_name)
    # 异步批量写入；auto_id=True 下主键由 Milvus 生成，调用方拿不到、也删不掉
    await vs.aadd_texts(
        [d.page_content for d in docs],
        metadatas=[d.metadata for d in docs],
    )
