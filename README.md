# GameBug-Triage 游戏 Bug 智能分诊中间件

> 面向游戏运营的玩家 Bug 提单场景：玩家提单 → AI 辅助分类 → 管理员确认。AI 只出建议、不做终判，所有工单必须经人工确认才生效，保证分类口径可控、责任可追溯。
>
> Java + Python 双服务架构：Spring Boot 承载鉴权 / 工单 / 分类体系 / 文档管理，FastAPI 承载混合检索与 LLM 分诊推理；RAG 侧为 Milvus 向量（bge-m3）+ BM25 关键词双通道召回、RRF 融合 + bge-reranker 精排，配套一套覆盖检索与分诊双端的评测体系。

## 项目亮点

- **双服务职责切分**：Java 侧负责身份、工单、分类、文档与附件，Python 侧只做「检索 + 推理」；Python 不可用时 Java 仍能落库并推进状态，不丢单
- **混合检索**：Milvus（bge-m3）向量召回 Top-20 + BM25（jieba 分词）关键词召回 Top-20，RRF 排名融合 → bge-reranker-v2-m3 精排 Top-4，rerank 异常时自动降级双塔排序
- **分诊可信可控**：置信度 = 0.6×LLM 概率 + 0.3×Top1 相似度 + 0.1×投票比例，只决定队列优先级、不自动通过；LLM 输出受 27 张分类卡白名单约束，越界归 `OTHER`
- **人工确认闭环**：状态机 `PENDING → PENDING_REVIEW → CONFIRMED`；管理员纠正分类时，工单自动回流为案例（upsert 进 Milvus），案例库随运营使用持续增长
- **评测驱动**：自建 20 条案例库自检索集 + 100 条分类卡生成的独立评测集（n-gram 查重 + 人工抽查），检索端测 Hit Rate@4 / MRR，分诊端测正确率 / 幻觉率
- **Agent 并发隔离**：LangGraph `create_agent` 全局单例 + `contextvars` 请求级上下文，并发请求零串库且无需逐请求重建

## 架构

```
┌─────────────────┐        HTTP + SSE          ┌────────────────────────────┐
│  Vue 3 前端      │ ─────────────────────────► │  Spring Boot 业务层         │
│  Nginx :5173    │  /user /admin /document    │  (Java 21, :8072)          │
│                 │  /chat /uploads            │  鉴权 / 工单 / 分类 / 文档   │
└─────────────────┘                            └─────────────┬──────────────┘
                                                             │ HTTP 同步调用
                                                             ▼
┌────────────┐  ┌────────────┐  ┌──────────────┐  ┌──────────────────────────┐
│ MySQL      │  │ Redis      │  │ 本地 /uploads │  │ FastAPI AI 能力层         │
│ 工单/分类   │  │ 登录态     │  │ 附件存储      │  │ (uvicorn :8000)          │
│ 文档/用户   │  │ 工单号序列  │  │              │  │ LangGraph + 分诊推理      │
└────────────┘  └────────────┘  └──────────────┘  └────────────┬─────────────┘
                                                               │
                                        ┌──────────────────────┼──────────────────┐
                                        ▼                      ▼                  ▼
                                 ┌─────────────┐      ┌──────────────┐   ┌──────────────┐
                                 │ Milvus      │      │ 硅基流动 API  │   │ Tavily       │
                                 │ gamebug_    │      │ Qwen / bge-m3│   │ 联网搜索      │
                                 │ bugcase +   │      │ / reranker   │   │（AI 助手）    │
                                 │ gamebug_spec│      │              │   │              │
                                 └─────────────┘      └──────────────┘   └──────────────┘
```

**分诊链路**：

