"""Java 侧压测：分页 / 详情 / 提单并发，验证工单号唯一性。

在虚拟机上运行：
    cd /opt/gamebug-triage
    Knowledge/.venv/bin/python Knowledge/RAG_test_file/stress_java.py

管理员 token 用 application-local.yml 里的 jwt.secret 本地签发并写入 Redis，
避免把演示管理员密码写进脚本。测试工单跑完自动删除，不污染演示数据。
"""
import base64
import concurrent.futures
import hashlib
import hmac
import json
import subprocess
import time
from pathlib import Path

import requests

BASE = 'http://127.0.0.1:8072'
CFG = Path('/opt/gamebug-triage/application-local.yml')
S = requests.Session()


def b64(raw: bytes) -> str:
    return base64.urlsafe_b64encode(raw).rstrip(b'=').decode()


def make_admin_token() -> str:
    """用本地 jwt.secret 签发 role=ADMIN 的 token，并登记到 Redis。"""
    secret = None
    for ln in CFG.read_text(encoding='utf-8', errors='replace').splitlines():
        if ln.strip().startswith('secret:'):
            secret = ln.split(':', 1)[1].split('#')[0].strip()
    if not secret:
        raise RuntimeError('jwt.secret not found in application-local.yml')
    admin_id = subprocess.check_output(
        ['docker', 'exec', 'mysql', 'mysql', '-uroot', '-p123', '-N', '-B', '-e',
         "SELECT id FROM gamebug_triage.admin WHERE username='admin' LIMIT 1"],
        stderr=subprocess.DEVNULL).decode().strip()
    header = b64(json.dumps({'alg': 'HS256', 'typ': 'JWT'}, separators=(',', ':')).encode())
    payload = b64(json.dumps(
        {'claims': {'id': int(admin_id), 'username': 'admin', 'role': 'ADMIN'},
         'exp': int(time.time()) + 14 * 24 * 3600}, separators=(',', ':')).encode())
    sig = b64(hmac.new(secret.encode(), f'{header}.{payload}'.encode(), hashlib.sha256).digest())
    token = f'{header}.{payload}.{sig}'
    subprocess.run(['docker', 'exec', 'redis1', 'redis-cli', '-a', '1234', '-n', '2',
                    'SET', token, token, 'EX', '1209600'],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    return token


def player_token() -> str:
    r = S.post(BASE + '/user/login',
               data={'username': 'player01', 'password': '123456'}, timeout=30)
    j = r.json()
    if j.get('code') != 0:
        raise RuntimeError(f'player login failed: {j}')
    return j['data']


def timed(call):
    t = time.perf_counter()
    try:
        r = call()
        ok = r.status_code == 200 and r.json().get('code') == 0
        return {'ok': ok, 's': time.perf_counter() - t}
    except Exception as e:
        return {'ok': False, 's': time.perf_counter() - t, 'error': repr(e)}


def parallel(fn, n, workers):
    with concurrent.futures.ThreadPoolExecutor(max_workers=workers) as ex:
        return list(ex.map(fn, range(n)))


def stat(res):
    xs = sorted(r['s'] for r in res)
    ok = sum(1 for r in res if r.get('ok'))
    return {'n': len(xs), 'ok': ok, 'p50': round(xs[len(xs) // 2], 3),
            'p95': round(xs[min(len(xs) - 1, int(len(xs) * 0.95))], 3),
            'max': round(xs[-1], 3)}


def cleanup(ticket_nos):
    if not ticket_nos:
        return
    values = ','.join(f"'{t}'" for t in ticket_nos)
    subprocess.run(['docker', 'exec', 'mysql', 'mysql', '-uroot', '-p123', '-e',
                    f'DELETE FROM gamebug_triage.bug_ticket WHERE ticket_no IN ({values})'],
                   stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    print(f'cleaned {len(ticket_nos)} load-test tickets')


def main():
    at, pt = make_admin_token(), player_token()
    AH, PH = {'Authorization': at}, {'Authorization': pt}

    page = parallel(lambda i: timed(lambda: S.get(
        BASE + '/admin/tickets',
        params={'page': 1 + (i % 3), 'size': 10, 'status': 'CONFIRMED' if i % 2 else ''},
        headers=AH, timeout=30)), 60, 10)

    records = S.get(BASE + '/admin/tickets', params={'page': 1, 'size': 5},
                    headers=AH, timeout=30).json()['data']['records']
    dids = [x['id'] for x in records[:5]]
    detail = parallel(lambda i: timed(lambda: S.get(
        BASE + f'/admin/tickets/{dids[i % len(dids)]}', headers=AH, timeout=30)), 30, 5)

    def submit(i):
        data = {'title': f'LOAD测试{i}',
                'content': f'加载测试唯一标记 LOADMARK{i} 客户端崩溃 登录时闪退',
                'platform': 'Android', 'appVersion': '1.8.3', 'playerCategoryCode': 'OTHER'}
        t = time.perf_counter()
        try:
            j = S.post(BASE + '/user/feedback', data=data, headers=PH, timeout=180).json()
            return {'ok': j.get('code') == 0, 's': time.perf_counter() - t,
                    'ticketNo': (j.get('data') or {}).get('ticketNo')}
        except Exception as e:
            return {'ok': False, 's': time.perf_counter() - t, 'error': repr(e)}

    submit_res = parallel(submit, 10, 5)
    ticket_nos = [r['ticketNo'] for r in submit_res if r.get('ticketNo')]
    try:
        out = {'page_list': stat(page), 'ticket_detail': stat(detail), 'submit': stat(submit_res),
               'unique_ticketNos': len(set(ticket_nos)), 'submitted': ticket_nos}
        print(json.dumps(out, ensure_ascii=False, indent=2))
    finally:
        cleanup(ticket_nos)


if __name__ == '__main__':
    main()
