"""入库接口的数据契约（Pydantic 模型）：定义跨服务字段与出入参形状。

链路位置：Java POST :8000/documents/ingest 的 JSON body → IngestRequest；
Python 处理结果 → IngestResponse 回给 Java。

字段命名约定：前端→Java 用驼峰，Java→Python 统一转成下划线，所以这里
全是 snake_case（doc_id / file_url / collection_name），不要改成驼峰。
坑：collection_name 由调用方直传，Python 侧不校验"该用户是否有权访问该集合"，
与 Java 侧同样裸奔（决策 1）；doc_id 只作为 metadata 写进向量，没有按它删除的能力。
"""

from pydantic import BaseModel


class IngestRequest(BaseModel):
    """一次文档入库请求，字段来自 Java AgentServiceImpl.ingestDocument。

    doc_id: MySQL document 表主键，回写 status 时要用；这里仅存进向量 metadata。
    file_url: OSS 公网直链，download_file 据此拉取文件字节。
    file_name: 原文件名，作为 metadata 让检索结果能标注来源。
    file_type: 扩展名（pdf/docx/md/txt），parse_bytes 据此选解析器。
    collection_name: Milvus 集合名，向量隔离单位；未传时 Java 侧兜底 gamebug_spec。
    """
    doc_id: int
    file_url: str
    file_name: str
    file_type: str
    collection_name: str


class IngestResponse(BaseModel):
    """入库结果：success/chunk_count 驱动 Java 回写 status，message 仅提示。

    chunk_count 来自 pipeline.run_ingest 的切块数；Java 侧据此置 status=1/2。
    """
    success: bool
    chunk_count: int
    message: str = "向量化完成"