```
玩家提单（multipart：文本字段 + 附件）
  → Java：附件落盘 → 工单号 Redis INCR → insert PENDING（先落库保底）
  → Java：同步调 Python POST /triage（携带全量 27 张分类卡作白名单）
      → 检索 gamebug_bugcase：相似历史案例 Top-4（混合检索）
      → 检索 gamebug_spec：分类判定规范 Top-4（混合检索）
      → LLM 输出 {categoryCode, confidence, reason}
      → 白名单校验：code 不在分类卡内 → 归 OTHER
      → 置信度融合 → priority（HIGH / NORMAL / LOW，Java 落库为 review_priority）
  → Java：回写 ai_* 字段，状态推到 PENDING_REVIEW（失败也推进，标 degraded=1）
  → 管理员在工单台确认或纠正 → CONFIRMED
      → 仅「纠正」时回调 POST /index/cases 案例回流（同 ticketNo upsert）
```

## 核心设计

### 1. 双服务边界与失败降级（`FeedbackServiceImpl` + `triage/service.py`）

Java 侧是业务主链路，Python 侧是能力增强，两者通过 HTTP 同步调用串联：

- **先落库后分诊**：工单以 `PENDING` 状态先入库，再调 Python 分诊——Python 挂了工单仍然存在，不会因为 AI 故障丢单
- **失败也推进状态**：分诊异常时 `ai_*` 字段留空、`degraded=1`、`reviewPriority=HIGH`，状态照常推到 `PENDING_REVIEW`，管理台标红提醒人工优先处理
- **快照式落库**：`ai_category_name` / `taxonomy_version` 随工单快照保存，分类后续改名或改定义不影响历史工单回放
- **主操作不被增强拖累**：管理员确认时「改库」是主操作，「案例回流」是增强操作；回流失败只记 warn 不回滚

### 2. 混合检索（`Knowledge/KnowledgeBase/retrieval/retriever.py` + `bm25_index.py`）

- **召回阶段（双通道）**：Milvus + bge-m3（COSINE）向量召回 Top-20；BM25（jieba 中英混合分词、英文术语整词保留）关键词召回 Top-20
- **融合**：RRF（Reciprocal Rank Fusion，`rank_constant=60`）按排名融合双通道结果，不依赖分数量纲，按 `content[:200]` 近似去重
- **精排阶段**：bge-reranker-v2-m3 对融合结果逐对打分，取 Top-4
- **容错**：rerank API 异常时指数退避重试（1/2/4/8/16s，跨过账户级 429 限流窗口），重试耗尽降级为 RRF 双塔排序，检索不中断
- **异步化**：rerank 用 `httpx.AsyncClient` 而非同步客户端——同步调用会阻塞事件循环，并发退化为串行

### 3. 分诊置信度与白名单（`Knowledge/KnowledgeBase/triage/service.py` + `prompt.py`）

- **白名单约束**：请求携带全量启用分类卡（26 张叶子 + `OTHER`），LLM 输出 code 必须落在白名单内，否则归 `OTHER`——从机制上消除「编造不存在的分类」
- **置信度融合**：`0.6 × LLM 自评分 + 0.3 × Top1 案例相似度 + 0.1 × 相似案例投票比`，结果映射为队列优先级；**只排序、不自动确认**
- **候选与证据**：返回 Top-3 候选分类与相似案例证据（`candidates_json` / `evidence_json`），管理员能看到「AI 为什么这么判」
- **LLM 兜底**：LLM 调用失败时按相似案例多数投票给出建议、`confidence=0.1`、`degraded=True`，不阻断人工流程

### 4. 人工确认闭环与案例回流（`TicketServiceImpl`）

- **状态机**：`PENDING`（已落库待分诊）→ `PENDING_REVIEW`（AI 建议就绪或已降级，待人工）→ `CONFIRMED`（已确认），AI 失败不新增状态
- **确认人不可伪造**：`ConfirmRequest` 刻意不含 `adminId` 字段，确认人一律取自 JWT claims
- **防重复确认**：已 `CONFIRMED` 的工单再次确认直接拒绝，避免覆盖确认人与时间
- **纠正才回流**：管理员采纳 AI 建议说明 AI 判对了，无需重复灌案例；只有纠正时才把「工单原文 + 最终分类」upsert 进 `gamebug_bugcase`，`case_id = "ticket_" + ticketNo` 保证同单多次纠正只留一条

