"""生成案例库之外的独立评测集（100 条）。

思路：用 27 张分类卡的 definition/keywords/positiveExamples/negativeExamples 作为约束，
让 LLM 生成**新场景**的玩家症状描述，并显式禁止照抄案例库原文。生成后做两道校验：
  1. 与案例库 20 条做字符 n-gram 相似度检查，过高的丢弃重生成；
  2. 输出里不能出现其他分类的特征词（靠 LLM 自检 + 分类卡负例约束）。

输出：Knowledge/Test_result/testset_independent.jsonl
字段：question / answer / case_id(=null) / category_code / source(=independent)

用法：
    cd /opt/gamebug-triage
    Knowledge/.venv/bin/python Knowledge/RAG_test_file/gen_independent_testset.py
"""
import os
import re
import sys
import json
import time
import httpx
from pathlib import Path

HERE = Path(__file__).parent
KB = HERE.parent
sys.path.insert(0, str(KB.resolve()))

from dotenv import dotenv_values
for k, v in dotenv_values(KB / '.env').items():
    if v and k not in os.environ:
        os.environ[k] = v

API = os.getenv('OPENAI_BASE_URL', 'https://api.siliconflow.cn/v1').rstrip('/')
KEY = os.getenv('OPENAI_API_KEY')
MODEL = os.getenv('MODEL_NAME', 'Qwen/Qwen3-8B')

CARDS = json.loads((KB / 'Test_result' / 'category_cards.json').read_text(encoding='utf-8'))
OUT = KB / 'Test_result' / 'testset_independent.jsonl'
PER_CARD = 4  # 27 张卡 × 4 = 108 条，留点余量后取 100

# 案例库原文，用于查重
CASE_TEXTS = [json.loads(l)['question'] for l in
              open(KB / 'Test_result' / 'testset_gamebug.jsonl', encoding='utf-8') if l.strip()]


def ngrams(s, n=3):
    s = re.sub(r'\s+', '', s)
    return {s[i:i + n] for i in range(len(s) - n + 1)}


def too_similar(text, threshold=0.45):
    a = ngrams(text)
    for case in CASE_TEXTS:
        b = ngrams(case)
        if not a or not b:
            continue
        if len(a & b) / min(len(a), len(b)) >= threshold:
            return True
    return False


def generate(card, attempt=0):
    """让 LLM 按分类卡生成新症状，返回 JSON 数组。"""
    existing = '\n'.join(f'- {t}' for t in CASE_TEXTS)
    prompt = f"""你是游戏运营的 Bug 分诊专家，正在为评测集构造**新样本**。

请严格依据下面的分类卡，生成 {PER_CARD} 条全新的玩家 Bug 反馈。

【分类卡】
- 分类 code：{card['code']}
- 分类名：{card['name']}
- 定义：{card['definition']}
- 关键词：{card['keywords']}
- 正例（禁止照抄，只是参考边界）：{card['positiveExamples']}
- 反例（这些不属于本类）：{card['negativeExamples']}

【硬性要求】
1. 每条都必须是「玩家视角的自然语言反馈」，30~90 字，带具体场景/动作/现象（如版本、地图、操作、报错）。
2. 必须属于本分类，但**不要复述上面的正例、关键词或下面已有案例的措辞**——要构造全新的场景。
3. 不要出现其他分类的典型现象。
4. 只输出 JSON 数组，不要 Markdown、不要解释。格式：
   [{{"symptom": "玩家反馈的具体症状", "scene": "发生场景"}}]

【已有案例（严禁重复或改写）】
{existing}

第 {attempt + 1} 次生成。"""

    resp = httpx.post(
        f'{API}/chat/completions',
        headers={'Authorization': f'Bearer {KEY}', 'Content-Type': 'application/json'},
        json={'model': MODEL, 'messages': [{'role': 'user', 'content': prompt}],
              'temperature': 0.9, 'max_tokens': 1200},
        timeout=180)
    resp.raise_for_status()
    content = resp.json()['choices'][0]['message']['content']
    m = re.search(r'\[.*\]', content, re.S)
    if not m:
        raise ValueError(f'no json array: {content[:200]}')
    return json.loads(m.group(0))


def main():
    items = []
    for idx, card in enumerate(CARDS, 1):
        got = []
        for attempt in range(3):
            try:
                raw = generate(card, attempt)
                for r in raw:
                    symptom = str(r.get('symptom', '')).strip()
                    scene = str(r.get('scene', '')).strip()
                    if not symptom or too_similar(symptom):
                        continue
                    q = f'玩家反馈：{symptom}。发生在{scene}。这个问题应该归为什么分类？'
                    got.append({'question': q, 'answer': card['code'], 'case_id': None,
                                'category_code': card['code'], 'title': f'独立集-{card["code"]}',
                                'source': 'independent'})
                if got:
                    break
            except Exception as e:
                print(f'  [{card["code"]}] 第{attempt+1}次失败: {e}', flush=True)
                time.sleep(2)
        items.extend(got[:PER_CARD])
        print(f'{idx}/{len(CARDS)} {card["code"]}: 生成 {len(got[:PER_CARD])} 条, 累计 {len(items)}', flush=True)

    items = items[:100]
    OUT.write_text('\n'.join(json.dumps(x, ensure_ascii=False) for x in items), encoding='utf-8')
    print(f'已写入 {len(items)} 条 -> {OUT}')
    for x in items[:5]:
        print(json.dumps(x, ensure_ascii=False)[:220])


if __name__ == '__main__':
    main()
