"""链路延迟拆解：发一批真实 triage 请求，再解析 python.log 里各检索阶段耗时。

在虚拟机上运行：
    cd /opt/gamebug-triage
    Knowledge/.venv/bin/python Knowledge/RAG_test_file/measure_latency.py

输出：vec / bm25 / rrf / rerank 各阶段 P50/P95、rerank 降级率、端到端延迟。
"""
import os
import re
import sys
import json
import time
import asyncio
import urllib.request
import concurrent.futures
from pathlib import Path

HERE = Path(__file__).parent
KB = HERE.parent
sys.path.insert(0, str(KB.resolve()))

from dotenv import dotenv_values
for k, v in dotenv_values(KB / '.env').items():
    if v and k not in os.environ:
        os.environ[k] = v

LOG = Path('/opt/gamebug-triage/logs/python.log')
API = 'http://127.0.0.1:8000'
N_REQUESTS = 12
WORKERS = 5


def load_fixtures():
    cards = json.loads((KB / 'Test_result/category_cards.json').read_text(encoding='utf-8'))
    testset = [json.loads(l) for l in open(KB / 'Test_result/testset_gamebug.jsonl', encoding='utf-8') if l.strip()]
    return cards, testset


def send(i, question, cards):
    payload = {'ticketNo': f'LAT{i:03d}', 'title': '', 'content': question,
               'platform': 'Android', 'appVersion': '1.8.3',
               'playerCategoryCode': 'OTHER', 'taxonomyVersion': 1, 'categories': cards}
    req = urllib.request.Request(API + '/triage', data=json.dumps(payload).encode(),
                                 headers={'Content-Type': 'application/json'})
    t0 = time.perf_counter()
    try:
        with urllib.request.urlopen(req, timeout=180) as r:
            body = json.loads(r.read().decode())
        return {'ok': True, 's': round(time.perf_counter() - t0, 3), 'code': body.get('categoryCode')}
    except Exception as e:
        return {'ok': False, 's': round(time.perf_counter() - t0, 3), 'error': repr(e)}


def gen_traffic(cards, testset):
    before = len(LOG.read_text(encoding='utf-8', errors='replace').splitlines())
    qs = [t['question'] for t in testset[:N_REQUESTS]]
    with concurrent.futures.ThreadPoolExecutor(max_workers=WORKERS) as ex:
        results = list(ex.map(lambda p: send(*p), enumerate(qs)))
    print(f'traffic: {len(results)} requests, ok={sum(1 for r in results if r["ok"])}')
    return before, results


def percentile(xs, q):
    xs = sorted(xs)
    if not xs:
        return None
    return xs[min(len(xs) - 1, int(len(xs) * q))]


def parse_logs(before):
    lines = LOG.read_text(encoding='utf-8', errors='replace').splitlines()[before:]
    pat = re.compile(r'\[trace=([^\]]+)\] stage=(\w+) cost=(\d+)ms hits=(\d+)(.*)')
    stages, degraded, thresholds = {}, {'true': 0, 'false': 0}, []
    for ln in lines:
        m = pat.search(ln)
        if not m:
            continue
        _, stage, cost, _, rest = m.groups()
        stages.setdefault(stage, []).append(int(cost))
        if stage == 'rerank':
            if 'degraded=true' in rest:
                degraded['true'] += 1
            elif 'degraded=false' in rest:
                degraded['false'] += 1
        if stage == 'threshold':
            d = re.search(r'dropped (\d+) -> (\d+) \(th=([\d.]+)\)', rest)
            if d:
                thresholds.append({'before': int(d.group(1)), 'after': int(d.group(2)), 'th': float(d.group(3))})
    out = {}
    for name, xs in sorted(stages.items()):
        out[name] = {'n': len(xs), 'p50': percentile(xs, 0.5), 'p95': percentile(xs, 0.95),
                     'min': min(xs), 'max': max(xs)}
    out['rerank_degraded'] = degraded
    out['degraded_rate_pct'] = round(100 * degraded['true'] / max(1, sum(degraded.values())), 2)
    out['threshold_events'] = thresholds
    return out


def main():
    cards, testset = load_fixtures()
    before, client = gen_traffic(cards, testset)
    report = {'model': os.environ.get('MODEL_NAME'), 'stages': parse_logs(before)}
    lat = sorted(r['s'] for r in client if r['ok'])
    if lat:
        report['end_to_end'] = {'n': len(lat), 'p50': round(percentile(lat, 0.5), 3),
                                'p95': round(percentile(lat, 0.95), 3)}
    print(json.dumps(report, ensure_ascii=False, indent=2))
    out = KB / 'Test_result' / f'latency_{time.strftime("%Y%m%d_%H%M%S")}.json'
    out.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
    print('saved', out)


if __name__ == '__main__':
    main()