### 5. Agent 并发隔离与流式（`Knowledge/KnowledgeBase/agent/graph.py` + `api/chat.py`）

- **全局单例 + 请求级上下文**：Agent 用 `create_agent` 只构建一次；请求级的集合名 / 阈值通过 `contextvars` 注入，工具函数执行时读取——多请求各自隔离、互不串库
- **必须在生成器内部 set**：FastAPI 的 SSE 响应生成器运行在独立 task，`set_request_context` 要在生成器内部调用，工具才能读到当前请求参数
- **SSE 流式**：token 级推送 + 15s 心跳保活 + 客户端断连捕获；Java 侧用 WebFlux 透传转发
- **前端必须用 fetch 而非 EventSource**：`EventSource` 无法携带 `Authorization` 头，改用 `fetch` + `ReadableStream` 手动解析 SSE 事件

## 评测体系

> 评测脚本见 `Knowledge/RAG_test_file/`，测试集与结果见 `Knowledge/Test_result/`，脚本逐项说明见 `Knowledge/README.md`。
> 全部指标在虚拟机（`192.168.100.128`，MySQL 3316 / Redis 6380 / Milvus 19530）真实运行测出，模型 `Qwen/Qwen3-8B`。

**方法论**：

- **两套测试集，口径必须分开**：
  - **自检索集（20 条）**：直接从 `gamebug_bugcase` 抽取，检索必然命中原文——只证明「链路通、能召回」，**有数据泄漏**；
  - **独立集（100 条）**：按 27 张分类卡的 definition / keywords / 正反例用 LLM 生成**案例库之外**的新场景，经 n-gram 查重（与案例库相似度 ≥0.45 丢弃）+ 人工抽查——测**泛化能力**。
- **检索端指标**：Hit Rate@K（Top-K 里有没有同分类案例）、MRR（同分类案例排名倒数均值）
- **分诊端指标**：分类正确率（AI 建议 == 标准答案）、幻觉率（输出不在白名单内的占比）

**检索端结果**：

| 测试集 | 配置 | Hit Rate@4 | MRR |
|---|---|---|---|
| 自检索集 20 条 | 纯向量 Top-20 + rerank | 80.0% | 0.800 |
| 自检索集 20 条 | **向量 + BM25 + RRF + rerank** | **100%** | **1.000** |
| **独立集 100 条** | **向量 + BM25 + RRF + rerank** | **68.0%** | **0.5408** |

消融实验（自检索集，生产 `retrieve()` 路径）：纯 BM25 单独召回 Hit Rate 0%（关键词通道单独不可用，但与向量互补后提升明显）；仅 RRF 不精排 70% / MRR 0.600；加 rerank 后 100% / 1.000——说明**融合负责召回覆盖、rerank 负责排序质量**。

**分诊端结果**：

| 测试集 | 样本 | 分类正确率 | 幻觉率 |
|---|---|---|---|
| 自检索集 | 20 | 100%（20/20） | 0% |
| **独立集** | **100** | **83.0%（83/100）** | **0%** |

独立集 17 条错误全部是**相近分类混淆**，无离谱误判：`CLIENT_FREEZE`→`CLIENT_CRASH`、`NET_LATENCY`→`NET_DISCONNECT`、`GAMEPLAY_DAMAGE`→`GAMEPLAY_SKILL`、`SOC_FRIEND`→`SOC_CHAT` 等，置信度集中在 0.48~0.84；另有 2 条降级（`pred=None`，LLM/检索失败兜底），占 2%。

**闭环与性能**：

