"""分诊能力包：schemas（数据契约）/ prompt（拼装）/ service（检索+LLM+评分）。

与 api/triage.py 的关系：路由层只做薄封装，业务逻辑都在本包的 service.py。
"""
