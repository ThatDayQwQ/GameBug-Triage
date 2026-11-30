"""分诊 HTTP 入口：POST /triage，Java 同步调用，返回分类建议。

链路位置：Java AgentServiceImpl.triage → RestClient POST :8000/triage → 本路由 →
triage/service.py → 混合检索 + LLM → TriageResponse 回给 Java 回写 bug_ticket。

坑：本路由用 async def，因为 retrieve() 是 async；里面 await triage()。
异常不在路由层吞——service 层已全兜底（降级返回 OTHER），若真有未捕获异常，
让 FastAPI 返回 500，Java 侧 catch 后照样走自己的降级，双保险。
与 ingest.py / chat.py 保持同一模式：app = FastAPI(...)，路由带完整路径。
"""

from fastapi import FastAPI

from ..triage.schemas import TriageRequest, TriageResponse
from ..triage.service import triage

app = FastAPI(title="Bug Triage")


@app.post("/triage", response_model=TriageResponse)
async def triage_endpoint(request: TriageRequest):
    """执行一次工单分诊。

    Args:
        request: Java `AgentServiceImpl.triage` 传来的分诊请求，FastAPI 按 Pydantic 模型
            自动反序列化。含工单原文、全量分类卡、taxonomyVersion 等字段。

    Returns:
        TriageResponse：分类建议、置信度、优先级、候选、证据、降级标记。
        本路由不做异常吞并——`triage()` 内部已全兜底，若仍抛异常说明是编程错误，
        让 FastAPI 返 500，Java 侧 catch 后走自己的降级，双保险。
    """
    return await triage(request)
