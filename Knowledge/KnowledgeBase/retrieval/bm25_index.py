# 混合检索通道
"""混合检索里的 BM25（关键词）通道，与 retriever.py 的向量通道互补。

启动时从 Milvus 把某 collection 的全量 chunk 拉到内存，用 jieba 分词后建
``BM25Okapi`` 稀疏索引；检索时按 BM25 分召回，再由 retriever 的 RRF 与向量通道
融合。BM25 对专有名词、术语的精确匹配强于纯向量，这正是引入混合检索的原因。

最大坑：``_BM25_CACHE`` 是进程级永久缓存，只有"不存在才建"的逻辑，没有任何
失效钩子——入库新文档后，缓存里的旧索引不会重建，新文档永远进不了 BM25 通道。
"""

import os
import re

import jieba
from pymilvus import MilvusClient
from rank_bm25 import BM25Okapi

# BM25 通道直连 Milvus；与向量通道共用同一 URI，但用自己的客户端拉全量
_MILVUS_URL = os.getenv("MILVUS_URI", "http://localhost:19530")

# 各库的来源字段命名可能不一致(有的写 file_name, 有的写 source_file), 按 collection
# 实际 schema 动态探测: 有则透传, 无则跳过, 避免"字段不存在"报错
_META_FIELDS = ("file_name", "source_file", "doc_id")


def tokenize(text: str) -> list[str]:
    """中英文分开治理，英文保留术语，中文走 jieba。

    Args:
        text: 待分词的原始文本，可为 None（按空串处理）；内部统一转小写。

    Returns:
        token 列表。英文/数字/技术符号（含 _ + # . @ -）整体保留不拆散，
        中文部分用 jieba 切分；顺序为「英文 token 在前，中文 token 在后」。
    """
    # 统一小写；英文/数字/技术符号（含 _ + # . @ -）整体保留，避免拆散术语
    text = (text or "").lower()
    tokens = re.findall(r"[a-z0-9_+#.@-]+", text)
    # 中文单独抽出后交给 jieba 分词
    zh = re.sub(r"[^\u4e00-\u9fff]", "", text)
    tokens += [t for t in jieba.cut(zh) if t.strip()]
    return tokens


def _load_all_chunks(collection_name: str) -> list[dict]:
    """从 Milvus 拉全量 chunk；输出字段按 collection 实际 schema 动态探测，避免字段不存在报错。

    Args:
        collection_name: 要拉取的 Milvus 集合名，如 "gamebug_spec" 或 "gamebug_bugcase"。

    Returns:
        chunk 列表，每项含 content（向量库里的 text 字段）、file_name / source_file
        （来源文件名，缺失时填「未知」），以及该集合实际存在的元字段（如 doc_id / case_id）。
        内部按 16384 条一页翻页拉取，覆盖大库。
    """
    client = MilvusClient(uri=_MILVUS_URL)
    # 先探测 schema：只请求真实存在的元字段，缺失的不放进 output_fields
    desc = client.describe_collection(collection_name)
    available = {f["name"] for f in desc.get("fields", [])}
    out_fields = ["text"] + [f for f in _META_FIELDS if f in available]

    client.load_collection(collection_name)
    # Milvus query 单次上限 16384; 分页拉取以覆盖大库
    rows: list[dict] = []
    page = 16384
    offset = 0
    while True:
        batch = client.query(
            collection_name=collection_name,
            filter="",
            output_fields=out_fields,
            limit=page,
            offset=offset,
        )
        rows.extend(batch)
        # 不足一页说明已到末尾；否则继续翻页
        if len(batch) < page:
            break
        offset += page

    chunks = []
    for r in rows:
        src = r.get("file_name") or r.get("source_file") or "未知"
        chunks.append(
            {
                **{k: r.get(k) for k in _META_FIELDS if k in available},
                "content": r.get("text", ""),
                "file_name": src,
                "source_file": src,
            }
        )
    return chunks


