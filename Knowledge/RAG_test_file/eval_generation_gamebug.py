"""GameBug-Triage 生成端评测：用真实 /triage 接口跑案例集，LLM-as-Judge 判正确率与幻觉率。
正确率：AI 建议分类 == 案例最终分类
幻觉率：AI 给出的分类 code 不在启用分类白名单内（编造分类）
"""
import os,sys,json,urllib.request,re,subprocess
from pathlib import Path
ROOT=Path.cwd(); KB=ROOT/'Knowledge'
sys.path.insert(0,str(KB.resolve()))
from dotenv import dotenv_values
env=dotenv_values(KB/'.env')
for k,v in env.items():
    if v and k not in os.environ: os.environ[k]=v

TESTSET=ROOT/'Knowledge/Test_result/testset_gamebug.jsonl'
testset=[json.loads(l) for l in open(TESTSET,encoding='utf-8') if l.strip()]
API_BASE='http://192.168.100.128:8000'

# 加载全量分类卡（与真实提单链路一致）
_cat_rows=subprocess.check_output(['mysql','--protocol=TCP','-h192.168.100.128','-P3316','-uroot','-p123','-D','gamebug_triage','-N','-B','-e',
    'SELECT code,name,IFNULL(definition,\'\'),IFNULL(keywords,\'\'),IFNULL(positive_examples,\'\'),IFNULL(negative_examples,\'\') FROM bug_category WHERE active=1'],stderr=subprocess.DEVNULL).decode()
CATEGORY_CARDS=[]
for line in _cat_rows.splitlines():
    parts=line.split('\t')
    if len(parts)>=2:
        CATEGORY_CARDS.append({'code':parts[0],'name':parts[1],'definition':parts[2] if len(parts)>2 else '',
            'keywords':parts[3] if len(parts)>3 else '','positiveExamples':parts[4] if len(parts)>4 else '',
            'negativeExamples':parts[5] if len(parts)>5 else ''})
print('分类卡',len(CATEGORY_CARDS),'张')

def triage(q):
    payload={'ticketNo':'EVAL','title':'','content':q,'platform':'Android','appVersion':'1.8.3',
             'playerCategoryCode':'OTHER','taxonomyVersion':1,'categories':CATEGORY_CARDS}
    req=urllib.request.Request(API_BASE+'/triage',data=json.dumps(payload).encode(),
                               headers={'Content-Type':'application/json'})
    try:
        with urllib.request.urlopen(req,timeout=180) as r:
            return json.loads(r.read().decode())
    except Exception as e:
        return {'error':str(e)}

# 分类白名单（MySQL）
# 白名单从 API 拉取（用管理员分类接口）
import urllib.request as _u
import subprocess
_ws=subprocess.check_output(['mysql','--protocol=TCP','-h192.168.100.128','-P3316','-uroot','-p123','-D','gamebug_triage','-N','-e','SELECT code FROM bug_category WHERE active=1'],stderr=subprocess.DEVNULL).decode()
whitelist={x.strip():x.strip() for x in _ws.splitlines() if x.strip()}
print('白名单',len(whitelist),'类')

results=[]
for i,item in enumerate(testset,1):
    r=triage(item['question'])
    code=r.get('categoryCode')
    ok=code==item['answer']
    hallucinated=code is not None and code not in whitelist
    results.append({'case_id':item['case_id'],'gold':item['answer'],'pred':code,
                    'ok':ok,'hallucinated':hallucinated,'confidence':r.get('confidence'),
                    'error':r.get('error')})
    print(f"{i}/{len(testset)} {item['case_id']} gold={item['answer']} pred={code} {'OK' if ok else 'MISS'}",flush=True)

n=len(results)
correct=sum(1 for r in results if r['ok'])
halluc=sum(1 for r in results if r['hallucinated'])
errs=sum(1 for r in results if r['error'])
out={'total':n,'correct':correct,'accuracy':correct/n,'hallucinated':halluc,
     'hallucination_rate':halluc/n,'errors':errs,'details':results}
print(json.dumps({k:v for k,v in out.items() if k!='details'},ensure_ascii=False,indent=2))
(ROOT/'Knowledge/Test_result/generation_metrics_gamebug.json').write_text(
    json.dumps(out,ensure_ascii=False,indent=2),encoding='utf-8')
