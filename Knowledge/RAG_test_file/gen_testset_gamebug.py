"""从 gamebug_bugcase 案例库生成 20 条 QA 评测集。

每条案例取 [症状] + [场景] 组成提问，[最终分类] 作为标准答案，case_id 作为命中判定依据。
直接读 Milvus 集合，不依赖任何临时导出文件。

用法：
    cd /opt/gamebug-triage
    Knowledge/.venv/bin/python Knowledge/RAG_test_file/gen_testset_gamebug.py

输出：Knowledge/Test_result/testset_gamebug.jsonl
"""
import os
import re
import sys
import json
from pathlib import Path

HERE = Path(__file__).parent
KB = HERE.parent
sys.path.insert(0, str(KB.resolve()))

from dotenv import dotenv_values
for k, v in dotenv_values(KB / '.env').items():
    if v and k not in os.environ:
        os.environ[k] = v

from KnowledgeBase.ingestion.vectorstore import build_vs

COLLECTION = 'gamebug_bugcase'
OUT = KB / 'Test_result' / 'testset_gamebug.jsonl'


def main():
    docs = build_vs(COLLECTION, auto_id=False).similarity_search('游戏', k=100)
    print(f'案例库 {COLLECTION}：{len(docs)} 条')

    testset = []
    for d in docs:
        text = d.page_content
        cid = d.metadata.get('case_id')
        m_sim = re.search(r'\[症状\]\s*(.*?)(?=\n\[|$)', text, re.S)
        m_scene = re.search(r'\[场景\]\s*(.*?)(?=\n\[|$)', text, re.S)
        m_cat = re.search(r'\[最终分类\]\s*(\S+)', text)
        if not (m_sim and m_cat and cid):
            continue
        symptom = m_sim.group(1).strip().replace('\n', ' ')
        scene = m_scene.group(1).strip().replace('\n', ' ') if m_scene else ''
        category = m_cat.group(1).strip()
        q = f'玩家反馈：{symptom}。发生在{scene}。这个问题应该归为什么分类？'
        testset.append({
            'question': q,
            'answer': category,
            'case_id': cid,
            'category_code': d.metadata.get('category_code') or category,
            'title': d.metadata.get('title', ''),
            'source_file': f'case_{cid}',
        })

    OUT.write_text('\n'.join(json.dumps(x, ensure_ascii=False) for x in testset),
                   encoding='utf-8')
    print(f'已写入 {len(testset)} 条 -> {OUT}')
    for x in testset[:3]:
        print(json.dumps(x, ensure_ascii=False)[:200])


if __name__ == '__main__':
    main()