class Bm25Index:
    """单个 collection 的 BM25 索引：持有全量 chunk 与其分词后的稀疏索引。"""

    def __init__(self, collection_name: str):
        """构造时一次性建好索引，此后不随 collection 变化更新。

        Args:
            collection_name: 要建索引的 Milvus 集合名；构造时立即拉全量 chunk
                并对其 content 分词，大库首次构建较慢（万级 chunk 约 1~2 秒）。
        """
        # 索引在构造时一次性建好；之后 collection 内容变化不会反映到本对象
        chunks = _load_all_chunks(collection_name)
        self.chunks = chunks
        self.bm25 = BM25Okapi([tokenize(c["content"]) for c in chunks])

    def search(self, query: str, k: int = 20) -> list[dict]:
        """按 BM25 相关度召回 Top-k，返回带 bm25_score 的候选列表。

        Args:
            query: 检索查询串，内部会先经 `tokenize` 分词；分词结果为空时直接返回空列表。
            k: 召回条数上限，默认 20；实际返回数不超过索引内的 chunk 总数。

        Returns:
            候选列表，按 BM25 分数降序；每项是 chunk 的浅拷贝并额外带
            bm25_score 字段（供上层观察/调试，RRF 融合本身只用排名不看分数）。
            索引为空或查询分词为空时返回空列表。
        """
        # 空索引 / 空查询直接返回，避免 BM25Okapi 在无词查询上报错
        if not self.chunks:
            return []
        toks = tokenize(query)
        if not toks:
            return []
        scores = self.bm25.get_scores(toks)
        # 按分数降序取前 k 的下标
        top = sorted(range(len(scores)), key=lambda i: -scores[i])[:k]
        out = []
        for i in top:
            c = dict(self.chunks[i])
            # 带上 BM25 分，供上层观察/调试（RRF 融合本身只用排名）
            c["bm25_score"] = float(scores[i])
            out.append(c)
        return out


# 进程级缓存：每个 collection 一个 BM25Index。
# 坑：只有"不存在才创建"，没有任何失效钩子——新入库文档不会进缓存，
# 除非进程重启，否则 BM25 通道永远检索不到新文档。
_BM25_CACHE: dict[str, Bm25Index] = {}


def get_bm25(collection_name: str) -> Bm25Index:
    """取（必要时首次构建）某 collection 的 BM25 索引。

    Args:
        collection_name: 集合名，作为缓存键；首次访问时触发全量拉取 + 分词建索引。

    Returns:
        缓存中的 Bm25Index；命中直接返回，未命中则拉取全量 chunk 现场构建。
        注意：缓存原本永不失效，P3 起由 invalidate_bm25() 在案例写入后清理。
    """
    if collection_name not in _BM25_CACHE:
        _BM25_CACHE[collection_name] = Bm25Index(collection_name)
    return _BM25_CACHE[collection_name]


def invalidate_bm25(collection_name: str) -> None:
    """清掉某 collection 的 BM25 缓存，下次 get_bm25 时自动重建。

    链路位置：api/cases.py 在 upsert 案例成功后调用（管理员纠正回流，P4 用）。

    为什么必须有：原实现 _BM25_CACHE 是进程级永久缓存，只有「不存在才建」的逻辑。
    新案例写进 Milvus 后，BM25 通道仍用旧索引检索，新案例永远进不了关键词召回，
    除非重启进程——这是设计文档点名要修的真实 bug（案例闭环的关键一环）。

    Args:
        collection_name: 要失效的集合名，如 "gamebug_bugcase"。集合不在缓存里时
            静默返回（用 pop 的默认值），不抛 KeyError，便于重复调用。

    Returns:
        None。调用后不会立即重建索引，而是等下次 `get_bm25` 时惰性重建
        （首次重建需拉全量 chunk，可能慢 1~2 秒）。
    """
    _BM25_CACHE.pop(collection_name, None)
