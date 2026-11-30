"""种子案例灌库脚本：首次创建 gamebug_bugcase 集合并灌 20 条案例。

运行（在 Knowledge/ 目录）：
    .venv/Scripts/python.exe seed_cases.py

说明：
- 案例只放「症状 + 场景 + 触发 + 最终分类」，不放玩家昵称等隐私（设计文档 7.1）。
- case_id 用 k001~k020 稳定主键（auto_id=False），重复运行会覆盖而非堆重复。
- 灌完调用 invalidate_bm25 清缓存，确保 BM25 通道能检索到新案例。

模块级常量：
    SEED_CASES: 三元组列表 `[(case_id, 案例正文, metadata), ...]`。
        - case_id: k001~k020，作为 Milvus 主键（auto_id=False 时必须显式给）；
        - 案例正文: 固定四段式「[症状]/[场景]/[触发]/[最终分类]」，
          与 api/cases.py 回流的新案例保持同一格式，检索侧无需区分来源；
        - metadata: 含 category_code（供 triage 投票与候选聚合）、
          source_type（KNOWN_ISSUE 表示人工整理的已知问题，区别于 FEEDBACK 回流）、
          title（案例标题，供前端证据列表展示）。
"""

import asyncio
import os
import sys

sys.path.insert(0, os.path.dirname(__file__))

from KnowledgeBase.ingestion.vectorstore import seed_cases
from KnowledgeBase.retrieval.bm25_index import invalidate_bm25

