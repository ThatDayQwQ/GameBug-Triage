"""检查某个 Milvus 集合的加载状态与内容分布（GameBug-Triage 版）。

用法：
    cd Knowledge
    .venv/Scripts/python.exe RAG_test_file/check_all.py
    .venv/Scripts/python.exe RAG_test_file/check_all.py gamebug_spec

默认检查 gamebug_bugcase；可通过位置参数或环境变量 TARGET_COLLECTION 切换。
Milvus 重启后集合需要重新 load 才能查询，本脚本会等待加载完成。
"""
import os
import sys
import time
from collections import Counter
from dotenv import load_dotenv
from pymilvus import MilvusClient

load_dotenv()

client = MilvusClient(uri=os.getenv('MILVUS_URI', 'http://localhost:19530'))
TARGET_COLLECTION = (sys.argv[1] if len(sys.argv) > 1
                     else os.getenv('TARGET_COLLECTION', 'gamebug_bugcase'))

# 本项目的元数据字段：案例库按 category_code 分组，规范库按 file_name 分组
SOURCE_CANDIDATES = ('category_code', 'file_name', 'source_file', 'doc_id')


def ensure_loaded(col: str, timeout: int = 60) -> bool:
    print(f'  load_state: {client.get_load_state(col)}')
    client.load_collection(col)  # 已加载时是无害的 no-op
    deadline = time.time() + timeout
    while time.time() < deadline:
        if 'Loaded' in str(client.get_load_state(col)):
            return True
        time.sleep(2)
    return False


def available_fields(col: str) -> set:
    desc = client.describe_collection(col)
    return {f['name'] for f in desc.get('fields', [])}


all_collections = client.list_collections()
if TARGET_COLLECTION not in all_collections:
    print(f'集合 {TARGET_COLLECTION} 不存在！当前库中有：{all_collections}')
else:
    stats = client.get_collection_stats(TARGET_COLLECTION)
    print(f'\n=== collection: {TARGET_COLLECTION}  (row_count={stats["row_count"]}) ===')

    if stats['row_count'] == 0:
        print('  集合为空，没有任何数据。')
    elif not ensure_loaded(TARGET_COLLECTION):
        print('  load 超时，检查 Milvus 是否完全启动（docker ps / 等 1 分钟）')
    else:
        fields = available_fields(TARGET_COLLECTION)
        src = next((c for c in SOURCE_CANDIDATES if c in fields), None)
        out_fields = [src] if src else list(fields)
        try:
            rows = client.query(collection_name=TARGET_COLLECTION, filter='',
                                output_fields=out_fields, limit=16384)
            if src:
                counter = Counter(r.get(src) for r in rows)
                for name, n in counter.most_common():
                    print(f'  {n:5d} chunks  {name or "未知"}')
                print(f'  → 共 {len(counter)} 组, {len(rows)} 条')
            else:
                print(f'  → 共 {len(rows)} 条（无可用分组字段）')
        except Exception as e:
            print('  无法读取：', e)
