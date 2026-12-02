"""检索端评测（组件级）：纯向量 vs 向量+BM25+RRF+rerank。

【已修复】旧版用 `text` 字段读取 BM25 结果，而 BM25 实际返回 `content`，
导致 BM25 文档被当成空文本丢弃、指标低估（旧值 70%→80%）。
本版改为读 `content`，并用内容前缀回查 case_id，命中判定才正确。

结果写入 Test_result/retrieval_metrics_gamebug.json。

用法：
    cd Knowledge
    .venv/Scripts/python.exe RAG_test_file/eval_retrieval_gamebug.py

注：eval_retrieval_ablation.py 走生产 retrieve() 路径，本脚本直接组装组件，
两者互为交叉验证，正常应得到同一组数字。
"""
import os
import sys
import json
import httpx
from pathlib import Path

HERE = Path(__file__).parent
KB = HERE.parent
sys.path.insert(0, str(KB.resolve()))

from dotenv import dotenv_values
for k, v in dotenv_values(KB / '.env').items():
    if v and k not in os.environ:
        os.environ[k] = v

from KnowledgeBase.ingestion.vectorstore import build_vs
from KnowledgeBase.retrieval.bm25_index import get_bm25

TESTSET = KB / 'Test_result' / 'testset_gamebug.jsonl'
API = os.getenv('OPENAI_BASE_URL', 'https://api.siliconflow.cn/v1').rstrip('/')
KEY = os.getenv('OPENAI_API_KEY')
RERANK_MODEL = os.getenv('RERANK_MODEL', 'BAAI/bge-reranker-v2-m3')
COLLECTION = 'gamebug_bugcase'
K = 4
RECALL = 20


def load_testset():
    return [json.loads(l) for l in open(TESTSET, encoding='utf-8') if l.strip()]


def build_case_map():
    """从 Milvus 取 内容前缀 -> case_id，供 BM25 命中回查。"""
    docs = build_vs(COLLECTION, auto_id=False).similarity_search('游戏', k=100)
    return {d.page_content[:200]: d.metadata.get('case_id')
            for d in docs if d.metadata.get('case_id')}


def normalize(r):
    """关键修复：BM25 返回的是 content，不是 text。"""
    text = r.get('content') or r.get('text') or r.get('page_content') or ''
    cid = r.get('case_id') or (r.get('metadata') or {}).get('case_id')
    return {'text': text, 'case_id': cid,
            'score': r.get('score') or r.get('bm25_score') or 0}


def vector_search(query, k):
    vs = build_vs(COLLECTION, auto_id=False)
    docs = vs.similarity_search(query, k=k)
    return [normalize({'content': d.page_content, 'metadata': d.metadata}) for d in docs]


def bm25_search(query, k):
    bm = get_bm25(COLLECTION)
    return [normalize(r) for r in bm.search(query, k=k)] if bm else []


def rrf_fusion(lists, k=60):
    scores, items = {}, {}
    for lst in lists:
        for rank, r in enumerate(lst):
            key = r.get('case_id') or r['text'][:200]
            scores[key] = scores.get(key, 0) + 1 / (k + rank + 1)
            items[key] = r
    return [items[x] for x in sorted(scores, key=lambda x: -scores[x])]


def rerank(query, docs, top_n):
    docs = [d for d in docs if d['text'].strip()]
    if not docs:
        return []
    try:
        resp = httpx.post(
            f'{API}/rerank',
            headers={'Authorization': f'Bearer {KEY}'},
            json={'model': RERANK_MODEL, 'query': query,
                  'documents': [d['text'] for d in docs],
                  'top_n': min(top_n, len(docs)), 'return_documents': False},
            timeout=30)
        resp.raise_for_status()
        out = []
        for r in resp.json()['results']:
            d = dict(docs[r['index']])
            d['score'] = float(r['relevance_score'])
            out.append(d)
        return out
    except Exception as e:
        print('rerank 失败降级：', e)
        return docs[:top_n]


def metrics(testset, retrieve_fn, cmap):
    hits, rr = 0, 0.0
    for item in testset:
        res = retrieve_fn(item['question'])
        for rank, r in enumerate(res, 1):
            cid = r.get('case_id') or cmap.get(r['text'][:200])
            if cid == item['case_id'] or item['case_id'] in r['text']:
                hits += 1
                rr += 1 / rank
                break
    n = len(testset)
    return {'hit_rate': round(hits / n, 4), 'mrr': round(rr / n, 4),
            'hits': hits, 'n': n}


def main():
    testset = load_testset()
    cmap = build_case_map()
    print(f'测试集 {len(testset)} 条, 案例映射 {len(cmap)} 条, collection={COLLECTION}, K={K}')

    # 与 eval_retrieval_ablation.py 口径一致：两路都先宽召回再 rerank，
    # 唯一差别是纯向量不开 BM25。否则一个是「裸 Top-4」、一个是「Top-20+rerank」，数字没法比。
    print('跑纯向量（Top-20 召回 + rerank）...', flush=True)
    def pure_vector(q):
        return rerank(q, vector_search(q, RECALL), K)
    m1 = metrics(testset, pure_vector, cmap)
    print('  纯向量：', m1, flush=True)

    print('跑混合检索（向量+BM25+RRF+rerank）...', flush=True)
    def hybrid(q):
        v = vector_search(q, RECALL)
        b = bm25_search(q, RECALL)
        return rerank(q, rrf_fusion([v, b]), K)
    m2 = metrics(testset, hybrid, cmap)
    print('  混合检索：', m2, flush=True)

    out = {'model': os.environ.get('MODEL_NAME'),
           'pure_vector': m1, 'hybrid': m2,
           'note': '按内容匹配评分；旧版用 text 读 BM25 导致指标低估'}
    print(json.dumps(out, ensure_ascii=False, indent=2))
    target = KB / 'Test_result' / 'retrieval_metrics_gamebug.json'
    target.write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding='utf-8')
    print('已写入', target)


if __name__ == '__main__':
    main()
