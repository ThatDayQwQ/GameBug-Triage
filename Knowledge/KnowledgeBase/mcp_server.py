"""MCP server：把私域知识库检索暴露为标准 MCP 工具，是本服务对外的第二种消费方式。

第一种消费方式是 FastAPI HTTP（main.py：ingest / chat，供 Java 业务层转发）；
这一种是让大模型客户端（如 Claude Desktop）通过 MCP 协议直接把检索当工具调用，
不经过 Java。启动：python -m KnowledgeBase.mcp_server。

链路位置：本工具 → retrieval.retriever.retrieve → Milvus/BM25/rerank → 拼成文本返回。
注意：MCP 服务端有独立进程入口，所以这里也独立调用 load_dotenv()——
且必须放在 import retriever 之前，因为 retriever 在 import 时就读环境变量（决策 16）。
"""

import os
from dotenv import load_dotenv
import logging

load_dotenv()
# 先 load_dotenv、再 import 下面的 retriever：retriever 在 import 时读 RERANK_* 等
# 环境变量，顺序反了就会读到 None（决策 16 描述的那类 import 顺序地雷）。
from mcp.server.fastmcp import FastMCP
from .retrieval.retriever import retrieve

# 未指定集合时的兜底名，与 Java 侧 gamebug_spec 保持一致；可经 .env 覆盖
DEFAULT_COLLECTION = os.getenv("MCP_DEFAULT_COLLECTION", "gamebug_spec")

mcp = FastMCP("private-kb-server")
logger = logging.getLogger(__name__)


@mcp.tool()
async def knowledge_search(
    query: str,
    collection_name: str = DEFAULT_COLLECTION,
    k: int = 4,
) -> str:
    """检索用户私域知识库，把最相关的 k 条 chunk 拼成一段文本返回给大模型。

    何时调用：用户问题需要内部文档、公司资料、私有文件中的信息时。
    何时别用：实时新闻、公开互联网信息——那类应走联网搜索（retrieval/web_search），
    私域库里没有、也不该用它冒充事实来源。

    Args:
        query: 用户自然语言问题。
        collection_name: 知识库集合名（不同业务/用户隔离）；默认 gamebug_spec。
        k: 返回最相关的 k 条 chunk，默认 4。
    Returns:
        拼好的文本（含来源文件名与相关度）；无结果或异常时返回中文提示字符串，
        不抛异常——MCP 工具要把失败也变成模型能读懂的文本，避免打断对话。
    坑：score_threshold 显式传 None，即不做阈值过滤，召回质量全靠 RRF+rerank
    与 Top-k 截断；阈值过滤在检索侧本就有分支差异（决策 14），这里不依赖它。
    """
    try:
        # score_threshold=None：不按分数砍，交给检索侧的融合/精排与 Top-k 决定
        results = await retrieve(
            query,
            collection_name,
            k=k,
            score_threshold=None,
        )
    except Exception as e:
        # 检索异常转成文本返回，不让工具调用炸掉整个 MCP 会话；同时打 error 日志留痕
        logger.error(f"检索失败：{e}", exc_info=True)
        return f"知识库检索失败:{e}"

    # 空结果也返回可读文本，而不是空字符串——模型需要明确知道"库里没有"
    if not results:
        return "知识库中未找到相关资料"

    formatted = []
    for r in results:
        # 每条 chunk 标出来源文件与（若有）相关度，便于模型引用与用户溯源
        parts = [f"来源：{r.get('file_name','未知文件')}"]
        if r.get("score") is not None:
            score = r.get("score")
            parts.append(f"相关度：{score:.3f}")
        parts.append(r.get("content", ""))
        formatted.append("\n".join(parts))
    # 双换行分隔各条，给足视觉边界，降低模型把不同来源内容混在一起的概率
    return "\n\n".join(formatted)


if __name__ == "__main__":
    mcp.run()