# (case_id, 案例正文, metadata)
SEED_CASES = [
    ("k001", "[症状] 进入副本加载到 90% 黑屏，重进无效\n[场景] 深渊回廊 / Android / 1.8.3\n[触发] 加载阶段\n[最终分类] CLIENT_CRASH",
     {"category_code": "CLIENT_CRASH", "source_type": "KNOWN_ISSUE", "title": "副本加载黑屏"}),
    ("k002", "[症状] 打团时帧率掉到 20，操作延迟但客户端没退出\n[场景] 团战 / iOS / 1.8.3\n[触发] 多人战斗\n[最终分类] CLIENT_LAG",
     {"category_code": "CLIENT_LAG", "source_type": "KNOWN_ISSUE", "title": "团战掉帧"}),
    ("k003", "[症状] 打开背包后整个界面点不动，只能强制关闭进程\n[场景] 背包界面 / PC / 1.8.2\n[触发] 打开背包\n[最终分类] CLIENT_FREEZE",
     {"category_code": "CLIENT_FREEZE", "source_type": "KNOWN_ISSUE", "title": "背包卡死"}),
    ("k004", "[症状] 更新到 1.8.3 卡在 60% 不动\n[场景] 版本更新 / Android / 1.8.3\n[触发] 资源更新\n[最终分类] CLIENT_INSTALL",
     {"category_code": "CLIENT_INSTALL", "source_type": "KNOWN_ISSUE", "title": "更新卡进度"}),
    ("k005", "[症状] 副本中反复弹出重连提示，断线后能连回\n[场景] 深渊回廊 / Android / 1.8.3\n[触发] 副本战斗中\n[最终分类] NET_DISCONNECT",
     {"category_code": "NET_DISCONNECT", "source_type": "KNOWN_ISSUE", "title": "副本反复重连"}),
    ("k006", "[症状] 延迟 500ms，技能放不出来，网络波动\n[场景] 竞技场 / PC / 1.8.3\n[触发] PVP\n[最终分类] NET_LATENCY",
     {"category_code": "NET_LATENCY", "source_type": "KNOWN_ISSUE", "title": "高延迟"}),
    ("k007", "[症状] 进游戏一直转圈后提示连接超时\n[场景] 登录阶段 / Android / 1.8.3\n[触发] 启动登录\n[最终分类] NET_LOGIN_TIMEOUT",
     {"category_code": "NET_LOGIN_TIMEOUT", "source_type": "KNOWN_ISSUE", "title": "登录超时"}),
    ("k008", "[症状] 大招按了没有反应，技能 CD 不转\n[场景] 战斗 / iOS / 1.8.3\n[触发] 释放技能\n[最终分类] GAMEPLAY_SKILL",
     {"category_code": "GAMEPLAY_SKILL", "source_type": "KNOWN_ISSUE", "title": "技能无响应"}),
    ("k009", "[症状] 暴击伤害显示负数，数值异常\n[场景] 战斗 / PC / 1.8.2\n[触发] 暴击\n[最终分类] GAMEPLAY_DAMAGE",
     {"category_code": "GAMEPLAY_DAMAGE", "source_type": "KNOWN_ISSUE", "title": "伤害数值异常"}),
    ("k010", "[症状] 通关副本后结算界面卡住，奖励没进背包\n[场景] 副本结算 / Android / 1.8.3\n[触发] 通关结算\n[最终分类] GAMEPLAY_DUNGEON",
     {"category_code": "GAMEPLAY_DUNGEON", "source_type": "KNOWN_ISSUE", "title": "结算卡住"}),
    ("k011", "[症状] 排位一直匹配不到对手，等待超过 5 分钟\n[场景] 排位赛 / iOS / 1.8.3\n[触发] 开始匹配\n[最终分类] GAMEPLAY_MATCH",
     {"category_code": "GAMEPLAY_MATCH", "source_type": "KNOWN_ISSUE", "title": "匹配不到人"}),
    ("k012", "[症状] 击杀 10 只怪的任务计数不涨，任务无法完成\n[场景] 主线任务 / Android / 1.8.3\n[触发] 击杀怪物\n[最终分类] QUEST_STUCK",
     {"category_code": "QUEST_STUCK", "source_type": "KNOWN_ISSUE", "title": "任务计数不涨"}),
    ("k013", "[症状] 主线任务完成但没弹奖励，背包没收到物品\n[场景] 主线任务 / PC / 1.8.3\n[触发] 完成任务\n[最终分类] QUEST_REWARD",
     {"category_code": "QUEST_REWARD", "source_type": "KNOWN_ISSUE", "title": "奖励未发放"}),
    ("k014", "[症状] 限时活动入口消失，找不到活动页面\n[场景] 活动中心 / Android / 1.8.3\n[触发] 打开活动\n[最终分类] ACTIVITY_RULE",
     {"category_code": "ACTIVITY_RULE", "source_type": "KNOWN_ISSUE", "title": "活动入口消失"}),
    ("k015", "[症状] 充值 328 月卡支付成功但游戏内没到账\n[场景] 商城充值 / iOS / 1.8.3\n[触发] 充值支付\n[最终分类] PAY_NOT_ARRIVED",
     {"category_code": "PAY_NOT_ARRIVED", "source_type": "KNOWN_ISSUE", "title": "充值未到账"}),
    ("k016", "[症状] 充值一次被扣了两笔钱，订单重复\n[场景] 商城充值 / Android / 1.8.2\n[触发] 支付\n[最终分类] PAY_DOUBLE",
     {"category_code": "PAY_DOUBLE", "source_type": "KNOWN_ISSUE", "title": "重复扣款"}),
    ("k017", "[症状] PC 端提示验证失败，账号密码正确但登不上\n[场景] 登录 / PC / 1.8.3\n[触发] 输入密码登录\n[最终分类] ACC_LOGIN",
     {"category_code": "ACC_LOGIN", "source_type": "KNOWN_ISSUE", "title": "登录验证失败"}),
    ("k018", "[症状] 没违规却被封号 30 天，需要申诉\n[场景] 账号 / Android / 1.8.3\n[触发] 登录时发现\n[最终分类] ACC_BAN",
     {"category_code": "ACC_BAN", "source_type": "KNOWN_ISSUE", "title": "误封申诉"}),
    ("k019", "[症状] 角色界面按钮被遮挡，点不到\n[场景] 角色界面 / iOS / 1.8.3\n[触发] 打开角色\n[最终分类] UI_LAYOUT",
     {"category_code": "UI_LAYOUT", "source_type": "KNOWN_ISSUE", "title": "界面遮挡"}),
    ("k020", "[症状] 公会频道发不出消息，聊天功能异常\n[场景] 公会聊天 / Android / 1.8.3\n[触发] 发送消息\n[最终分类] SOC_CHAT",
     {"category_code": "SOC_CHAT", "source_type": "KNOWN_ISSUE", "title": "聊天发送失败"}),
]


if __name__ == "__main__":
    print(f"seeding {len(SEED_CASES)} cases to gamebug_bugcase ...")
    n = asyncio.run(seed_cases(SEED_CASES))
    invalidate_bm25("gamebug_bugcase")
    print(f"done: {n} cases, BM25 cache invalidated")
