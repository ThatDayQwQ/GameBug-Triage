"""独立评测集评测：检索端 + 分诊端。

独立集样本不在案例库里，命中判定按 category_code：
  - Hit Rate@4：Top-4 结果里有没有 category_code == 标准答案的案例
  - MRR：第一个同分类案例排名的倒数均值

关键修复：生产 retrieve() 的 RRF 融合里，BM25 候选会覆盖向量候选的元数据，
返回结果不带 case_id/category_code。所以命中判定必须用「内容前缀 -> category_code」
从 Milvus 回查，不能直接读结果字段（否则命中率恒为 0）。

用法：
    cd /opt/gamebug-triage
    Knowledge/.venv/bin/python Knowledge/RAG_test_file/eval_independent_gamebug.py
    # 只重跑检索端、复用已有分诊结果：
    Knowledge/.venv/bin/python Knowledge/RAG_test_file/eval_independent_gamebug.py --retrieval-only
"""
import os
import sys
import json
import asyncio
import urllib.request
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

TESTSET = KB / 'Test_result' / 'testset_independent.jsonl'
OUT = KB / 'Test_result' / 'independent_metrics_gamebug.json'
API = 'http://127.0.0.1:8000'
COLLECTION = 'gamebug_bugcase'
K = 4

CARDS = json.loads((KB / 'Test_result' / 'category_cards.json').read_text(encoding='utf-8'))
WHITELIST = {c['code'] for c in CARDS}


def load_testset():
    return [json.loads(l) for l in open(TESTSET, encoding='utf-8') if l.strip()]


def build_content_category_map():
    """从 Milvus 取 内容前缀 -> category_code，供检索结果回查。"""
    docs = build_vs(COLLECTION, auto_id=False).similarity_search('游戏', k=100)
    return {d.page_content[:200]: d.metadata.get('category_code')
            for d in docs if d.metadata.get('category_code')}


def triage(question):
    payload = {'ticketNo': 'IND', 'title': '', 'content': question,
               'platform': 'Android', 'appVersion': '1.8.3',
               'playerCategoryCode': 'OTHER', 'taxonomyVersion': 1, 'categories': CARDS}
    req = urllib.request.Request(API + '/triage', data=json.dumps(payload).encode(),
                                 headers={'Content-Type': 'application/json'})
    try:
        with urllib.request.urlopen(req, timeout=180) as r:
            return json.loads(r.read().decode())
    except Exception as e:
        return {'error': repr(e)}


async def eval_retrieval(testset):
    cmap = build_content_category_map()
    print(f'  案例分类映射 {len(cmap)} 条', flush=True)
    hits, rr = 0, 0.0
    detail = []
    for item in testset:
        res = await retrieve(item['question'], COLLECTION, k=K, hybrid=True, recall_k=20)
        found = None
        for rank, r in enumerate(res, 1):
            text = str(r.get('content', ''))
            cat = r.get('category_code') or cmap.get(text[:200])
            if cat == item['answer']:
                found = rank
                break
        if found:
            hits += 1
            rr += 1 / found
        detail.append({'answer': item['answer'], 'rank': found})
    n = len(testset)
    return {'hit_rate': round(hits / n, 4), 'mrr': round(rr / n, 4),
            'hits': hits, 'n': n, 'detail': detail}


def eval_generation(testset):
    correct, halluc, errors = 0, 0, 0
    detail = []
    for item in testset:
        r = triage(item['question'])
        code = r.get('categoryCode')
        ok = code == item['answer']
        bad = code is not None and code not in WHITELIST
        correct += int(ok)
        halluc += int(bad)
        errors += int('error' in r)
        detail.append({'answer': item['answer'], 'pred': code, 'ok': ok,
                       'hallucinated': bad, 'confidence': r.get('confidence')})
    n = len(testset)
    return {'accuracy': round(correct / n, 4), 'correct': correct,
            'hallucination_rate': round(halluc / n, 4), 'hallucinated': halluc,
            'errors': errors, 'n': n, 'detail': detail}


async def main():
    retrieval_only = '--retrieval-only' in sys.argv
    testset = load_testset()
    print(f'独立评测集 {len(testset)} 条', flush=True)

    print('跑检索端...', flush=True)
    ret = await eval_retrieval(testset)
    print('  检索：', {k: v for k, v in ret.items() if k != 'detail'}, flush=True)

    if retrieval_only and OUT.exists():
        old = json.loads(OUT.read_text(encoding='utf-8'))
        gen = {'accuracy': old['generation']['accuracy'],
               'correct': old['generation']['correct'],
               'hallucination_rate': old['generation']['hallucination_rate'],
               'hallucinated': old['generation']['hallucinated'],
               'errors': old['generation']['errors'], 'n': old['generation']['n']}
        gen_detail = old['generation_detail']
        print('  分诊：复用已有结果', gen, flush=True)
    else:
        print('跑分诊端...', flush=True)
        g = eval_generation(testset)
        gen = {k: v for k, v in g.items() if k != 'detail'}
        gen_detail = g['detail']
        print('  分诊：', gen, flush=True)

    out = {'model': os.environ.get('MODEL_NAME'), 'source': 'independent',
           'note': '样本不在案例库内，按 category_code 判定；检索命中用内容回查避免 RRF 元数据丢失',
           'retrieval': {k: v for k, v in ret.items() if k != 'detail'},
           'generation': gen,
           'retrieval_detail': ret['detail'], 'generation_detail': gen_detail}
    OUT.write_text(json.dumps(out, ensure_ascii=False, indent=2), encoding='utf-8')
    print('已写入', OUT)


if __name__ == '__main__':
    asyncio.run(main())