| 维度 | 指标 | 实测 |
|---|---|---|
| 人工确认 | 采纳率 / 平均确认时长 / 降级率 | 66.7%（6/9）/ 40.0s / 5.6%（1/18） |
| 置信度校准 | ≥0.8 桶 / 0.6~0.8 桶采纳率 | 71.4%（7 条）/ 50.0%（2 条） |
| 检索分段 | 向量召回 / rerank P50 | 244ms / 399ms（P95 450ms / 775ms） |
| 端到端分诊 | P50 / P95 | 16.27s / 27.20s（瓶颈是 LLM 生成，检索+精排仅约 0.7s） |
| 并发压测 | QPS（并发 1/5/10） | 0.06 → 0.15 → 0.24，成功率 100% |
| 首 token | FTL P50 | 5 / 8 / 46 ms |
| 会话隔离 | 6 会话并发复述唯一代号 | 零串库 |
| Java 接口 | 分页 P95 / 详情 P95 | 67ms / 21ms |

**结论**：

1. **自检索 100% 不能当泛化指标**——评测集就是案例库原文，存在数据泄漏；独立集 68% / 83% 才是真实水平，两者差距本身就是评测设计是否懂行的分水岭；
2. **检索覆盖是分诊的基线，但不是硬上限**：独立集检索 68%、分诊 83%，说明 LLM 能靠分类卡定义补偿一部分检索未命中；反过来说，提升检索覆盖仍是降低 LLM 猜测成分的第一优先级；
3. **置信度与准确率正相关**：高置信桶采纳率 71.4% > 中置信桶 50%，说明融合公式有区分度，但因样本量小只能作方向性参考；
4. **瓶颈在生成端**：检索 + 精排合计约 0.7s，端到端 16s 几乎全是 LLM 生成耗时，首 token 仅 5~46ms 说明流式链路本身无瓶颈。

> 诚实边界：独立集由 LLM 按分类卡合成，虽经查重与抽查，仍不等于线上真实工单分布；20 条自检索集样本偏小。答辩时应主动说明样本来源与数据泄漏问题。

## 快速开始

### 1. 基础设施

**Milvus**（docker-compose 含 etcd + MinIO，见 `Knowledge/docker-compose.yml`）：

```bash
cd Knowledge
docker compose up -d
```

另需：**MySQL 8**（建库 `gamebug_triage`，导入 `sql/` 下建表与种子脚本）、**Redis 6+**。

### 2. Python 端（AI 能力层）

```bash
cd Knowledge
python -m venv .venv
.venv\Scripts\activate        # Linux/macOS: source .venv/bin/activate
pip install -r requirements.txt

cp .env.example .env          # 填入真实 API Key

uvicorn KnowledgeBase.main:app --host 0.0.0.0 --port 8000
```

**环境变量**（`Knowledge/.env`，`.env` 已被 gitignore）：

| 变量 | 说明 |
|---|---|
| `OPENAI_API_KEY` | 硅基流动 API Key |
| `OPENAI_BASE_URL` | 模型代理地址（默认 `https://api.siliconflow.cn/v1`） |
| `MODEL_NAME` | 对话模型（默认 `Qwen/Qwen3-8B`） |
| `EMBEDDING_MODEL` | 嵌入模型（默认 `BAAI/bge-m3`） |
| `RERANK_MODEL` | 重排模型（默认 `BAAI/bge-reranker-v2-m3`） |
| `MILVUS_URI` | Milvus 地址（默认 `http://localhost:19530`） |
| `REDIS_URL` | Redis 连接串 |
| `TAVILY_API_KEY` | Tavily 联网搜索 Key |

### 3. Java 端（业务后端）

```powershell
$env:DB_PASSWORD="你的MySQL密码"
$env:JWT_KEY="一段足够长的随机字符串"
$env:OSS_ACCESS_KEY_ID="你的OSS_ID"
$env:OSS_ACCESS_KEY_SECRET="你的OSS_SECRET"

mvn spring-boot:run
```

也可直接改 `application-local.yml`（已在 `.gitignore`，不会被提交）。启动后监听 `http://localhost:8072`，通过 `agent.base-url`（默认 `http://127.0.0.1:8000/`）调用 Python 服务——分诊 `/triage`、文档入库 `/documents/ingest`、案例回流 `/index/cases` 共用同一个 base-url。

