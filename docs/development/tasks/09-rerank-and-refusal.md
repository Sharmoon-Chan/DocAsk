# 09 — 重排与校准拒答

**优先级：检索第二阶段。前置：02（评测）、03（正文索引）。消费者：04（引用登记）、05（执行记录）、公开精选。**

## 可直接分发的提示词

> 请执行问档 DocAsk 开发任务 09。先阅读 docs/development/README.md、docs/development/contracts.md §2、本任务书和 evaluation/README.md。在不改变权限边界、模型绑定和关闭时行为的前提下，给知识库检索加交叉编码器重排和基于重排分的拒答：向量召回 20 条候选，重排后取前 3；重排失败退回向量顺序。按本任务书预先登记的规则用 dev 集定阈值，test 集只评一次。交付代码、迁移、离线与真实 PostgreSQL 测试、评测结果和 docs/development/deliveries/09.md。

## 现状（2026-11-28 核对，提交 `ba57da8`）

- `RetrievalServiceImpl.query()`：授权 → KB 模型绑定 → 活动索引范围 → 查询向量 → `ChunkBgeM3Mapper.searchScoped`（KB + 活动 revision，L2 排序，LIMIT top-k = 3）→ 可选 `max-distance` 阈值（默认关）。
- `RetrievalHit` 固定 `metric = "l2"`；`RetrievalEnvelope` 带 `@JsonInclude(NON_NULL)`，`schemaVersion = 1`。
- 信封的消费者：`KnowledgeTools`、`DemoKnowledgeTool` 序列化；`CitationRegistry.parseEnvelope` 用默认 `ObjectMapper` 反序列化成 `RetrievalEnvelope`，**解析失败会静默返回 null、本轮不登记引用**；`JChatMind.readRetrievalOutcome` 只读 `retrievalId/status`；`DemoCatalogService` 把获准的工具结果原样放进公开精选。
- 模型目录只有 `LLM`、`EMBEDDING` 两类（`deploy/migrations/20261014-models.sql` 的 CHECK）。生产知识库绑定 `siliconflow-bge-m3`（`https://api.siliconflow.cn/v1`）。
- `db/jchatmind.sql` 在空表上建了 ivfflat 索引 `idx_chunk_bge_m3_embedding`（`lists = 100`）。现有查询没走它（evaluation/README §7）；候选数改成 20 后规划器可能改走它，`probes = 1` 时会漏结果且不报错。
- 评测（evaluation/README §7.2）：50 题冻结集，dev 30 题（23 有答案 + 7 无答案）、test 20 题（17 + 3）。正文切块在 `body-window-v2` 口径下 Hit@1 0.875、Hit@3 1.000；排第 1 还差 q006、q013、q016、q023、q032；无答案题检索级拒绝 0/10。距离阈值在 dev 上零误拒，到 test 上误拒 2/17。
- 生产 2026-10-19 起已改用 SiliconFlow（[status.md](../deliveries/status.md) §9），但历史评测（2026-10-17、10-18）用的是 `emrank.tech`，之后没有重跑，`evaluation/run-config.example.json` 也还指向它。`emrank.tech` 从 10-19 起持续 503，新的评测要换端点并重建索引。

## 范围

1. **迁移** `deploy/migrations/<日期>-09-drop-ivfflat.sql`：`DROP INDEX IF EXISTS idx_chunk_bge_m3_embedding;`，注释写明原因，以及片段到几万条时再换 HNSW（pgvector 0.8 起有 iterative scan）。不改 `db/jchatmind.sql`。
2. **配置** `app.retrieval.rerank.*`（`RetrievalSettings` 的嵌套类）：

   | 键 | 默认 | 说明 |
   | --- | --- | --- |
   | `enabled` | `false` | 关闭时行为、SQL 与信封 JSON 与现在完全相同 |
   | `model` | `BAAI/bge-reranker-v2-m3` | 服务商模型名 |
   | `candidate-k` | `20` | 向量召回候选数，夹取到 3–50 |
   | `min-score` | 空 | 重排分拒答阈值；空 = 不按重排分拒答；只能填本任务校准出的值 |
   | `timeout-ms` | `3000` | 单次重排调用上限 |

