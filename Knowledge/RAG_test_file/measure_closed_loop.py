"""确认闭环指标：从 MySQL 直查采纳率 / 平均确认时长 / 降级率 / 置信度校准。

在虚拟机上运行：
    cd /opt/gamebug-triage
    Knowledge/.venv/bin/python Knowledge/RAG_test_file/measure_closed_loop.py

说明：18 条演示种子工单，非自然流量；数字用于验证闭环链路，不代表线上统计。
"""
import subprocess
import json

DB = ['docker', 'exec', 'mysql', 'mysql', '-uroot', '-p123', '-t', 'gamebug_triage', '-e']


def mysql(sql: str) -> str:
    return subprocess.check_output(DB + [sql], stderr=subprocess.DEVNULL).decode('utf-8', 'replace')


QUERIES = {
    'overall': """
        SELECT COUNT(*) AS total,
               SUM(status='CONFIRMED') AS confirmed,
               SUM(ai_category_code IS NOT NULL) AS with_ai,
               SUM(status='CONFIRMED' AND ai_category_code IS NOT NULL) AS confirmed_with_ai,
               SUM(status='CONFIRMED' AND ai_category_code=final_category_code) AS adopted,
               ROUND(100*SUM(status='CONFIRMED' AND ai_category_code=final_category_code)
                     /NULLIF(SUM(status='CONFIRMED' AND ai_category_code IS NOT NULL),0),2) AS adopt_rate_pct,
               ROUND(AVG(CASE WHEN status='CONFIRMED' AND ai_category_code IS NOT NULL
                         THEN TIMESTAMPDIFF(SECOND,create_time,confirmed_at) END),1) AS avg_confirm_sec,
               SUM(degraded=1) AS degraded_cnt,
               ROUND(100*SUM(degraded=1)/COUNT(*),2) AS degraded_pct
        FROM bug_ticket
    """,
    'confidence_bucket': """
        SELECT CASE WHEN ai_confidence>=0.8 THEN 'H >=0.80'
                    WHEN ai_confidence>=0.6 THEN 'M 0.60-0.79' ELSE 'L <0.60' END AS bucket,
               COUNT(*) AS n,
               SUM(ai_category_code=final_category_code) AS adopted,
               ROUND(100*SUM(ai_category_code=final_category_code)/COUNT(*),1) AS adopt_pct,
               ROUND(AVG(ai_confidence),3) AS avg_conf
        FROM bug_ticket
        WHERE status='CONFIRMED' AND ai_category_code IS NOT NULL AND ai_confidence IS NOT NULL
        GROUP BY bucket ORDER BY bucket
    """,
    'ai_coverage': """
        SELECT SUM(ai_category_code IS NULL) AS ai_null,
               SUM(candidates_json IS NULL) AS candidates_null,
               SUM(evidence_json IS NULL) AS evidence_null,
               SUM(taxonomy_version IS NOT NULL) AS versioned
        FROM bug_ticket
    """,
}


def main():
    result = {}
    for name, sql in QUERIES.items():
        text = mysql(' '.join(sql.split()))
        print(f'=== {name} ===')
        print(text)
        result[name] = text
    return result


if __name__ == '__main__':
    main()
