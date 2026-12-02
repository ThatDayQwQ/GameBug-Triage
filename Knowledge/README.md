# Knowledge 目录说明

本目录是 GameBug-Triage 的 Python AI 服务（`KnowledgeBase/`）及其评测脚本/数据。

原项目 RAG-KnowledgeBase（课程设计文档语料 `gamebug_kb`、120 条评测集、分块参数实验记录）的脚本与数据已清理，只保留本项目（`gamebug_bugcase` / `gamebug_spec`、20 条游戏 Bug 分类评测集）相关内容。

## 目录结构

```
Knowledge/
├── KnowledgeBase/          # FastAPI 服务源码（鉴权/检索/分诊/Agent/入库）
├── RAG_test_file/          # 可重复运行的评测脚本（见下表）
├── Test_result/            # 评测数据与结果（见下表）
├── .env / .env.example     # 模型名、Milvus/API 地址与密钥
├── docker-compose.yml      # Milvus 编排（版本已对齐虚拟机 v3.0.5）
├── seed_cases.py           # 案例种子脚本
├── requirements.txt        # Python 依赖
└── collection_acl.json     # 集合访问控制配置
```

## 评测脚本（`RAG_test_file/`）

统一运行方式（在虚拟机上）：

```bash
cd /opt/gamebug-triage
Knowledge/.venv/bin/python Knowledge/RAG_test_file/<脚本名>
```

| 脚本 | 用途 | 输出 |
|---|---|---|
| `gen_testset_gamebug.py` | 从 `gamebug_bugcase` 抽取 20 条真实案例生成评测集（症状为提问、分类为标准答案） | `Test_result/testset_gamebug.jsonl` |
| `gen_independent_testset.py` | 按 27 张分类卡生成 100 条**案例库之外**的独立样本，含 n-gram 查重（与案例库相似度 ≥0.45 的丢弃） | `Test_result/testset_independent.jsonl` |
| `eval_retrieval_gamebug.py` | 检索端评测：纯向量 vs 向量+BM25+RRF+rerank。已修复旧版用 `text` 读 BM25（实际字段为 `content`）导致指标低估的问题 | `Test_result/retrieval_metrics_gamebug.json` |
| `eval_retrieval_ablation.py` | 检索消融，直接走生产 `retrieve()` 路径，按内容前缀回查 case_id。与上一脚本互为交叉验证，正常应得到同一组数字 | `Test_result/retrieval_ablation_gamebug.json` |
| `eval_generation_gamebug.py` | 生成端评测：调真实 `/triage` 接口，判分类正确率与幻觉率（分类卡白名单），**自检索集** | `Test_result/generation_metrics_gamebug.json` |
| `eval_independent_gamebug.py` | **独立集评测**：检索 + 分诊，样本不在案例库内，按 category_code 判定；`--retrieval-only` 可只重跑检索、复用分诊结果 | `Test_result/independent_metrics_gamebug.json` |
| `stress_test_gamebug.py` | Python 侧 SSE 压测：1/5/10 并发的 QPS、首 token 延迟、6 会话串库检测 | `Test_result/stress_*.json` |
| `stress_java.py` | Java 侧压测：分页/详情/提单并发。本地签发 admin token，跑完自动删除测试工单 | 终端输出 |
| `measure_closed_loop.py` | 人工确认闭环：从 MySQL 查采纳率、平均确认时长、降级率、置信度分桶 | 终端输出 |
| `measure_latency.py` | 链路延迟拆解：发 12 路 triage 流量，聚合 vec/bm25/rrf/rerank 各阶段 P50/P95 | `Test_result/latency_*.json` |
| `check_db.py` | 列出 Milvus 集合及行数，标出本项目三个集合 | 终端输出 |
| `check_all.py` | 检查单个集合的加载状态与内容分布，默认 `gamebug_bugcase`，可传集合名参数 | 终端输出 |

> 两个 `check_*.py` 由原项目脚本改造而来：默认集合从 `gamebug_kb` 改为 `gamebug_bugcase`，
> 分组字段优先取 `category_code`，并标注本项目集合。

## 结果数据（`Test_result/`）

