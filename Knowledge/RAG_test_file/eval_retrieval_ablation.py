"""检索消融（修正版）：按内容匹配评分，对比纯向量 vs 生产混合链路。

修正点：旧 eval_retrieval_gamebug.py 用 `text` 字段读 BM25 结果，而 BM25 实际返回
`content`，导致 BM25 文档被当成空文本丢弃，指标被低估。本脚本按内容前缀匹配，
并直接从生产 retrieve() 路径取结果，.class_id 缺失的 BM25 命中也能正确计分。

在虚拟机上运行：
    cd /opt/gamebug-triage
    Knowledge/.venv/bin/python Knowledge/RAG_test_file/eval_retrieval_ablation.py
"""
import os
import sys
import json
import asyncio
from pathlib import Path

HERE = Path(__file__).parent
KB = HERE.parent
sys.path.insert(0, str(KB.resolve()))

from dotenv import dotenv_values
for k, v in dotenv_values(KB / '.env').items():
    if v and k not in os.environ:
        os.environ[k] = v

from KnowledgeBase.ingestion.vectorstore import build_vs
from KnowledgeBase.retrieval.retriever import retrieve

COLLECTION = 'gamebug_bugcase'
K = 4
testset = [json.loads(l) for l in open(KB / 'Test_result/testset_gamebug.jsonl', encoding='utf-8') if l.strip()]


def build_case_map():
    """从 Milvus 取全部案例的 内容前缀 -> case_id 映射（metadata 带 case_id）。"""
    docs = build_vs(COLLECTION).similarity_search('游戏', k=100)
    return {d.page_content[:200]: d.metadata.get('case_id')
            for d in docs if d.metadata.get('case_id')}


def to_case_id(results, cmap):
    """生产混合链路里 BM25 命中不带 case_id，用内容前缀回查。"""
    out = []
    for r in results:
        text = str(r.get('content', ''))
        out.append(r.get('case_id') or cmap.get(text[:200]))
    return out


async def run_method(name, kwargs, cmap):
    hits, rr, ranks = 0, 0.0, []
    for item in testset:
        res = await retrieve(item['question'], COLLECTION, k=K, **kwargs)
        found = None
        for rank, cid in enumerate(to_case_id(res, cmap), 1):
            if cid == item['case_id']:
                found = rank
                break
        if found:
            hits += 1
            rr += 1 / found
            ranks.append(found)
    n = len(testset)
    return {'name': name, 'hit_rate': round(hits / n, 4), 'mrr': round(rr / n, 4),
            'hits': hits, 'n': n, 'ranks': ranks}


async def main():
    cmap = build_case_map()
    print(f'canonical cases: {len(cmap)}, testset: {len(testset)}')
    methods = [
        ('hybrid', {'hybrid': True, 'recall_k': 20}),
        ('vector_only', {'hybrid': False, 'recall_k': 20}),
    ]
    results = []
    for name, kw in methods:
        m = await run_method(name, kw, cmap)
        results.append(m)
        print(name, {k: v for k, v in m.items() if k != 'ranks'}, flush=True)
    out = {'model': os.environ.get('MODEL_NAME'), 'n': len(testset), 'methods': results}
    target = KB / 'Test_result' / 'retrieval_ablation_gamebug.json'
    target.write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding='utf-8')
    print('saved', target)


if __name__ == '__main__':
    asyncio.run(main())