3. **重排调用**：复用该知识库绑定的向量模型接入（同一 base URL 与密钥，来自 `ModelCatalogService.embeddingForKnowledgeBase`），在 `ModelRuntimeService` 新增 `rerank(...)`，`POST {baseUrl}/rerank`。请求与响应字段以实测为准（预期请求 `model / query / documents / top_n / return_documents = false`，响应 `results[].index / relevance_score`）。只支持 `protocol = openai`，其余按「不支持」降级。返回的下标必须覆盖全部候选、互不重复、分数有限，否则按无效响应处理。日志与异常不含响应体、URL、密钥，沿用 `embeddingUnavailable()` 与 `SAFE_ERRORS` 的做法。
4. **重排输入文本** = `BodyChunker.embeddingText(headingPath, content)`，与向量输入相同。评测适配器用同一规则，靠共享夹具保证一致（见「测试」）。
5. **排序与拒答**（`RetrievalServiceImpl`）：
   - 开启时向量查询 `LIMIT candidate-k`；按重排分降序，同分按原向量名次；取前 top-k，`rank` 从 1 重新编号，`citationId` 随之生成。
   - 重排成功且配置了 `min-score`：top1 分 < `min-score` → `NO_MATCH`（`errorCode = NO_MATCH`），此时不再使用 `max-distance`。
   - 重排失败（超时、服务错误、无效响应、协议不支持）→ 用同一批候选的向量顺序取前 top-k，按原有 `max-distance` 规则处理。检索不因重排失败变成 `UNAVAILABLE`。
   - 授权、参数校验、模型绑定、索引范围的顺序不变；未授权时不调用任何模型，包括重排。
   - legacy 范围同样可以重排。
6. **信封增量字段**（同步修订 `contracts.md §2`，`schemaVersion` 仍为 1）：

   ~~~typescript
   interface RetrievalRanking {       // 只在重排开启时出现；任务 10 的混合检索开启时也会出现
     pipeline: "vector";              // 实际召回路，任务 10 增加 "hybrid"
     reranker: "APPLIED" | "FALLBACK" | "OFF";
     candidates: number;              // 参与排序的候选条数
     latencyMs?: number;              // 重排调用耗时（单调时钟）
     topScore?: number;               // reranker = APPLIED 时的 top1 重排分
     reason?: "TIMEOUT" | "PROVIDER_ERROR" | "INVALID_RESPONSE" | "UNSUPPORTED_PROTOCOL";
   }
   // RetrievalEnvelope.ranking?: RetrievalRanking
   // RetrievalHit.rerankScore?: number   只在 reranker = APPLIED 时出现；服务商返回的相关性分，不是概率
   ~~~

   - 关闭重排时信封 JSON 与现在逐字节相同：新字段为 null 时不输出。
   - `distance` 与 `metric = "l2"` 含义不变，仍是该片段的向量距离。
   - 按重排分拒答的 `NO_MATCH` 信封带 `ranking`，hits 仍为空。
   - 新字段不含 URL、密钥或服务地址。核对 `DemoCatalogService` 公开精选带出这些字段是否可以接受，结论写进交付记录。
7. **不改**：运行事件（`RunEventType`、`exobrain_run_event`、前端时间线；重排耗时包含在现有 RETRIEVAL / TOOL_CALL 事件里）、前端、模型目录表结构与管理界面、切块与索引发布。

## 评测协议（预先登记，跑之前不改）

- 语料与题集：`corpus/v1-2026-10-14` + `questions-v1.jsonl`，冻结资产一个字节都不改。
- 向量端点改为 SiliconFlow `BAAI/bge-m3`。在新的隔离评测库里按 [02 交付记录](../deliveries/02.md) §12.1 的产品上传路径重建 body-v1 索引，**同一批候选**出两组结果：
  - `body-v1-sf`：20 条候选按向量距离取前 3，作为新基线；
  - `body-v1-rerank`：同一 20 条候选按重排分取前 3。