### 4. 前端（Vue 3 + Element Plus）

```bash
cd frontend
pnpm install
pnpm dev
```

开发地址：`http://127.0.0.1:5173/`。Vite 已把 `/user`、`/admin`、`/document`、`/chat`、`/uploads` 代理到 Java `8072`，**后端不需要配置 CORS**；生产用 `frontend/nginx.conf` 做同源反向代理。

### 5. 文档入库（分类判定规范）

```bash
curl -X POST http://127.0.0.1:8000/documents/ingest \
  -H "Content-Type: application/json" \
  -d '{
    "doc_id": 1,
    "file_url": "https://your-oss-bucket/分类判定手册.pdf",
    "file_name": "分类判定手册.pdf",
    "file_type": "pdf",
    "collection_name": "gamebug_spec"
  }'
```

支持 `pdf` / `docx` / `md` / `txt`。文档经下载 → 解析 → 分块（400 字符 / 120 重叠）→ bge-m3 向量化 → 写入 Milvus。

### 6. 分诊接口（Java 内部调用）

```bash
curl -X POST http://127.0.0.1:8000/triage \
  -H "Content-Type: application/json" \
  -d '{
    "ticketNo": "T202612010001",
    "title": "副本加载黑屏",
    "content": "进入副本加载到 90% 黑屏，重进无效",
    "platform": "Android",
    "appVersion": "1.8.3",
    "taxonomyVersion": 1,
    "categories": [{"code": "CLIENT_CRASH", "name": "闪退/崩溃", "definition": "..."}]
  }'
```

返回：

```json
{
  "categoryCode": "CLIENT_CRASH",
  "categoryName": "闪退/崩溃",
  "confidence": 0.8688,
  "priority": "HIGH",
  "reason": "症状与相似案例高度一致，加载阶段崩溃",
  "candidates": [{"code": "CLIENT_CRASH", "score": 0.87}],
  "evidence": [{"caseId": "k001", "snippet": "进入副本加载到 90% 黑屏…", "similarity": 0.93}],
  "degraded": false
}
```

### 7. 流式对话（AI 复审助手）

```bash
curl -N -X POST http://127.0.0.1:8000/chat/stream \
  -H "Content-Type: application/json" \
  -d '{
    "session_id": "s1",
    "user_id": 1,
    "question": "这个工单为什么被判成闪退？"
  }'
```

> 集合名由 Agent 工具自行决定（`search_spec` 查分类规范、`search_cases` 查历史案例），请求里的 `collection_name` 字段已废弃，传了也会被忽略。

SSE 事件格式：

```
data: {"type": "token", "content": "因为"}
data: {"type": "token", "content": "该症状与案例 k001..."}
data: {"type": "done", "content": "完整回答文本"}
```

## 目录结构

