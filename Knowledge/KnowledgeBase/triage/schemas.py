"""分诊接口的数据契约（Pydantic 模型）：Java → Python /triage 的出入参形状。

链路位置：Java POST :8000/triage 的 JSON body → TriageRequest；
Python 处理结果 → TriageResponse 回给 Java，Java 据此回写 bug_ticket 的 ai_* 字段。

字段命名：本模块**刻意用驼峰**（ticketNo / categoryCode / positiveExamples），
与 Java 侧 TriageRequest / TriageResponse DTO 字段名一一对应，直接用 Jackson 序列化，
省掉下划线/驼峰转换层。这与 ingestion/schemas.py 用下划线不同——
历史链路是 Java 手动转下划线，新链路统一用 DTO 驼峰，两种约定并存，互不混用。

坑：categories 由 Java 每次从 MySQL 查 active=1 的分类整批传入，Python 不直连 MySQL；
confidence/score/similarity 用 float，Java 侧用 BigDecimal 接收，序列化为数字即可。
"""

from pydantic import BaseModel, Field


class CategoryCard(BaseModel):
    """单张分类卡：code/name/定义/关键词/正反例，全部进分诊 prompt。

    definition/keywords/正反例允许为空——种子分类都有，但管理端可能新增空定义分类，
    不能因为空字段导致整个请求校验失败。
    """
    code: str
    name: str
    definition: str = ""
    keywords: str = ""
    positiveExamples: str = ""
    negativeExamples: str = ""


class Candidate(BaseModel):
    """Top-3 候选分类及分数。"""
    code: str
    score: float


class Evidence(BaseModel):
    """Top-5 相似案例证据。"""
    caseId: str
    snippet: str
    similarity: float


class TriageRequest(BaseModel):
    """一次分诊请求，字段来自 Java FeedbackServiceImpl 组装的 TriageRequest DTO。

    ticketNo: 工单号，仅用于日志串联，不参与分类。
    title/content: 工单原文，是分类的主要依据。
    playerCategoryCode: 玩家自报分类，仅作参考——prompt 里明确告诉 LLM 这是猜测。
    taxonomyVersion: 分类体系版本，随请求带回，Java 存进工单快照。
    categories: 全量启用分类卡（26 叶子 + OTHER），不做分类检索，全量进 prompt 防漏召回。
    """
    ticketNo: str
    title: str
    content: str
    platform: str = ""
    appVersion: str = ""
    playerCategoryCode: str = ""
    taxonomyVersion: int = 1
    categories: list[CategoryCard] = Field(default_factory=list)


class TriageResponse(BaseModel):
    """分诊结果：Java 据此回写 bug_ticket 的 ai_* 字段。

    categoryCode: 保证落在请求的 categories 白名单内，否则兜底 OTHER。
    confidence: 三信号融合分（0~1），只决定队列排序，不自动确认。
    priority: HIGH / NORMAL / LOW。
    candidates: 证据分类聚合的 Top-3。
    evidence: Top-5 相似案例。
    degraded: 任一环节（rerank/LLM/检索）失败标记，Java 置 degraded=1。
    """
    categoryCode: str
    categoryName: str
    confidence: float
    priority: str
    reason: str
    candidates: list[Candidate] = Field(default_factory=list)
    evidence: list[Evidence] = Field(default_factory=list)
    degraded: bool = False