| 文件 | 内容 | 实测值 |
|---|---|---|
| `category_cards.json` | 27 张启用分类卡的 code/name/定义/关键词/正反例，评测时作为白名单与上下文传入 | — |
| `testset_gamebug.jsonl` | 20 条**自检索**评测集（直接取自案例库） | — |
| `testset_independent.jsonl` | 100 条**独立**评测集（案例库外，按分类卡生成，已查重） | — |
| `retrieval_metrics_gamebug.json` | 检索端结果（模型 `Qwen/Qwen3-8B`），自检索集 | 纯向量 Hit Rate@4 80% / MRR 0.800；混合 100% / 1.000 |
| `generation_metrics_gamebug.json` | 生成端结果（模型 `Qwen/Qwen3-8B`），自检索集 | 20/20 正确，幻觉率 0% |
| `independent_metrics_gamebug.json` | 独立集（100 条）检索+分诊结果，**泛化能力实测** | 检索 Hit Rate@4 68% / MRR 0.5408；分诊正确率 83% / 幻觉率 0% |
| `stress_python_20261201_161251.json` | 当前模型 `Qwen/Qwen3-8B` 的并发压测 | 1/5/10 并发 QPS 0.06/0.15/0.24 |
| `stress_python_newmodel_20261201.json` | 历史数据：`XingChenAGI/Xing4.0-29B` 压测，模型已回退，仅作对照，勿写入简历 | 1/5 并发 QPS 0.06/0.11 |

## 指标含义

### 一、检索端

| 指标 | 含义 | 本项目实测 |
|---|---|---|
| **Hit Rate@K**（命中率） | 前 K 条检索结果里包含正确答案的比例。K=4 即「前 4 条里有没有对的那条案例」。只关心有没有，不关心排第几 | 纯向量 80%（16/20）<br>混合 100%（20/20） |
| **MRR**（平均倒数排名） | Mean Reciprocal Rank。每条查询取「正确答案排名」的倒数（第 1 名=1，第 2 名=0.5，第 4 名=0.25），再对所有查询求平均。比 Hit Rate 更能反映排序质量 | 纯向量 0.800<br>混合 1.000 |
| **recall_k** | 宽召回阶段取多少条候选。本项目取 20：先召回 20 条，再精排到 4 条，避免一遍召回漏掉 | 20 |
| **K** | 最终返回给 LLM 的条数，即 Top-4 | 4 |
| **RRF** | Reciprocal Rank Fusion，倒数秩融合。把向量榜和 BM25 榜按「1/(60+排名)」加权合并，不依赖两路分数尺度是否一致 | rank_constant=60 |
| **rerank** | 用 `bge-reranker-v2-m3` 对融合后的候选重新打相关性分，取 Top-4。失败时降级为 RRF 原始排序（叫「双塔兜底」） | 精排 P50 399ms |
| **降级率** | rerank 调用失败、走兜底排序的请求占比。为 0 说明精排服务稳定 | 0%（0/24） |

> 注意：Hit Rate@4 和 MRR 才是检索质量指标；recall_k / K / RRF / rerank 是达到这个质量的手段和参数。

### 二、生成端（分诊）

| 指标 | 含义 | 本项目实测 |
|---|---|---|
| **分类正确率**（Accuracy） | AI 建议分类 == 案例标准答案的比例。20 条案例逐条调 `/triage` 接口比对 | 100%（20/20） |
| **幻觉率** | AI 输出了不在分类卡白名单里的 code 的比例。白名单是 27 张启用分类卡，输出其他 code 即算编造 | 0%（0/20） |
| **置信度** | 分诊结果的可信程度，0~1。由三部分加权：`0.6 × LLM 概率 + 0.3 × Top1 相似度 + 0.1 × 投票比例`。**只用于排序队列优先级，不决定自动通过**，所有工单仍要人工确认 | 0.67~0.96 |