```
├── src/main/java/com/gamebugtriage/   # Spring Boot 业务后端
│   ├── Controller/                    # user/（登录、分类、提单）admin/（登录、工单、分类、文档、Agent）
│   ├── Service/                       # 业务逻辑（分诊编排、确认闭环、案例回流）
│   ├── mapper/                        # MyBatis-Plus Mapper + XML 动态 SQL
│   ├── pojo/                          # entity / dto / vo
│   ├── config/                        # WebConfig（拦截器注册、静态资源映射）
│   ├── interceptors/                  # UserJwtInterceptor / AdminJwtInterceptor
│   ├── exception/                     # 全局异常处理
│   └── utils/                         # JwtUtil / ThreadLocalUtil / FileStorageUtil
├── frontend/                          # Vue 3 + Vite + TypeScript + Element Plus
│   ├── src/views/                     # 玩家端（登录/提单/成功）+ 管理端（工单/已确认/分类/文档/助手）
│   ├── src/api/                       # axios 封装 + SSE 解析（fetch + ReadableStream）
│   └── nginx.conf                     # 生产同源反向代理
├── Knowledge/                         # Python AI 能力层
│   ├── KnowledgeBase/
│   │   ├── main.py                    # FastAPI 入口（ingest + chat + triage + cases）
│   │   ├── api/                       # triage.py / chat.py / ingest.py / cases.py
│   │   ├── triage/                    # service.py（置信度融合+白名单）/ prompt.py / schemas.py
│   │   ├── agent/                     # graph.py（LangGraph Agent + contextvars）/ llm.py / memory.py
│   │   ├── retrieval/                 # retriever.py（混合检索）/ bm25_index.py / web_search.py
│   │   ├── ingestion/                 # chunker / loaders / embeddings / vectorstore / pipeline
│   │   └── common/                    # trace.py（trace id）/ security.py（集合 ACL）
│   ├── RAG_test_file/                 # 评测脚本（12 个，见 Knowledge/README.md）
│   ├── Test_result/                   # 评测集与结果
│   └── docker-compose.yml             # Milvus 编排
├── prototype/                         # 静态原型（10 个 HTML：登录/提单/工单台/分类/文档/助手）
├── docs/                              # 设计文档、改造计划、实测报告（本地）
├── sql/                               # schema.sql 建表 + seed.sql 种子数据
└── pom.xml
```

## 踩坑记录

开发过程中实际踩过并解决的坑，供参考：

1. **rerank 分数并非 0~1 归一化**：bge-reranker-v2-m3 返回的 `relevance_score` 呈双峰分布（相关对趋近 1、不相关对趋近 0，中位数仅 0.004）。曾用 0.5 阈值过滤导致检索结果被全量滤除（线上表现为「未检索到」）。教训：**第三方 API 的分数语义要先实测分布再使用**，阈值过滤要么按分支区分尺度、要么改用 Top-K 截断。
2. **BM25 返回 `content` 而不是 `text`**：写评测脚本时按 `text` 字段读 BM25 结果，导致 BM25 命中被当成空文本丢弃，检索指标被低估（旧值 70%→80%，修正后 80%→100%）。教训：**多通道结果合并前先对齐字段名**。
3. **RRF 融合会丢元数据**：融合时后写的通道会覆盖先写通道的字段，BM25 候选不带 `case_id` / `category_code`，导致按 ID 判定命中率恒为 0。评测必须用「内容前缀 → 元数据」回查，不能直接读融合结果的字段。
4. **SSE 生成器与 contextvars**：FastAPI 的 SSE 响应生成器运行在独立 task 中，`set_request_context` 必须在生成器内部调用，工具函数才能读到当前请求的参数，否则读到的是空上下文。
5. **EventSource 无法携带 Authorization**：浏览器原生 `EventSource` 不支持自定义请求头，JWT 鉴权下必须改用 `fetch` + `ReadableStream` 手动解析 SSE 分帧。
6. **工单号 Redis 计数器与存量数据脱节**：种子数据直接插入 MySQL 到 `T...0018`，Redis `ticket:seq:yyyyMMdd` 却从 0 开始，新提单直接 `Duplicate entry`。临时同步计数器解决；根治应在服务启动时用 `MAX(ticket_no)` 初始化。
7. **langchain-milvus 对不存在的 collection 会静默创建空库**：查询返回空结果但不报错，易与「检索无结果」混淆，需显式校验集合是否存在。
8. **Milvus `get_collection_stats` 的 row_count 异步滞后**：刚插入的数据统计可能显示为 0，验证入库应使用 `query` 实查计数。

## 相关技术

Java 21 / Spring Boot 3.5 / MyBatis-Plus 3.5 / MySQL 8 / Redis / 阿里云 OSS · Python / FastAPI / LangGraph / Milvus / bge-m3 / bge-reranker-v2-m3 / BM25（rank_bm25 + jieba）/ Tavily / SSE · Vue 3.5 / Vite 5 / TypeScript / Element Plus / Pinia / Nginx / Docker
