# ADR 0008：交叉编码器重排与校准拒答

- 状态：**已采纳（上线时开启排序；min-score 留空，见 ADR 0009 与 10.md 第 5 节）**
- 日期：2026-11-30（S2 草稿：2026-11-29）
- 任务：[09 — 重排与校准拒答](../development/tasks/09-rerank-and-refusal.md)
- 代码基点：`fd938c2`，分支 `feat/09-rerank`；实现提交 `944c1a1`
- 接口事实及具体签名、测试计划：[09 交付记录](../development/deliveries/09.md)第 1、2 节；排序与拒答结果见第 4、5 节
- 契约：[检索结果 §2](../development/contracts.md#2-检索结果03-生产02--04--05-消费)

## 背景

[evaluation/README §7.2](../../evaluation/README.md#72-两种口径并列的结果body-window-v22026-11-10) 使用同一批历史结果、同一冻结 50 题（40 有答案、10 无答案）并列报告两种口径：正文索引在 `frozen-v1` 下 Hit@1 / Hit@3 / MRR@3 为 **0.525 / 0.600 / 0.562**，在事后冻结的 `body-window-v2` 下为 **0.875 / 1.000 / 0.933**。两种口径须同时引用；差异来自标题行与正文片段边界，不能拿后者数字单独宣称效果。标题向量两种口径均为 **0.650 / 0.850 / 0.738**。

正文检索排第 1 仍有 5 题欠缺（q006、q013、q016、q023、q032）；无答案题在检索阶段拒答 **0/10**。有答案题 top1 L2 距离 0.596～0.968，无答案题 0.907～1.069，有重叠。此小语料的 Hit@3 已到顶，任务 09 重点是排序与拒答；扩大召回能力留给任务 10 的新冻结语料/题集。

这些历史评测用 `emrank.tech`；新评测必须用 SiliconFlow `BAAI/bge-m3` 在隔离库经产品路径重建索引，不能把不同端点、候选池的数字直接归因于重排。S1 已实测 `POST /v1/rerank`：省略 `top_n` 返回全部 3 个下标；`top_n=1` 仅返回 1 个；结果含 `document:null`、额外 `id/meta`。这支持请求全部候选并在本地验证、排序及截取。

## 决定

### 接入与配置

复用 `ModelCatalogService.embeddingForKnowledgeBase(kbId)` 返回的知识库模型快照的协议、base URL 和加密密钥，由 `ModelRuntimeService` 解密后请求 `{baseUrl}/rerank`。不更换 KB 的 Embedding 模型、绑定或向量空间；重排模型名来自 `app.retrieval.rerank.model`，不使用快照中的 Embedding 模型名。只支持 `protocol=openai`，`ollama` 等不支持时走降级。

嵌套配置：`enabled=false`、`model=BAAI/bge-reranker-v2-m3`、`candidate-k=20`（夹取 3～50）、`min-score=null`、`timeout-ms=3000`。最终 top-k 仍用现有配置（默认 3，范围 1～10）。开启时实际向量 LIMIT 为 `max(candidate-k, top-k)`，候选数配置较小时也不减少最终可返回数量；数据库实际行数不足时只返回现有候选。

生产重排凭据继续来自 KB 绑定模型目录，不从评测环境变量取值。评测脚本只从 `EXOBRAIN_EVAL_RERANK_API_KEY` 读取密钥，使用同一供应商端点和固定模型；任何密钥均不写入产物。

### 检索、校验、排序与降级

保留授权 → 参数校验 → KB 模型绑定 → 活动索引范围 → 查询向量的顺序；未经授权，不调用任何模型或查询。开启时仍调用现有 `searchScoped`，仅把 LIMIT 从 top-k 改为 `max(candidate-k, top-k)`，KB/revision 过滤、L2 表达式与原 SQL 不改；关闭时 LIMIT 及完整旧路径不变。legacy 同样允许重排，位置仍为 null。

全部非空候选按向量原顺序构造 `BodyChunker.embeddingText(headingPath, content)`，请求体只有 `model/query/documents/return_documents=false`，**不传 `top_n`**。响应必须是 JSON 对象，results 数组长度恰为 n，每项下标为整数并恰好覆盖 0～n-1 各一次，分数必须是有限数值；缺失、重复、越界、非数值或非有限任一条发生即整批作废。忽略未知字段，接受 document 为 null。分数允许任何有限原值，不假定其永远位于 0～1。

完整校验成功后按分数降序，同分按原向量名次；截取前 top-k，再生成从 1 开始的 rank 与 citationId。distance 仍取原候选的 L2 值，不重算、不转换。

超时、HTTP 非 2xx、连接失败、协议不支持、非 JSON、缺 results 或整批校验失败，均丢弃整批重排结果，回到**同一批**向量候选的原顺序取前 top-k，不二次查询、不重试、不部分采用。重排失败本身不产生 UNAVAILABLE；向量阶段自身错误仍沿用原 UNAVAILABLE 语义。空候选沿用原 NO_MATCH/NO_INDEXED_CONTENT，重排调用次数为 0。

### 拒答与校准

重排成功：仅在配置 `min-score` 且 top1 原始分 `< min-score` 时返回 NO_MATCH，errorCode=NO_MATCH、hits=[]、保留 ranking。相等不拒答；未配置不按分数拒答；成功路径不再套用 max-distance。重排关闭或降级：维持原有 top1 L2 `> max-distance` 拒答，阈值未配不拒答。

严格沿用任务书预登记规则：dev 有答案 23 题的 top1 重排分最小值为 a，dev 无答案 7 题中 `< a` 的分数组成 R；R 非空才取 `t*=round((a+max(R))/2,3)`，R 空则不开分数拒答。L2 对照用 dev 有答案距离最大值 a′ 与无答案中 `> a′` 的最小距离取中点，保留三位小数。按最终舍入值报告真实 dev 结果，不为改善数字调整规则。

按 G1 第 8 条执行：S4 对全部 50 题每题只查一次，同一批 20 条候选同时生成 `body-v1-sf` 和 `body-v1-rerank`，全部候选存档。基线取原顺序前 3，实验组重排后前 3，两种命中口径都报；报告不列 test 题重排分。排序开关门槛包含 test 中的 17 道有答案题，不能在冻结阈值前后分批查询造成候选不可比。

S5 校准仅使用 dev 题，dev/test 身份从冻结题集取得，不信任结果文件声明；dev校准路径不读取 test 候选。按 `7d6c23e` 任务书预登记规则计算并冻结 t*、d* 后，用 S4 存档的 test 候选离线算一次拒答，禁止再次发起 test 查询。报告无答案拒掉数 /3 与有答案误拒数 /17，两种分数都报，不展示 test 重排分。S3 不实现评测客户端、成对适配器、运行器或校准脚本。

排序的生产开关门槛是全部 40 题的 v2 Hit@1 不低于新同端点基线且重排 p95≤2000 ms。min-score 的门槛为 test 误拒≤1/17、拒掉≥2/3；主负责人在查看 test 结果之前，明确 max-distance 使用相同门槛。未满足就保留相应阈值为空，不根据 test 重新调整阈值。

### S4/S5 结果与上线取值（2026-11-30）

本小节保留09-S5当时的结果与取值决定；其中min-score=0.341的上线决定已由下方「11-30 主负责人修订」撤回。当前取值见[ADR 0009](0009-keyword-and-hybrid-retrieval.md#结论)与[10.md第5节](../development/deliveries/10.md#5-结论与收尾)，尚未发布。

S4 把向量端点从历史 `emrank.tech` 换为 SiliconFlow `https://api.siliconflow.cn/v1`，以 `BAAI/bge-m3` 重建隔离索引。50 题同候选池对比中，40 道有答案题的 `body-window-v2` Hit@1 / Hit@3 / MRR@3 为向量 **0.875 / 1.000 / 0.933333**、重排 **0.900 / 1.000 / 0.950**；`frozen-v1` 分别为 **0.525 / 0.600 / 0.562500**、**0.550 / 0.600 / 0.575**。v2 首正确名次变好3题、变差2题，frozen-v1变好2题、变差1题，两者净改善均为1题。Python客户端重排耗时n=50，p95=575.599 ms，排序两项门槛均满足。此新同端点对比不能与2026-10历史数字直接归因比较。

S5 的 dev 冻结提交为 `c48d362`。主负责人独立复算并确认 **t*=0.341、d*=0.930** 后，只执行一次离线 test，立即以 `2f8e156` 单独提交 [refusal-test.json](../../evaluation/runs/body-v1-rerank/refusal-test.json)。两候选文件、题集与校准记录的哈希及候选池指纹均已验证，无新查询或阈值调整。

| 能力 | 实际证据 | 上线时取值决定 |
| --- | --- | --- |
| 重排排序 | v2 Hit@1 0.900≥0.875；p95 575.599≤2000 ms | `app.retrieval.rerank.enabled=true` |
| 重排分拒答 | dev拒掉6/7、误拒0/23；test拒掉 **2/3**、误拒 **0/17** | 满足门槛，`app.retrieval.rerank.min-score=0.341` |
| 距离拒答 | dev拒掉4/7、误拒0/23；test拒掉 **3/3**、误拒 **2/17** | 误拒超过1/17，不满足门槛，`app.retrieval.max-distance` **留空** |

max-distance 只在重排关闭或 FALLBACK 时生效；生产原值为空，继续留空意味着降级时不增加阈值拒答，沿用现有线上行为（空索引/空候选的原有状态仍保留）。`application.yaml` 不改：enabled=false、min-score和max-distance均为空，以上是上线时外部配置的取值决定，尚未部署或应用生产迁移。

dev 阈值两侧间隔：a−t*=0.230999967、t*−max(R)=0.230425375，各约 **0.23**；d*−a′=0.005089748、min(R′)−d*=0.004325630，分别约 **0.005 / 0.004**。距离阈值在dev的间隔很窄，不能只凭dev零误拒推断可泛化；test误拒2/17因此保留，不修改规则以消除它。

阈值以**题集原文作检索词**校准。生产正常 KnowledgeTool 的 query 来自模型生成，只有模型在检索前失败时，服务端参考回退才使用用户原话；两种query分布与本评测可能不同。即使min-score通过门槛，上线后也应查看NO_MATCH比例、已知有答案问题被拒的情况，并区分模型生成query与原话回退；本步未做这类生产观测。样本小（无答案dev7题、test3题，有答案dev23题、test17题），数字只说明方向，既不是生产拒答保证，也不是概率解释。

### 11-30 主负责人修订

按任务10预登记协议，只将09冻结的t*=0.341应用到v2存档候选，不重新调阈值。主负责人复核：D（混合＋重排）在v2 test有答案题误拒 **7/20**，Wilson 95%区间约 **18%～57%**；dev误拒 **6/30**，test口语改写题 **4/4** 全被误拒。B（只重排）test误拒8/20、dev误拒6/30；两组无答案test均拒掉4/4。以上原始结果、校准记录和阈值都不回写。

v2的13篇语料逐字节复制生产两个公开知识库的原文；生产KnowledgeTool的检索词又多由模型改写，口语题误拒暴露了实际风险，不能只凭09小样本test的0/17误拒继续启用阈值。主负责人因此**推翻09-S5设置min-score=0.341的上线决定，改为留空**；重排排序照常纳入发布。v2无答案题合计只有10道（dev6、test4），不足以另定阈值，本轮没有在v2上校准或选新值。

当前上线取值为rerank.enabled=true、hybrid.enabled=true、rerank.min-score留空、max-distance留空。排序依据及配对计数见ADR0009与10.md第5节；两项enabled是未来发布时的外部配置决定，仓库application.yaml仍默认关闭且两阈值为空。本修订于2026-12-01补录，未执行部署。

### 超时与安全诊断

单次调用预算来自 `timeout-ms`，默认 **3000 ms**，不在调用点写死。使用单调时钟计耗时，扣除构建耗时后，通过响应链的总超时与阻塞等待上限覆盖连接、响应读取和解码；不重试。超时映射 TIMEOUT，非 2xx 和传输故障映射 PROVIDER_ERROR，解码/完整性失败映射 INVALID_RESPONSE，协议不支持映射 UNSUPPORTED_PROTOCOL。runtime 未识别的 RuntimeException 一律转换为无 cause 的 PROVIDER_ERROR；服务层只捕获 RerankException，不吞授权或向量阶段异常。

主负责人复核（由用户转达）：S1 的约 4.5 秒额外开销来自 Windows urllib 系统代理绕过判断中的反向 DNS；直连 3 条约 250 ms、20 条约 5200 token 约 470 ms。本机已配置 NO_PROXY，Java 默认不读该系统代理，生产为 Linux。因此不将 S1 端到端开销用来提高默认超时。以上是主负责人复核数字，并非本会话新增实测或生产 p95。

新重排路径日志只保留失败类别、可选 HTTP 状态码和耗时；异常仅含固定安全文案和以上类型字段，不携带原异常 cause、响应体、URL、问题、候选、密钥或请求头。不直接重用会记录更多 LLM 诊断字段的 SAFE_ERRORS，而是遵循它的安全错误原则另写最小重排诊断。

### 信封及消费者

schemaVersion 仍为 1。仅增可选 `ranking` 和每个 hit 的 `rerankScore`。保留旧 record 构造器和现有工厂；新字段为 null 时省略。仅给 hit 的新增组件加 NON_NULL，不改变旧 source 的 null 输出；固定字段次序，关闭时的紧凑 JSON 与旧基点相同。

G1 将读取与生产校验分开：`RetrievalRanking` canonical 只验证 candidates、latencyMs 非负和 topScore 有限，不限制类别或组合；Hit canonical 只新增可空分数有限校验，Envelope canonical 保留旧约束。生产方仅用 `applied(candidates, latencyMs, topScore)`、`fallback(candidates, latencyMs, reason)`、`off(candidates)` 工厂创建 vector 排名，前两者要求正候选数，fallback 要求 reason。hit 分数和排序阶段的关联由服务保证并测试，不用严格的 Jackson 入口使新版本信封静默丢引用。已验证 `hybrid/OFF/candidates=5` 可用默认 ObjectMapper 往返并登记引用。

OFF 表示本次没有调用重排；任务 09 仅在开关开启但候选为空时出现（candidates=0）。任务 10 起混合检索开启、重排关闭时也可以出现，candidates 是参与排序的候选数。

引用登记继续按新类型反序列化，ranking/score 不改变来源身份、授权或节选；用默认 ObjectMapper 实际验证新旧信封都能登记。账号/游客工具仍返回字符串 JSON，不改工具名、参数和运行事件。

公开精选在现有获准工具调用过滤之后，可以携带本次新增的固定类别与数值字段；它们不含新资源、地址或凭据，rerankScore 是原始相关分，不解释为概率或新增百分比展示。保留现有引用的白名单投影与撤下规则。本任务不顺带重写旧工具历史的公开投影；以新增回归验证这些字段与既有授权规则共存。

### 精确召回前置与回滚

已实现独立迁移 `20261129-09-drop-ivfflat.sql`：仅删除 `idx_chunk_bge_m3_embedding`，可重复执行；不修改基线 SQL、其他索引和数据。防止候选 20 条时规划器改走 probes=1 的近似索引而静默漏召回。数据达几万片段后重新评估 HNSW 和 iterative scan，另起决策。只在本机隔离测试库执行验证，生产尚未应用。

功能回滚将 `app.retrieval.rerank.enabled=false`，恢复旧 LIMIT、阈值路径及旧信封字节形状；保留 min-score 值也不生效。删除 ivfflat 后的执行计划不会因功能开关自动恢复：仍是精确查询，性能需监测。若要回退索引属于独立数据库操作，应另行审批和验证，不能宣称关开关会重建索引。无需回滚表结构、切块、来源字段或索引版本数据。

## 放弃的方案

| 方案 | 不采用的原因 |
| --- | --- |
| 模型目录新增 RERANK 类型与独立凭据管理 | 需修改模型类型/数据库 CHECK、管理界面和选择流程；任务 09、10 不动前端。本期 KB 接入支持同服务商调用，未来需独立供应商再另起任务 |
| 只送向量前 3，或请求 top_n=3 | 前者不能纠正 top-3 外的排序，后者不能验证全部候选分数与下标覆盖；固定召回 20 后本地截取 |
| 响应部分合法即部分采用 | 容易丢失候选或混合不可比排序；整批无效即降级 |
| 直接对 L2 换算概率，或拍定分数阈值 | 距离分布有重叠，原始重排分也不是概率；按预登记 dev 规则校准 |
| 重排失败返回 UNAVAILABLE | 向量检索已经成功，仍有可用候选；按原向量规则返回并明确 FALLBACK |
| 根据 S1 端到端开销提高到 5 秒以上 | 主负责人已定位客户端代理开销，不能用它推断 Java/生产调用需求 |

## 后果与复核

收益是独立开关、有限候选成本、明确降级和来源契约兼容；代价是新增服务商调用、候选文本传输及校准产物管理。供应商不支持 rerank 或超时会使能力持续降级；日志和 ranking 能区分原因，但不能提升为成功重排。

`PostgresBaselineIntegrationTest` 只修改原 ivfflat 断言方法，改名 `baselineSchemaInstallsVectorColumnAndTask09RemovesApproximateIndex()`，安装全新库全部迁移后验证索引不存在，向量列/表/约束断言和项数保持。新增 IT 仅两项：升级迁移只移除目标索引且可重复执行；20 候选查询准确过滤 KB/revision/legacy。全新安装由原基线测试覆盖，不重复加第三项 IT。

S3 按 G1 的精简范围实现测试：生产修改前在 `472ac6b` 独立锁定两个字节测试（478 通过、4 跳过），随后不改该文件；新增单元用例103个，实现后581通过、4跳过（0失败/错误）；PostgreSQL 72通过、0跳过；当时pytest107通过，Python仅提供共享embedding_text与两项夹具检查。S4成对评测已验收，pytest增至156；S5 dev冻结时pytest192通过。本轮只做离线test及文档更新，完整pytest再次192通过、0失败、0跳过，未重跑Java检查。完整命令见09.md第5节，不能把单元结果当效果指标。

当需独立重排服务商、大规模 ANN、超出候选/上下文预算或有新的冻结语料时，重开设计评估。S3/S4和dev阈值已通过主负责人复核，本轮test结果与上线取值文档等待最终审查；生产迁移、外部配置和发布操作仍需按既有授权流程执行。