> 诚实边界：自检索集上的 100% 是「案例库自检索」——评测集正是从案例库抽的，AI 能检索到同一条案例，存在数据泄漏，**不等于对真实新工单的泛化正确率**。
>
> **独立集才反映泛化能力**：100 条案例库外的新样本上，检索 Hit Rate@4 **68%** / MRR **0.5408**，分诊正确率 **83%** / 幻觉率 0%。这组数字比自检索 100% 更可信；17 条错误多为相近分类混淆（如 `CLIENT_FREEZE`→`CLIENT_CRASH`、`NET_LATENCY`→`NET_DISCONNECT`），符合业务直觉。
>
> **检索判定口径**：生产 `retrieve()` 的 RRF 融合里，BM25 候选会覆盖向量候选的元数据，返回结果不带 `case_id`/`category_code`。所以独立集检索命中用「内容前缀 → category_code」从 Milvus 回查判定；直接读结果字段会导致命中率恒为 0。

### 三、人工确认闭环

| 指标 | 含义 | 本项目实测 |
|---|---|---|
| **采纳率** | 已确认工单里，`AI 建议分类 == 管理员最终分类` 的占比。衡量 AI 建议有多少被原样采纳、无需纠正 | 66.7%（6/9） |
| **平均确认时长** | 从 `create_time` 到 `confirmed_at` 的秒数。衡量人工确认环节的效率 | 40.0s（20~60s） |
| **降级率** | `degraded=1` 的工单占比，表示 rerank/LLM/Milvus 任一环节失败、AI 建议为空的比例 | 5.6%（1/18） |
| **置信度分桶** | 按 `ai_confidence` 分高（≥0.8）/中（0.6~0.8）/低（<0.6）三档，分别看采纳率。用于验证置信度是否真的和准确度正相关 | 高 71.4%（7 条）<br>中 50.0%（2 条）<br>低 0 条 |

> 这 18 条是演示种子工单，非自然流量；数字用于验证闭环链路，不代表线上统计。

### 四、并发与性能

| 指标 | 含义 | 本项目实测 |
|---|---|---|
| **QPS** | Queries Per Second，每秒成功请求数 = 成功数 ÷ 总墙钟时间。衡量吞吐 | 并发 1/5/10：0.06 / 0.15 / 0.24 |
| **成功率** | HTTP 200 且业务 code=0 的请求占比 | 各并发档均 100% |
| **P50 / P90 / P95 / P99 / Max** | 延迟分位数。把全部请求延迟排序，P50 是中位数、P95 是 95% 请求的延迟上限、Max 是最慢的一次。比平均值更能反映长尾卡顿 | 端到端 P50 15~19s |
| **FTL（First Token Latency）** | 首 token 延迟，从发请求到流式返回第一个字的时间。衡量「多久开始出字」；和总时长分开看，能区分是排队慢还是生成慢 | P50 5~46ms |
| **wall** | 整档压测的总墙钟时间（秒） | 并发表见压测 JSON |
| **串库检测** | 6 个会话并发，每会话先埋一个唯一代号再复述，检查是否串话。验证 `contextvars` 请求级上下文隔离是否生效 | 6 会话零串库 |
| **各阶段延迟** | 检索链路分段耗时：vec（向量召回）、bm25（关键词召回）、rrf（融合）、rerank（精排） | vec P50 244ms<br>rerank P50 399ms |

> 端到端 15~19s 几乎全是 LLM 生成耗时；检索+精排加起来约 0.7s，首 token 只有几毫秒，
> 说明瓶颈在模型生成，不在检索链路或流式传输。

## 数据口径提醒

- **自检索集（20 条）vs 独立集（100 条）是两个口径，不能混写**：
  - 自检索集直接取自案例库，检索 100% / 分诊 100%，只证明「通道通、案例能被召回」，有数据泄漏；
  - 独立集是案例库外的新样本，检索 68% / 分诊 83%，才是**泛化能力**的真实体现。
  - 简历建议写独立集数字，并把「自检索 100% → 独立集 83%」的对比作为「懂评测、诚实标注数据泄漏」的加分项。
- **100 条独立集由 LLM 按分类卡生成**，虽经 n-gram 查重和人工抽查，但仍是合成数据，不等于线上真实工单分布。
- 简历中不要混入原项目指标（45.8%→96.7%、29.2%→90%、0.71/s→9.58/s），那是 `gamebug_kb` 语料的结果。
- 更多实测细节见 `docs/简历指标实测报告.md`（第八节为 2026-12-01 全量补测）。
