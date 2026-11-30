"""案例回流 HTTP 入口：POST /index/cases，管理员纠正工单分类后调用（P4 用）。

链路位置：Java TicketServiceImpl.confirm（final != ai 时）→ RestClient POST :8000/index/cases
→ 本路由 → 拼结构化案例文本 → vectorstore.upsert_case（显式 case_id）→ invalidate_bm25。

坑：
- 必须调用 invalidate_bm25，否则新案例进不了 BM25 通道（缓存永不失效的老 bug）。
- case_id 用 ticket_no 或 ticket_{id}，保证同一工单多次纠正只覆盖一条案例。
- 只放症状/场景/触发/最终分类，不放玩家昵称等隐私。
"""

from fastapi import FastAPI
from pydantic import BaseModel

from ..ingestion.vectorstore import upsert_case
from ..retrieval.bm25_index import invalidate_bm25

app = FastAPI(title="Case Index")

COLLECTION = "gamebug_bugcase"


class CaseIndexRequest(BaseModel):
    """案例回流入参，字段驼峰与 Java CaseIndexRequest DTO 对齐。

    ticketNo: 工单号，作为 case_id 保证幂等（同一工单纠正多次覆盖同一条）。
    title/content: 工单原文，拼成案例的症状描述。
    platform/appVersion: 场景信息。
    categoryCode: 管理员最终确认的分类，作为案例的「最终分类」标签。
    playerCategoryCode: 玩家自报分类，仅作 metadata 参考。
    """
    ticketNo: str
    title: str
    content: str
    platform: str = ""
    appVersion: str = ""
    categoryCode: str
    playerCategoryCode: str = ""


@app.post("/index/cases")
async def index_case(req: CaseIndexRequest):
    """按 case_id upsert 一条纠正案例，并使 BM25 缓存失效。

    Args:
        req: 案例回流入参，Java `TicketServiceImpl.confirm` 在「管理员纠正了 AI 分类」时传来。
            含 ticketNo（用作 case_id）、title/content/platform/appVersion（拼案例正文）、
            categoryCode（管理员最终确认的分类）、playerCategoryCode（仅存 metadata 参考）。

    Returns:
        {"success": True, "caseId": "ticket_<工单号>"}。Java 侧只关心是否抛异常，
        不解析返回体；upsert 失败会抛异常，由 Java 的 try-catch 记 warn 日志。
    """
    case_id = f"ticket_{req.ticketNo}"
    # 结构化案例文本：症状 + 场景 + 触发 + 最终分类，与检索侧的案例卡格式一致
    text = (
        f"[症状] {req.title}\n{req.content}\n"
        f"[场景] {req.platform} / {req.appVersion}\n"
        f"[最终分类] {req.categoryCode}"
    )
    metadata = {
        "case_id": case_id,
        "category_code": req.categoryCode,
        "title": req.title,
        "source_type": "FEEDBACK",
        "file_name": case_id,   # 检索结果用它标注来源
    }
    upsert_case(case_id, text, metadata)
    # 关键：新案例写进 Milvus 后清 BM25 缓存，下次检索自动重建，新案例才能被关键词通道召回
    invalidate_bm25(COLLECTION)
    return {"success": True, "caseId": case_id}
