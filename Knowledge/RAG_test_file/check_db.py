"""检查 Milvus 里的集合与行数（GameBug-Triage 版）。

用法：
    cd Knowledge
    .venv/Scripts/python.exe RAG_test_file/check_db.py

输出会标出本项目用到的三个集合：
    gamebug_spec    —— 分类体系/规范
    gamebug_bugcase —— 真实 Bug 案例（评测集来源）
    kb_default      —— 旧版语料（历史遗留）
"""
import os
from dotenv import load_dotenv
from pymilvus import MilvusClient

load_dotenv()

URI = os.getenv('MILVUS_URI', 'http://localhost:19530')
PROJECT_COLLECTIONS = ('gamebug_spec', 'gamebug_bugcase', 'kb_default')

print('MILVUS_URI      =', URI)
print('EMBEDDING_MODEL =', os.getenv('EMBEDDING_MODEL'))

client = MilvusClient(uri=URI)
collections = set(client.list_collections())
for col in sorted(collections):
    rows = client.get_collection_stats(col)['row_count']
    tag = '  <-- 本项目' if col in PROJECT_COLLECTIONS else ''
    print(f'{col:24s} row_count = {rows}{tag}')

for col in PROJECT_COLLECTIONS:
    if col not in collections:
        print(f'提示：集合 {col} 不存在')