- 候选数 20、top-k 3、重排模型固定，不在 dev 或 test 上调。
- 计分：`frozen-v1` 与 `body-window-v2` 两种口径都报（v2 不能单独引用，见 evaluation/README §3.1）；Hit@1、Hit@3、MRR@3，按 dev / test / 全部；逐题变化；重排调用耗时 n / p50 / p95 / max。
- **拒答阈值规则（只用 dev）**：
  - 拒答条件：top1 重排分 < t。
  - a = dev 有答案题（23 题）top1 分的最小值；R = dev 无答案题（7 题）中 top1 分 < a 的那些分数。
  - R 为空：结论是「重排分在 dev 上拒不掉无答案题」，不开拒答。
  - 否则 t* = round((a + max(R)) / 2, 3)。
  - 对照：同一规则用于 L2 距离。拒答条件 top1 距离 > d；a′ = dev 有答案题 top1 距离的最大值；R′ = dev 无答案题中距离 > a′ 的那些；R′ 非空时 d* = round((a′ + min(R′)) / 2, 3)。
- **test 只评一次**：阈值写进冻结的校准记录之后才计算 test，报告 test 无答案拒掉数 / 3、有答案误拒数 / 17，两种分数都报。
- **默认开关决定**（写进 ADR 和交付记录）：
  - 重排排序：`body-v1-rerank` 在 `body-window-v2` 口径下全部 40 道有答案题的 Hit@1 不低于 `body-v1-sf`，且重排调用 p95 ≤ 2000 ms，则生产开启 `rerank.enabled`；否则不开。
  - 拒答：重排分阈值在 test 上误拒 ≤ 1/17 且拒掉 ≥ 2/3，则生产 `min-score = t*`；否则留空，只上线重排排序。
  - 结果不理想也照实交付。样本小（无答案题 dev 7、test 3），数字只说明方向。
- 仓库里的 `application.yaml` 默认值保持关闭；生产取值在发布时配置。

## 测试

单元（`-Punit`）：

- 关闭重排：现有 `RetrievalServiceImplTest`、信封夹具测试不改即通过；输出与 `retrieval-golden/envelopes/*.json` 一致。
- 开启重排：分数降序、同分按向量名次；`rank` 重新编号、`citationId` 连续；配置 `min-score` 时拒答（`NO_MATCH`、hits 为空、带 `ranking`）；未配置时不拒答。
- 降级各一例：超时、HTTP 500、非 JSON、下标缺失 / 重复 / 越界、分数非有限、`protocol = ollama`。断言 status 仍为 OK、顺序等于向量顺序、`ranking.reranker = FALLBACK` 且 `reason` 正确、`max-distance` 仍生效。
- 授权：未授权仍在任何模型调用之前抛访问失败，重排一次都不调用。
- `CitationRegistry` 能解析带 `ranking` / `rerankScore` 的信封并登记本轮命中；旧格式信封照常解析。
- `ModelRuntimeService.rerank` 用实测存下的脱敏响应做夹具；错误信息不含响应体与 URL。
- 共享夹具 `jchatmind/src/test/resources/retrieval-golden/rerank/document-text.json`（headingPath + content → 重排输入文本），Java 测试与 `evaluation/tests` 各读一次同一份文件。

真实 PostgreSQL（`-Ppostgres-it`）：新迁移在全新库和基线库上都能执行、可重复执行；之后 `idx_chunk_bge_m3_embedding` 不存在。

评测离线测试（`pytest evaluation/tests`）：新适配器与校准脚本的已知输入夹具；校准脚本在 dev 模式下读不到 test 题。

## 完成标准

- `scripts/check.ps1 -Unit` 与 `-PostgresIt` 通过，通过数不少于开工时的基线，没有新增跳过；`pytest evaluation/tests` 通过。
- 评测结果、校准记录与 test 报告入库（`evaluation/runs/...`）；根 README「检索评测」节与 `evaluation/README.md` 补新数字，两种口径并列，写明端点变化与样本量。
- `docs/adr/0008-rerank-and-refusal.md`、`contracts.md §2`、`docs/development/deliveries/09.md`、`deliveries/status.md` 新节。
- 发布不在本任务内：生产迁移、配置与镜像由集成负责人按 `deploy/README.md` 与既有流程、在用户授权后执行。
