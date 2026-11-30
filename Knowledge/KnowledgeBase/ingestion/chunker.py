"""入库链路的切块环节：把解析好的整篇纯文本切成适合向量化的小段。

链路位置：loaders.parse_bytes → 【本模块】 → embeddings / vectorstore。
切块粒度直接决定召回质量：块太大语义被稀释、命中后噪声多，块太小上下文断裂、
问答时拿到的片段不完整。这里用递归字符切分器，按段落→句子→字符逐级回退找切点。
"""

from langchain_text_splitters import RecursiveCharacterTextSplitter

# 模块级单例：切分器无状态、构造有固定成本，全进程复用一个实例即可。
# 400/120 是这套 RAG 的既定参数（详见 docs/注释风格指南.md）：
# 400 字符约等于一段完整语义；120 重叠让跨块边界的句子仍能在相邻块里还原，
# 否则一句关键话正好卡在切分点被拆成两半，两边都语义不全、谁都召回不好。
_splitter = RecursiveCharacterTextSplitter(
    chunk_size=400,
    chunk_overlap=120,
)


def split(text: str) -> list[str]:
    """把整篇文本切成块列表，交给后续逐块向量化入库。

    Args:
        text: loaders.parse_bytes 解析出的纯文本全文。
    Returns:
        字符串块列表；传入空文本时返回空列表。
    坑：这里只返回纯字符串、不带来源元数据；doc_id/file_name 是到
    vectorstore.store_chunks 才统一塞进 metadata 的，别指望本函数带回。
    """
    return _splitter.split_text(text)
