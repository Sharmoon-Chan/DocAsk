# ExoBrain 优化任务台账

最新验收回填：2026-11-12，Asia/Shanghai。当前工程MVP的6c及v10已验收，公开项目3篇/40片段＋学习10篇/100题/110片段；单元473=469通过+4既有跳过，PG70为r6且r7相关类等价。新9次独立8通过/1问题、8次来源与HTTP14通过，B14超时参考噪声保留。10精选/19引用、旧v7及候选清理、最终13原文/身份与只读边界、6项桌面UI均完成；午夜日期与额外个人运行单列，见[修复记录](20261111-source-answer-fixes.md)。单路向量检索尚未补BM25混检/重排/校准阈值，旧数据不回写。

由主 Agent 维护。子 Agent 交付先进入“待审查”，主 Agent 核对 diff、接口与真实测试证据后才标记“验收通过”。

## 0. 工作环境与起点

| 项目 | 实际值 |
| --- | --- |
| 仓库工作目录 | `D:\Code\Java\JChatMind`（共享目录模式，仅主 Agent 执行 Git 暂存/提交/推送） |
| 分支 | `main`，起始提交 `68f71d3`（文档基线 `212a17c` 之上两笔文档提交） |
| 远程映射 | `exobrain` → `https://github.com/2458438169/ExoBrain.git`（推送目标）；`origin` → 上游 `youngyangyang04/JChatMind`（不推送） |
| 起始未提交修改 | 仅未跟踪目录 `.claude/`、`.idea/`（非本任务产物，保持不提交） |
| JDK | `D:\Soft\Java\jdk-21`（Java 21，PATH 上默认 Java 8 需先覆盖 `JAVA_HOME`） |
| 前端 | Node `v24.18.0`、npm `11.16.0`；`ui/node_modules` 已安装 |
| 评测 Python | `D:\Soft\Python\Anaconda5.3.0\python.exe`（Python 3.7.0，pytest 3.8.0，requests 可用；2026-10-18 离线用例 74 passed） |
| 真实 PostgreSQL | Docker 容器 `exobrain-dev-pg`（`pgvector/pgvector:pg17`，`127.0.0.1:15432`，用户/库 `exobrain`） |
| 真实 Embedding 服务 | `https://emrank.tech/v1/embeddings`，模型 `BAAI/bge-m3`，实际返回 1024 维（探测提交见下） |
| 生产部署 | 本机无可达的线上环境与凭据；生产发布状态按本台账末尾“发布状态”一节据实说明 |

坐标探测记录（主 Agent，2026-10-16）：

- `GET https://emrank.tech/v1/models` → HTTP 200，`BAAI/bge-m3` 在模型目录内；仓库内 `application-dev.yaml` 的 `cloudflare/bge-m3` 已失效（HTTP 404）。
- `POST https://emrank.tech/v1/embeddings`，`model=BAAI/bge-m3` → HTTP 200，`dims=1024`。

## 1. 任务台账

状态取值：待开始 / 执行中 / 待审查 / 返工 / 验收通过 / 受阻。

| 编号 | 负责人 | 工作目录 | 起始提交 | 依赖 | 允许修改文件 | 状态 | 交付提交 | 证据位置 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 01 Markdown 并发隔离 | 子 Agent A1（中断后主 Agent 核验收尾） | 共享目录 | `68f71d3` | 无 | `MarkdownParserServiceImpl.java`、新增解析器测试、`deliveries/01.md` | **验收通过** | `0aa79ed` | `docs/development/deliveries/01.md`（49 测试通过、4 个 Windows 符号链接跳过） |
| 02 检索评测基线 | 子 Agent A2 → 子 Agent A2b（上游中断后重派） | 共享目录 | `68f71d3` | 无（候选对比依赖 03） | `evaluation/**`、`deliveries/02.md` | **验收通过**（基线 + 2026-10-18 补做 body-v1 同条件对比） | `a8fed26`；对比见本批提交 | `evaluation/runs/legacy-title-v1/summary.json`（真实基线 Hit@3 0.850 / Recall@3 0.812 / MRR@3 0.738；`validate.py` 退出 0；pytest 74 passed）；`evaluation/runs/body-v1/`（真实候选 Hit@3 0.600，`comparison.md`、`chunks.csv`、`index-snapshot.json`、`boundary-diagnostic.json`） |
| 03 正文索引与结构化检索 | 子 Agent B1 + 主 Agent 审查 | 共享目录 | `0aa79ed` | 01（已合入）；与 02 共用语料 | `retrieval/**`、`DocumentFacadeServiceImpl`、chunk 实体/mapper、`RagService*`、`KnowledgeTools`、`DemoKnowledgeTool`、`20261017-03-body-index.sql`、`docs/adr/0003-*.md`、`deliveries/03.md` | **验收通过** | `6aac8cd` | `deliveries/03.md`；默认 profile 230/0/0/4、`-Ppostgres-it` 19/19（主 Agent 复跑） |
| 04 可核验引用 | 子 Agent B1（中断后主 Agent 收尾） | 共享目录 | `ecdb738` | 03 协议；前端按契约开发 | `citation/**`、`JChatMind.java`、`DirectAnswerTool`、`ChatMessageDTO`、`DemoCatalogService`、`AgentChatHistory.tsx`、`DocumentPreviewDrawer.tsx`、`ui/src/types`、`ui/src/api`、`docs/adr/0004-*.md`、`deliveries/04.md` | **验收通过**（2026-10-18 补做真实浏览器交互验收：引用按行定位、执行时间线、SSE 断线刷新通过；390px 发现布局缺陷，见 `deliveries/browser-acceptance.md`） | 见下一提交 | `deliveries/04.md`（230 单测 + 19 集成 + lint + 两套构建）；`deliveries/browser-acceptance.md` |
| 05 执行追踪 | 子 Agent C1 | 共享目录 | `a6921dc` | 04（已合入） | `execution/**`、run/event mapper/DTO/service、`20261017-05-runs.sql`、`docs/adr/0005-*.md`、`deliveries/05.md` | **验收通过** | `39108e4` | `deliveries/05.md`；单元 265（当时）、集成 38/38、端到端含 `runId` 与事件 |
| 06 持久化文档导入 | 子 Agent C2 | 共享目录 | `a6921dc` | 03（已合入） | `ingestion/**`、`DocumentFacadeServiceImpl`、`20261017-06-ingestion.sql`、导入状态 UI、`deliveries/06.md` | **验收通过** | `09814f3` | `deliveries/06.md`；单元 265、集成 38/38（含 14 项故障注入）、端到端上传返回 jobId 后 `SUCCEEDED` |
| 07 持久化对话任务 | 子 Agent（上游配额耗尽中断）→ 主 Agent 收尾 | 共享目录 | `39108e4` | 05（已合入）；参考 06 | `runs/**`、`20261017-07-durable-runs.sql`、提交/入队路径、`CreateChatMessageRequest/Response`、`DemoChatService`/`DemoController`、`docs/adr/0007-*.md`、`deliveries/07.md` | **验收通过**：单元 269、集成 51/51（含 13 项队列故障/重启场景）、端到端 40/40 + 19/19；2026-10-18 补做**双实例 + 并发 HTTP + 真实 kill 演练**（同会话并发 200/409、幂等重放同 `runId`、崩溃后 `INTERRUPTED` 不重放；默认租约下 3/3 冒烟通过） | `1f4d776c` 之后本批提交 | `docs/development/deliveries/07.md`、`deliveries/durable-runs-drill.md` |
| 08 CI、工程文档与集成 | 子 Agent A3（中断）→ 子 Agent A3b | 共享目录 | `68f71d3` | 基础部分独立；验收随批 | `.github/**`、`pom.xml`、`scripts/**`、`README.md`、`docs/architecture.md`、`docs/adr/**`、`docs/provenance.md`、`deliveries/08.md` | **验收通过**（文档中的“待实现”标注在 03 合入后由主 Agent 修正） | `ecdb738` | `deliveries/08.md`；`-Punit` 165 / `-Ppostgres-it` 6（隔离副本），复跑后 230 / 19 |

共享文件所有权（本轮实际约定）：

- `jchatmind/pom.xml`、`ui/package.json`、锁文件：仅 08 修改，其他任务通过主 Agent 申请小补丁。
- 根 `README.md`、`deploy/README.md`、`deploy/nginx.conf`：08 起草，主 Agent 最终定稿。
- `docs/development/deliveries/status.md`：仅主 Agent 维护。
- `MarkdownParserService*`：01 → 03 串行接续。
- `DocumentFacadeServiceImpl`、chunk 实体/mapper：03 → 06 串行接续。
- `JChatMind.java`、消息 metadata：04 → 05 → 07 串行接续。
- 新增数据库迁移：按任务编号各自负责，执行顺序由主 Agent 在 08 文档中固化。

## 2. 波次与调度记录

| 波次 | 分派 | 实际并发 | 备注 |
| --- | --- | --- | --- |
| A | 01、02、08 基础并行；主 Agent 核实基线、准备真实 PostgreSQL 与 Embedding 坐标 | 子 Agent 3 + 主 Agent | 共享目录，文件所有权已在上表固定 |
| B | 03 正文索引（依赖已合入的 01）、08 剩余部分（CI + 工程文档）；02 收尾（数据集/测试/真实基线） | 子 Agent 3 + 主 Agent | 2026-10-17 18:20 前后分派 |
| C | 04 可核验引用（消费 03 的契约） | 子 Agent + 主 Agent | 03 冻结协议后分派；04 会话中断后由主 Agent 补齐 ADR、交付记录与实测 |
| D | 05 执行追踪 + 06 持久化导入并行；第一阶段端到端验收（独立构建） | 子 Agent 2 + 主 Agent | 第一阶段是检查点：03/04 合入并提交后用 `git archive` 独立构建跑真实验收 |
| E | 07 持久化对话任务（依赖 05，参考 06 的租约模式） | 子 Agent + 主 Agent | 07 子 Agent 因上游配额耗尽中断，主 Agent 接手核验正常路径、补 ADR/交付记录 |
| F | 统一回归（单元/集成/前端/端到端）、README 与部署文档校正、推送 `exobrain` | 主 Agent | 见第 3、4 节；生产部署未执行 |

> 说明：波次 A 的三个子 Agent 均被上游模型服务中断（403），其中 02 由新会话接手收尾；01 与 08 的已完成代码由主 Agent 亲自复核（`.\mvnw.cmd -o test "-Dtest=MarkdownParser*Test,Document*Test,RagServiceImplTest"` → 49 通过 / 4 跳过；`.\mvnw.cmd -o test -Ppostgres-it` 对真实 PostgreSQL 17.11 → 6 通过 / 0 跳过），01 已提交为 `0aa79ed`。

## 3. 发布状态

- 代码推送：**已完成**。`exobrain`（https://github.com/2458438169/ExoBrain.git）的 `main` 从 `68f71d3` 快进到 `85e68b1`（第一批 16 个提交：01–07、08、验收材料与 07 的队列测试）；随后补做 02 候选对比、浏览器验收、07 多实例/并发/真实 kill 演练，再追加 `a6bc0ae`、`34a5d28`、`c06ecfe` 与本行所在提交。未推送上游 `origin`，未强推，未覆盖他人提交；推送需经本机系统代理（`127.0.0.1:7897`）访问 github.com。按用户选择，本轮推送**接受触发一次 GitHub Actions CI**。
- 生产部署：**已执行（2026-10-18，Asia/Shanghai）**。
  - 镜像 `exobrain:20261018-durable-runs`（JAR 62,928,190 字节，`FROM exobrain:20261014` + 覆盖 app.jar），容器 healthy。
  - 迁移按 03 → 05 → 06 → 07 顺序应用并补齐应用角色 GRANT（新增 6 张表：`exobrain_index_revision`、`exobrain_kb_index_state`、`exobrain_run`、`exobrain_run_event`、`exobrain_ingestion_job`、`exobrain_chat_run_job`）。
  - 前端切换到 `releases/20261018-durable-runs`（`ui/` 游客版 + `admin/` 账号版），`current` 符号链接已切换。
  - 网关：生产 `nginx.conf` 的 demo 白名单加入 `chat-sessions/<uuid>/runs`、`runs/<uuid>`、`documents/<uuid>/ingestion`，`nginx -t` 通过后 `systemctl reload nginx`。
  - 备份：`backups/pre-durable-runs-20261018-134926/`（db.sql.gz、documents.tar.gz、secrets、旧 release、nginx.conf、compose.yaml）。
  - 验证：应用与数据库 healthy、启动后无 ERROR 日志；首页 200、`/admin/` 200、游客 agents/knowledge-bases 200、公开文档预览 200（`03_java_backend_faq.md`，2615 字符）、未知 demo 路径 404（fail-closed 仍在）、`/api/runs/*` 与 `/api/chat-sessions/*/runs` 无会话 401；数据行数保持 2 KB / 3 文档 / 18 chunk / 10 会话 / 62 消息 / 2 账号不变。
  - 回滚：`ln -sfn releases/20261016-kb-privacy current` 并把 compose 的 image 改回 `exobrain:20261016-kb-privacy` 后 `docker compose up -d app`；迁移为增量、旧代码可读旧列，不要回删表。<br>说明：本次发布在 07 的队列测试补齐之后执行；`docs/adr/0007` 与 `deliveries/07.md` 记录的未验证项（多实例、真实 JVM 重启演练、浏览器交互）仍然有效。

## 4. 第一阶段验收（已完成）

- 记录：`docs/development/deliveries/acceptance-phase1.md`（含阶段一与 05/06/07 之后的两次真实复跑）
- 被测提交：第一阶段 `a6921dc`（38/38 + 18/18）；加入 05/06 后 `dd19818`（40/40 + 19/19）；加入 07 后同一脚本再次复跑（40/40 + 19/19，队列与运行记录均为 `SUCCEEDED`）。每次都用 `git archive` 导出后独立构建的 jar 运行，不是共享工作目录里的进行中改动。
- 真实环境：PostgreSQL 17.11 + pgvector 0.8.7、真实 Embedding `BAAI/bge-m3`（1024 维）、真实对话模型（DeepSeek-V4-Flash-0731）。
- 结果：账号/管理员矩阵 40/40、游客路径 19/19，应用日志 0 条 ERROR；正文事实命中并给出可复核的行号引用（48-73 / 43-64，`indexVersion = body-v1`）；上传返回 jobId 后任务 `SUCCEEDED`（6/6 chunks）；`exobrain_chat_run_job` 与 `exobrain_run` 均有 `SUCCEEDED` 记录。
- 同一提交的自动化检查：后端默认 profile 269 通过 / 4 跳过、真实 PostgreSQL 集成 51/51（含 07 的 13 项队列场景）、评测 `validate.py` 退出 0 与 `pytest 74 passed`、前端 lint 与两套构建通过。
- 2026-10-18 补做（三项原「未执行」）：
  - 02 的 body-v1 同条件对比（隔离库 `exobrain_eval02`，产品切块 + 真实 Embedding；见 `deliveries/02.md` 第 12 节）。冻结判据下 Hit@3 0.600 < 基线 0.850，但 17/44 个证据单元只差「标题行」边界（诊断口径 43/44 单元、40/40 题），判据与题集均未修改。
  - 真实浏览器交互验收（引用按行定位 7–9 行、执行时间线 9 事件、SSE 断线刷新后只有一条回答；390px 发现引用卡片无宽度约束导致横向滚动的缺陷，未改代码）。见 `deliveries/browser-acceptance.md`。
  - 07 的双实例 + 并发 HTTP + 真实 kill 演练（同会话并发 200/409 且只 1 个运行、幂等键三次同 `runId`、`kill -9` 后 22.1 s 标记 `INTERRUPTED` 且不重放、默认租约下 3/3 冒烟通过；另记录 20 s 租约低于模型时延的自我中断限制）。见 `deliveries/durable-runs-drill.md`。
- 仍未执行：多主机部署、网络分区/时钟漂移、CI 在 GitHub 上的实际执行。

## 5. 独立验收（2026-10-19，提交 `65b1237`）与整改

外部独立验收判定**暂不通过**，列出 6 项；本轮已全部改动源码（**未提交**，除 `.gitattributes` 已入暂存区）：

| 编号 | 级别 | 处理 | 验证 |
| --- | --- | --- | --- |
| F01 迟到答案 | P1 | 新增 `RunResultWriter`（锁任务行 + fencing + RUNNING 校验，消息与 `answer_message_id` 同事务）+ 租约独立心跳 | 新增 `RunResultGuardIntegrationTest` 5 项全过 |
| F02 前端未传幂等键 | P1 | `AgentChatView` 每个发送意图一个稳定键，重试/重连复用 | 真实 Chromium 丢弃响应后重试：2 次提交 / 1 个运行 / 1 条用户消息 / `attempts=1` |
| F03 同键并发 409 | P2 | `replayAfterConflict` 参数顺序改为 `(scope, session, key)` | 集成测试断言同键取回原 `runId`、异内容仍冲突 |
| F04 无答复运行不可见 | P2 | 按 `triggeringMessageId` 展示终态/错误码/耗时；活动运行 5 s 轮询 | 真实取消与真实中断会话均可见 |
| F05 冻结资产哈希漂移 | P2 | `.gitattributes` 对 corpus/datasets/public-demo 固定 `eol=lf` | `core.autocrlf=true` 检出后 `validate.py` 退出 0、`pytest 74 passed` |
| F06 390px 引用溢出 | P2 | 引用卡片 `min-w-0 max-w-full overflow-hidden`、文件名 `break-all`、标题 `break-words`、正文 `break-words [&_a]:break-all` | 390px 与 320px：消息列 `scrollWidth == clientWidth`，无元素超宽 |

复跑结果：单元 269（265 通过 / 4 跳过 / 0 失败）；真实 PostgreSQL 56（**55 通过 / 0 失败 / 1 错误**，错误项为
`RetrievalIndexIntegrationTest.realEmbeddingAnswersBodyOnlyFacts`，外部 Embedding 端点返回 `HTTP 503
completion_backlog`，`curl` 可直接复现，非代码缺陷）；前端 lint 与构建通过。

- 仍未完成：F01 的真实 HTTP 注入延迟复现脚本、真实付费模型对比、GitHub Actions 远端执行。
- 工作区另有未提交的界面主题改动（15 个文件）和 `ui/preview.html`（他人未跟踪文件），本轮未改其内容。

## 6. 第二轮独立验收（2026-10-19，R2）与修复

第二轮验收结论：**F03–F06 通过、F01 迟到写入已挡住**，新增 1 个 P1 + 3 个 P2。本轮全部处理完毕（仍未提交）：

| 编号 | 级别 | 问题 | 修复 |
| --- | --- | --- | --- |
| R2-01 | P1 | 首条消息手动重试后，SSE 重连换新键重发 | 任何一次确认受理都清空 `initialMessage`、置 `initialSent=true`；失败只回退标记 |
| R2-02 | P2 | 终态重放后界面停在“生成中”、输入禁用 | 新增 `settleSubmission`：消费 `runStatus`/`idempotentReplay`，终态恢复输入 |
| R2-03 | P2 | 取消跨心跳周期被误记为重启中断 | 心跳/检查点区分取消 / 被锁挡住 / 真丢失；过期扫描对 `cancel_requested` 写 `CANCELLED` |
| R2-04 | P2 | 一个任务的行锁堵死唯一心跳线程 | 每租约独立单线程调度器 + 独立连接 + `SET LOCAL lock_timeout` |

验证：单元 269（265 通过 / 4 跳过 / 0 失败）；真实 PostgreSQL **58（57 通过 / 0 失败 / 1 错误**，仍是外部
Embedding 端点 503，非代码问题）；`RunResultGuardIntegrationTest` 现 **7 项全过**（新增取消跨心跳周期、
行锁隔离两项）；前端 lint 与构建通过；真实浏览器复现「丢响应 → 手动重试同键 → 杀后端触发 SSE 重连」后
提交仍只有 2 次、1 个键，DB 1 运行 / 1 用户消息，输入框恢复可用。
- 仍未完成：真实付费模型对比（Embedding 端点 503）、GitHub Actions 远端执行。

## 7. 生产热修（2026-10-19，模型改名 + 知识库换绑）

中转站把 `cloudflare/bge-m3` 改名为 `BAAI/bge-m3`。旧模型被 2 个知识库绑着，按设计不允许原地改模型名
（会静默改变向量空间），而当时没有「把知识库换到新模型」的手段，所以换不上。

- 代码：`de6638a` 新增 `GET /api/admin/model-bindings` 与 `POST /api/admin/models/{id}/knowledge-bases`
  （必须显式 `vectorSpaceUnchanged=true`；LLM 目标、停用模型、未确认一律拒绝）。同一批还带上了
  `43a5204`（运行结果 fencing + 心跳隔离）与 `999a133`（冻结资产固定 LF）。
- 镜像：`exobrain:20261019-model-rebind`（JAR 62,942,144 字节，sha256 `764cfeea…`，`FROM exobrain:20261014` 覆盖 app.jar）。
  `compose.yaml` 的 `app.image` 已改到该镜像，容器 healthy，启动后 0 条 ERROR。
- 备份：`backups/pre-model-rebind-20261019-134814/`（旧 `compose.yaml`、`exobrain_model.csv`、`exobrain_kb_embedding.csv`）。
- 数据变更（经新增接口执行，非手写 SQL）：
  - `bge-m3` 的 `provider_model`：`BAAI/bge-m31`（录入时多了一个 `1`）→ `BAAI/bge-m3`。
  - 两个知识库（`ExoBrain 公开演示知识库`、`test`）从 `legacy-embedding` 换绑到 `bge-m3`，`rebound=2`。
  - `legacy-embedding` 保留未删（已无绑定，可随时删除）。
- 只上了后端：前端仍为 `releases/20261018-durable-runs`；工作区里的界面改动（主题、390px 修复、知识库列表排版、
  迁移按钮）**未提交、未发布**。
- **未能验证**：模型连通性测试连续 5 次失败，原因是中转站 `/v1/embeddings` 返回 `503 completion_backlog`
  （服务端 `curl` 用同一 Key 复现，**新旧两个模型名都 503**），不是配置或命名问题。同一原因导致用户在 13:19
  上传的 `TEST.MD` 导入 3/3 失败（`EMBEDDING_UNAVAILABLE`），需在中转站恢复后重试导入。
- 回滚：`sed -i 's#exobrain:20261019-model-rebind#exobrain:20261018-durable-runs#' compose.yaml && docker compose up -d app`；
  数据回滚用备份里的两个 CSV（换绑前的绑定关系）。

## 8. 第三轮独立验收（2026-10-19，R3）与修复

第三轮验收结论：**R2-01～R2-04 四项均通过**，新增 1 个 P2。本轮已修复（源码在工作区，待提交）：

| 编号 | 级别 | 问题 | 修复 |
| --- | --- | --- | --- |
| R3-01 | P2 | `checkpoint()` 遇 `BLOCKED` 直接放行；行锁等待跨过租约期限后，模型重试继续发请求（两次复现超出期限 2.608711 s / 2.606319 s，无迟到答案落库） | `checkpoint()` 在 `BLOCKED` 后按预算（租约 1/3，≤5 s）重试续租；预算耗尽改用不加锁 `findById` 确认：非 `RUNNING` / fencing 前进 / 租约过期 / 读不到 → `RunLeaseLostException`，`cancel_requested` → `RunCancelledException`，仅确认有效才放行 |

验证：`RunResultGuardIntegrationTest` **7 → 10 项全过**（新增“锁等待中租约到期即停止”“无法确认即停止且不续租”
“确认仍有效才放行”三条，均为真实 PostgreSQL）；单元 `-Punit` **271（267 通过 / 4 跳过 / 0 失败）**；
真实 PostgreSQL `-Ppostgres-it` **61 项，60 通过 / 0 失败 / 1 环境性错误**（仍是外部 Embedding 端点
`503 completion_backlog`，本轮该用例实际执行而非跳过）。

- 仍未完成：真实付费模型 / Embedding 对比（端点 503）、GitHub Actions 远端执行、验收方 R3 的 HTTP 故障注入脚本重跑。
- 前端 20 个文件（含主题与他人改动）仍未提交，按用户要求先不提交。

## 9. 生产：接入 SiliconFlow 向量模型（2026-10-19）

中转站 `emrank.tech` 的 `/v1/embeddings` 持续 `503 completion_backlog`（本轮再探仍是 503），用户新增了
SiliconFlow 的 `BAAI/bge-m3`。新条目当时是**按语言模型（LLM）登记的**，并且被设成了默认语言模型：
`kind=LLM`、`dimensions=NULL`，`default_model=true`。这有两个后果：向量入口根本不走它（`embed()` 只接受
`EMBEDDING`），同时默认语言模型指向了一个向量模型。两步修正：

- **类型不能改**：`ModelCatalogService.update` 明确拒绝修改已有模型的 `kind`；API Key 的 AES-GCM AAD 就是
  model id，所以按**同一 id** 删除 + 重建（沿用密文，无需明文）：`EMBEDDING` / `openai` /
  `https://api.siliconflow.cn/v1` / `BAAI/bge-m3` / `dimensions=1024` / 启用 / 非默认。同一事务里把默认
  语言模型还给 `deepseek-chat`。
- **设为默认向量模型**（`PATCH /api/admin/models/siliconflow-bge-m3 {"defaultModel":true}`）：新建知识库
  将绑定它。`ExoBrain 公开演示知识库` 仍绑 `bge-m3`（18 个既有向量来自中转站，不动）。
- **`test` 知识库换绑**（`POST /api/admin/models/siliconflow-bge-m3/knowledge-bases`，
  `vectorSpaceUnchanged=true`，`rebound=1`）：该库 0 chunk，不存在向量漂移。

验证（全部为生产真实调用）：

| 检查 | 结果 |
| --- | --- |
| `POST /api/admin/models/siliconflow-bge-m3/test`（管理员会话 + CSRF） | 200，`向量模型连接正常`，273 ms，`dimensions=1024` |
| 同一接口测 `bge-m3`（对照，中转站） | 200 但 `success=false`，`向量服务暂不可用`（914 ms） |
| `POST /api/documents/{id}/ingestion/retry`（document owner = demo，管理员身份 404 说明归属校验生效） | 2026-10-19 06:24:18Z 排队 → 06:24:20Z `SUCCEEDED`，attempts=1，`TEST.MD` 落 1 chunk / 1024 维，`index_version=body-v1`，活动 revision `cb5e9496-…` |
| 真实运行（新建一次性助手只挂 `test`，提问后跟踪 `exobrain_run`） | `SUCCEEDED`，8.66 s/2404 tokens；事件 `MODEL_CALL → TOOL_CALL(KnowledgeTool) → RETRIEVAL(OK) → MODEL_CALL → PERSIST_MESSAGE`；答复引用 `TEST.MD` 第 1 行、`excerpt="111"`、`indexRevision=cb5e9496-…` |

- 备份：`backups/pre-siliconflow-20261019-142138/`（`exobrain_model.csv`、`exobrain_kb_embedding.csv`、`agent.csv`）。
- 回滚：把三张 CSV 的对应行写回（`siliconflow-bge-m3` 恢复为 LLM 行 / `bge-m3` 恢复默认 /
  `test` 换回 `bge-m3`），`TEST.MD` 的 1 个 chunk 可删或重新导入。
- 验证用的临时助手与会话已删除（3 个助手、2 个会话），生产仍是 2 个助手、2 个知识库。
- **顺带发现（未改代码）**：`POST /api/agents` 缺 `chatOptions` 返回 500（`IllegalArgumentException:
  Chat options cannot be null`），`POST /api/chat-messages` 传 `role: "USER"` 这类大小写错误也返回 500
  （`HttpMessageNotReadableException` 无人处理）。两处都应该是 400。

## 10. 第四轮独立验收（2026-10-19，R4）与修复

第四轮验收结论：**R3-01 原始复现已通过**（两次复跑都只有 1 次模型请求、过期后 0 次），新增 1 个 P2。本轮已修复：

| 编号 | 级别 | 问题 | 修复 |
| --- | --- | --- | --- |
| R4-01 | P2 | 无锁确认通过后仍调用同步 `touch()`（摘要心跳 UPDATE 无 `lock_timeout`），行锁一挡就跨过租约期限，返回后不复查直接放行（两次实测超出 9.114683 s / 9.088870 s，无迟到答案落库） | 新增 `RunRepository.touchWithin`（独立连接 + `SET LOCAL lock_timeout`，被挡返回 0）；检查点改为“无锁确认 → 有界摘要写 → 再确认 → 放行”，最终确认后不再有任何阻塞写；心跳线程的摘要刷新也改为有界 |

验证：`RunResultGuardIntegrationTest` **10 → 12 项全过**（新增“摘要心跳被行锁挡住时按预算放弃”“摘要心跳把租约拖过期后检查点必须停止”两条，均为真实 PostgreSQL）；
单元 `-Punit` **271（267 通过 / 4 跳过 / 0 失败）**；真实 PostgreSQL `-Ppostgres-it` **63 项，62 通过 / 0 失败 / 1 环境性错误**
（仍是 `RetrievalIndexIntegrationTest.realEmbeddingAnswersBodyOnlyFacts` 撞中转站 503；生产已切 SiliconFlow，测试配置项未改）。

- 仍未完成：验收方 R4 的 HTTP 故障注入脚本重跑、真实付费模型效果对比、GitHub Actions 远端执行。
- 前端 20 个文件仍未提交，按用户要求先不提交。

## 11. 生产发布（2026-11-03，提交 `6b04814`）

**为什么发**：游客反馈「你是谁」返回 `INVALID_ANSWER_FORMAT`。定位为线上镜像
`exobrain:20261020-ux-6774aee` 仍用旧协议与旧提示词，模型在正文里写了超出自己
`citationIds` 列表的编号，服务端按设计拒绝整轮（`AnswerCitationFormatter.relabel`：
`Model answer references a source that could not be verified`）。

**发布内容**：

| 项 | 值 |
| --- | --- |
| 代码 | `6b04814`（含 10-28 起的编号契约统一、输入投影修复、grounded-v1、429 诊断、可取消的节流等待） |
| 后端镜像 | `exobrain:20261103-6b04814`（`FROM exobrain:20261020-ux-6774aee` + 覆盖 app.jar，JAR 62,984,060 字节） |
| 前端 | 同日从同一提交重建 `dist-public` + `dist-admin`，发布为 `releases/20261103-6b04814b`（`current` 已切到它）；`nginx -t` + reload 通过，静态资源 200 |
| 数据库 | 无 schema 迁移 |
| 助手提示词 | 换成统一编号契约版本（`[n]` = `citationIds` 第 n 项），语料日期按线上 10-19 版；写入前后 md5 校验一致 |
| compose | `image` 指向新镜像；新增 `extra_hosts: happycoding.xyz:163.181.78.207`（该中转域名 8 个 IP 中 2 个从本机不可达，Java 客户端不换 IP 重试，会卡满 10 s 连接超时） |

**验证（发布后，游客会话真实请求）**：

| 问题 | 结果 |
| --- | --- |
| 你是谁 | SUCCEEDED 6123 ms，552 字，3 条引用（01 L9-15 / L19-23 / L33-36） |
| 这个项目能做什么？ | SUCCEEDED 12188 ms，640 字，3 条引用（01 L3-5、03 L3-5、03 L22-31） |
| 网络慢时重复点击发送会怎么样？ | SUCCEEDED 7253 ms，747 字，2 条引用（02 L8-22、03 L44-48） |
| 引用里的编号怎么对应来源？ | SUCCEEDED 7669 ms，529 字，3 条引用（03 L22-31、01 L27-29、01 L9-15） |

入口 `/`、`/admin/`、`/health` 均 200；发布后 12 次运行全部 `SUCCEEDED`，应用日志 0 条新增
ERROR，无守卫拒绝、无模型 HTTP 失败；新代码的 `model input projection` 行已出现在日志中。

**回滚**：`/root/backups/exobrain-20261103-155404/`（compose、密钥配置、nginx 全量 dump、
`current` 指向、容器旧镜像 id、`pg_dump` 全库）。步骤：把 `compose.yaml` 的 `image` 改回
`exobrain:20261020-ux-6774aee` 并去掉 `extra_hosts`，`docker compose up -d app`；
提示词从备份恢复后再 `update agent set system_prompt = …`。

**仍未做**：默认消息窗口仍为 16；管理端登录未验证（`bootstrap-admin-password` 与实际口令可能已不一致）；
精选对话更新未做。

**更正**：本节初稿写的「前端未重建」是错的。10-28 之后 `ui/src` 有 UX-03/04/07/08 的界面改动与
引用卡片改版，发布当天已从 `6b04814` 重建并上线（`releases/20261103-6b04814b`），并用内置浏览器
实测端到端：推荐问题 → 带 3 条引用的回答 → 执行过程 已完成 13.9 s。

## 12. 失败提示改造（2026-11-03，提交 `ef7e531`，release `20261103-ef7e531`）

**为什么改**：运行失败时界面只给出一个红色「失败」和英文错误原文（如 `Failed to fetch`）。
访客（包括 HR）看到的是「系统报错了」，而不是「这次没成，你可以这样办」。

**改法**：

| 位置 | 改动 |
| --- | --- |
| `AgentChatHistory.failureText` | 按错误分类给「发生了什么 + 下一步」：内容核对未通过、模型无返回、检索不可用、登录失效、落库失败、未产出答复、已取消、已中断、兜底超时；未知分类只描述现象不猜原因 |
| 状态措辞 | `RUN_STATUS_LABELS.FAILED` 由「失败」改「未完成」，配色由红改琥珀 |
| 卡片 | 标题「这次没有拿到回答」，正文是下一步建议；可重试的场景给「重新提问」按钮，直接重发同一问题 |
| 错误码 | 只在展开「执行过程」后显示「错误分类 CODE · 中文」，正文不出现英文枚举 |
| `http.ts` `humanizeError` | 网络与 HTTP 失败翻成中文建议（`Failed to fetch` → 网络连接不稳定、请重试；5xx → 服务临时出错）；判断不出可读信息时用调用方的兜底文案，不原样抛出 |
| `AgentChatView` | 终态提示不再与卡片重复同一句话 |

**验证**：

- `npx tsc --noEmit`、`npm run lint`、`dist-public` / `dist-admin` 两套构建通过；产物中确认含新文案。
- 生产实测（内置浏览器，`releases/20261103-ef7e531`）：提问后点「停止」→ 卡片显示
  「这次没有拿到回答 / 已取消 / 耗时 5.1 s / 需要的话点下面的按钮重新提问。」+「重新提问」按钮，
  底部提示只有一句「本次已取消。」不再重复；无「失败」字样、无英文错误码。
- 点「重新提问」重发同一问题 → `SUCCEEDED` 11.0 s，「已完成」+ 2 条引用，来源卡片与执行过程未回归，
  控制台 0 条报错。
- `/`、`/admin/`、新老静态资源均 200；`nginx -t` 通过后 reload。

**回滚**：`ln -sfn releases/20261103-6b04814b current`（后端镜像与数据库本次未变）。

## 13. 产品改名（2026-11-09，提交 `aff1e0d`，release `20261109-docask-aff1e0d`）

**改什么**：产品对外名称改为 **问档 DocAsk**，入口域名改为 `https://docask.sharmoon.cc.cd`。
按约定只改对外可见的部分，内部标识（数据库、`exobrain_*` 表前缀、`EXOBRAIN_IT_*`、Cookie、
`/opt/exobrain`、镜像标签）保持不变——改这些要写数据迁移并停机。

| 层 | 改动 |
| --- | --- |
| 前端 | `index.html` 标题与描述；侧边栏、移动端顶栏、登录页、启动页、空会话问候、会话兜底标题、推荐问题与知识库建议提问、Logo 的 alt 文案 |
| 入口 | `deploy/nginx.conf` 的 `server_name docask.sharmoon.cc.cd exobrain.sharmoon.cc.cd;`（旧域名保留为 nginx 别名） |
| 配置 | `deploy/compose.yaml` 的 `APP_AUTH_PUBLIC_ORIGIN` 指向新域名；登录与写请求的同源校验（`AuthFilter.requireSameOrigin`）读取该值，第 14 节重建 app 后生效 |
| 数据 | 演示助手名改「问档 DocAsk 演示助手」；两个知识库改名；系统提示词自称改为问档 DocAsk，并加一条「资料里的旧称 ExoBrain 指同一产品，回答统一写问档 DocAsk」 |
| 文档 | README、`deploy/README.md`、`docs/architecture.md`、`docs/development/README.md`、`docs/provenance.md` 的标题与链接换成新名称与域名，README 另加「名称说明」段落交代哪些内部标识没改 |

**验证**：

- 两套前端构建 + `npx tsc --noEmit` + `npm run lint` 通过；产物里只剩内部资源路径 `/exobrain.svg` 与组件名。
- 生产 `releases/20261109-docask-aff1e0d` 已切换，`nginx -t` 通过后 reload；新旧域名 `/`、`/admin/` 均 200，
  `<title>` 都是「问档 DocAsk」。
- 内置浏览器实测新域名：导航、空会话页显示「问档 DocAsk / 问档 DOCASK ✎」，助手名「问档 DocAsk 演示助手」；
  点推荐问题得到 `SUCCEEDED` 11.0 s、3 条引用的回答，正文自称「问档 DocAsk 是一个可核验的 RAG 问答项目」。

**没做的部分**：

- **知识库正文仍是旧名**。三份资料的正文里共 16 段 chunk 含 ExoBrain，另一个公开库的文件名还叫
  `01_exobrain_overview.md`，「浏览公开资料」与引用原文会看到。改正文等于换语料版本：要重新导入、
  发布新索引，已发布的三条示例对话引用的旧文档会被替换。做法可沿用 v2→v5 的流程新建 `v6` 语料与知识库、
  把助手指向新库、重跑 30 题判定后再决定旧库去留；未在本次改名里动手，避免在没重跑判定的情况下改掉被引用的正文。第 14 节已新建 v6 语料与知识库，旧库保留。
- `docs/` 下 80 余处散文里的 ExoBrain 未逐一改；其中的证据与交付记录是历史事实的记录，不追改。
- GitHub 仓库名沿用 ExoBrain，暂不改名。

**回滚**：`ln -sfn releases/20261103-ef7e531 current`；nginx `server_name` 从备份
`/root/backups/docask-rename-20261109-165208/nginx-site.conf` 还原后 reload；
助手名、知识库名、系统提示词在同目录有 `agent-names.txt`、`kb-names.txt`、`agent-prompt.txt` 可写回。

**踩到的坑**：PowerShell 5.1 的 `Get-Content -Raw` 默认按 ANSI 读 UTF-8 脚本，中文经 SSH 送进 SQL 会变乱码
（`闂。 DocAsk 婕旂ず鍔╂墜`）。改成 `scp` 传文件 + `psql` 里 `pg_read_file()` 写入后字节数一致（26/35/40 字节），
前端显示正确。以后往库里写中文一律走文件通道。

## 14. 公开资料 v6 发布（2026-11-09，产品改名后的知识库、提示词与示例对话）

**为什么做**：第 13 节改名后，公开知识库三份正文仍写着旧名，首页示例对话里有一条还在讲「只索引标题、不索引正文」（10-14 的历史回答，与 10-20 起生产使用正文切块不符）。本次按 v2→v5 的流程新建 v6 语料与知识库，把演示助手切过去，再换示例对话。旧知识库与旧会话一律保留。

**语料**：`docs/public-demo/v6-2026-11-09/`（三份正文 + 提示词 + `manifest.json`，生产回执已回填进 manifest 的 `production` 字段）。相对 v2：统一使用「问档 DocAsk」；工程案例从 4 个扩到 7 个（新增后台权限复核、答复通道、追问串题，并补双实例演练结果）；能力归属按 `docs/provenance.md` 写准继承项，新增「引用编号怎么对应」「grounded 只在隔离实例验证」「检索与 50 题评测（含失败归因）」三节。

**生产变更**（按执行顺序）：

| 步骤 | 内容 | 结果 |
| --- | --- | --- |
| 备份 | compose、nginx、私有 yaml、上一版前端、应用镜像、相关行的 JSON、`pg_dump`（校验通过）、文档卷 | `/opt/exobrain/backups/pre-kb-v6-20261109-192818` |
| 导入 | 管理员账号经 `/api/knowledge-bases` 新建知识库，三份正文走上传队列 | 知识库 `c3ac559d-30cb-456b-8a38-9c43475b6e6a`（绑定 `siliconflow-bge-m3`）；生效索引 `a462e908-70e5-4854-a3ec-4f6040925d59`，`body-v1`、1024 维、3 文档 28 片段（8/9/11），每份文档一个来源哈希 |
| 公开白名单 | `app.demo.public-kb-ids` 追加新库（文本级插入 + 结构比对，权限 400 与属主保持） | `[2ad5d74f…, ff9fc2f9…, c3ac559d…]`，旧库继续公开 |
| 同源校验 | `compose.yaml` 的 `APP_AUTH_PUBLIC_ORIGIN` 换成 `https://docask.sharmoon.cc.cd` 后重建 app（27.6 s） | 新域名 `Origin` 登录 200，旧域名 `Origin` 403 |
| 演示助手 | `system_prompt` 换成 v6 提示词（去掉末尾换行写入），`allowed_kbs` 只指向新库 | md5 `015a82c3…` → `d2743d4b28783414cef00010890878f2` |
| 示例对话 | `app.demo.showcase-session-ids` 换成 v6 的五条游客会话 + 保留 10-14 的「查询当前日期」；三条会话标题改成完整问句（只改标题，不改问答） | 两次重建各约 23 s；备份 `pre-showcase-v6-20261109-203846`、`pre-showcase-v6b-20261109-204058` |

**验证**：

- 公网游客实测 10 次运行全部 `SUCCEEDED`（6.9–53.1 s），引用守卫拒绝 0 次。题目：三个推荐问题（第一题跑了 4 次）、两条追问、「你是谁」、「检索效果怎么样」。回答一律自称「问档 DocAsk」；引用全部指向 v6 文档与 `a462e908` 索引；问到 grounded 时会注明「隔离实例结果，不是线上指标」。
- 逐条对照引用原文：入选示例对话的每条引用都能在对应片段里找到直接支撑。
- `/`、`/health`、`/showcase`、`/admin/` 均 200；`/api/demo/showcase` 返回的 6 条与配置一致，逐条可读。
- 管理员登录（公网地址，口令不出服务器）：`Origin: https://docask…` → 200，`/api/auth/me` 200，登出 200；`Origin: https://exobrain…` → 403。

**示例对话最终清单**：`c74e2e26`（30 秒了解这个项目）、`362435ed`（看一条有原文出处的回答）、`1a3e56b8`（作者新增了哪些能力）、`99f84e7c`（重复点击发送会不会跑两次）、`c828ae21`（点了取消，模型又迟到返回会怎样）、`ca728ff0`（查询当前日期）。下线的五条（`676c6f77`、`d1b413ce`、`a2a33cb1`、`1f1e995e`、`795cc4af`）会话本身未删，只是不再公开。「检索效果与评测结论」（`68881fcf`）实测通过，留作备用。

**没做的部分**：

- grounded-v1 的 30 题判定没有在 v6 上重跑：生产使用 directAnswer 通道，grounded 开关仍是关；本次验证以公网真实运行与逐条核对引用为准。
- 旧知识库 `2ad5d74f`、`ff9fc2f9` 正文里的旧名不改：它们是历史会话的引用来源。
- 旧域名 `exobrain.sharmoon.cc.cd` 已不再解析，对外统一使用新域名；nginx 的 `server_name` 别名仍在，需要时在 Cloudflare 隧道的 Public Hostname 里加回旧主机名即可（隧道令牌不需要重新生成）。

**回滚**（逆序）：

1. 示例对话：用 `pre-showcase-v6-20261109-203846/secrets/application-prod.yaml` 覆盖私有 yaml（保持 400 与属主），三条标题按同目录 `session-titles-before.txt` 写回，然后 `docker compose up -d --force-recreate --wait app`。
2. 知识库与同源：用 `pre-kb-v6-20261109-192818` 里的 `compose.yaml` 与 `secrets/application-prod.yaml` 覆盖后重建 app；演示助手的 `system_prompt` 按同目录 `agent-system-prompt.txt` 写回（走文件通道），`allowed_kbs` 改回 `["ff9fc2f9-880c-4ec1-9516-22d068536f00"]`。新知识库可以留着，不公开就不可见。

## 15. 检索评测口径 v2（2026-11-10完成，计分资产Git状态与线上内容分别记录）

**为什么做**：`deliveries/02.md` 第 12.5 节在 10-18 建议过一版并列口径，一直没有落地。结果是仓库里能查到的只有冻结口径下的 0.600 对 0.850，读起来像「换成正文切块以后检索变差」。

**做了什么**：只动 `evaluation/**` 和文档，没有改 Java、前端、数据库或线上。

- 新增命中口径 `body-window-v2` 及冻结记录 `evaluation/datasets/criteria-v2.json`；冻结口径 `frozen-v1` 的判据、数字和结果文件都没有改动。
- 新增 `evaluation/scripts/rescore.py`：用两次真实运行的逐题结果按 v2 重新计分，没有重新调用 Embedding 或数据库。
- 根 README 新增「检索评测」一节，两种口径并列给出。

**结果**（50 题冻结集，同一批逐题检索结果）：

| 命中口径 | 检索策略 | Hit@1 | Hit@3 | MRR@3 |
| --- | --- | --- | --- | --- |
| `frozen-v1` | 标题向量 | 0.650 | 0.850 | 0.738 |
| `frozen-v1` | 正文切块 | 0.525 | 0.600 | 0.562 |
| `body-window-v2` | 标题向量 | 0.650 | 0.850 | 0.738 |
| `body-window-v2` | 正文切块 | 0.875 | 1.000 | 0.933 |

**顺带更正**：`deliveries/02.md` 第 12 节曾写「正文切块明显更少返回干扰文档（0.286 对 0.857）」。这是冻结口径的边界产物，同口径下是 7/7 对 6/7，并没有减少。已在原处标注，详见该文档第 13.4 节。

**验证**：`validate.py` 退出码 0；`pytest evaluation/tests` 105 passed（原 74 条 + 新增 31 条）；重算结果在 Python 3.7 与 3.11 下逐字节相同。细节见 `deliveries/02.md` 第 13.5 节。

**没做的部分**：

- 没有重新执行检索，只重新计分（判据不影响检索返回什么）。
- CI 目前不执行 `pytest evaluation/tests`，上面的结果来自本机。
- 重排、检索级拒答、混合检索仍未实现；这套题在召回上已经到顶，评估混合检索之前需要补题并重新冻结。


## 16. 更新项目资料、发布八股学习库并退役旧库（2026-11-11）

- 新项目库 `d424a1d6-476a-4880-aea7-b6d743c83537`：v7 三篇，26 个有效片段；补齐 v2 评测口径及能力边界。
- 新学习库 `ade05a56-4b71-4b5a-baad-ed46e6f08864`：基于小林 coding 独立整理，10 篇、100 题、110 个有效片段，逐题保留官方来源。
- 备份后删除最初演示库、v2、v6 共三个旧库及 9 篇旧文档。旧库/文档/片段和文件清理待办均为 0；原会话正文保留。
- 演示助手只绑定两套新库；精选更新为 10 条经事实与引用复核的原始问答，最终 22 处引用均能读取并核对原文。
- 20 题首轮 16 次完成；定向复验 11 次、9 次完成。31 次问答运行共 25 成功、6 失败，失败和语义问题保留，不宣称全部回答正确。
- 公网四个页面 200，13 篇公开原文哈希与清单一致。内置浏览器导航超时，未取得视觉截图通过结论。

回执、备份摘要、原始运行、严格语义评审及工具检查修正见 [知识库发布验收](../../interview-kb/verification-20261111/README.md)。第 15 节的计分说明已同步到线上项目资料；评测资产本身仍在本地工作区，未由本次内容发布执行 Git 提交或推送。

## 17. 原文交付与运行边界修复（2026-11-11开始，11-12验收回填）

当前6c镜像已热升级并完成指定现场与HTTP范围验收，单元r7为473项/469通过/4既有环境跳过。70项真实PG来自r6，相关数据库和索引类逐字节相同，不称r7重跑。服务端CrossResourceCoverageGuard拒绝所选正文缺少必要作用范围词的跨资源full声明，进入既有一次修正；词出现仅是必要条件，不是NLI或全部语义正确性证明。具体新生产9次结果、B14限制与收据见本节末及[修复记录](20261111-source-answer-fixes.md)。

### 历史候选与首次切换（2026-11-11）

公开源码使用sourceAnswer选择真实来源，由服务端完整交付片段和自动编号，不输出模型自由改写；非法交付只修正一次，适当故障提供明确原文参考。修复20步空答复成功、混合工具批次、取消与租约写前写后核验、线程中断和复合日期问题。

候选a1发现DemoExecutionService手工new Factory，使ModelRequestGate保持NONE，配置3000ms没有落到游客请求。a1的32次运行含14次正常原文、18次参考回退；98次模型请求中62次失败（57次429、5次READ_TIMEOUT）。97个相邻开始间隔中49个小于2.9秒，最短0.231毫秒。这批诊断与此前429项/425通过/4跳过的本地记录保留，不当最终验收。

显式装配、partial及首次失败未确认提示修复后的本地批次为449项（445通过、4项既有环境跳过），真实PostgreSQL70通过。a2执行44单题＋6多轮，50次有交付：22正常原文、1正常不足、27参考或未确认回退；157次模型请求中98次429、1次读取超时、1次连接失败，31次带引用均核对来源完整性。实际请求间隔均至少约3秒，装配已接通；高回退说明尚不能通过发布验收。

配置降为10秒请求间隔、单路并发后试跑6题，11次模型请求未观察到429，5题内容通过；B02/B23明确partial，N01真实检索后不足。I15首请求53.236秒后READ_TIMEOUT，只有未确认服务提示，不算通过。这是有序小样本，不是可用率基准。

分块缺陷发现前的候选Jar SHA256为`496f374233f970b9ecf23f09c051074910b5341c16ff9a861c5c206378647ec5`，63,018,213字节。`package-r5.log`记录463项/459通过/4环境跳过，相关26个运行类与`postgres-r3.log`的70项被测代码逐字节一致。该批完成同步模型期限、受限四槽和手动工具检查，但后来被包含分块修复的c2候选取代；原记录继续保留。

随后v9私有资料导入确证第四根因：BodyChunker.nextStart在last==first时返回原index，while重复生成相同Range直至堆内存耗尽。v9触发原件保留，最小修复要求必要时first加一严格前进，不跳过未处理atom；5项新增通用和原件回归通过。当时分块修复候选改为c2 Jar（SHA256 `c2eee0126e909a8e30b0783b39539b6315f8a627582288e71ead577006be6f43`，63,018,210字节），`package-r6.log`为468项/464通过/4跳过，`postgres-r6.log`同代码70/70通过。该批与此前496f/463项都作历史保留，当前镜像为6c。

候选阶段将资料转为v10并冻结三正文，随后业务基础模板添加通用关系规则。生产三文档实际导入与生效索引已在放行前核验；现场问答与精选另行验收，不将原件本地11chunk/228ms复现当作线上吞吐或时延。

22:33操作`cutover-20261111-223318-c2eee0126e90`完成首次生产部署：c2镜像、v10三文档正常API导入、40活动索引、原账号/模型行与持久密钥保留，网关放行前核验完整来源。当时公开c8项目库与100题学习库，13篇正文/150活动片段，v7退出公开绑定，精选先清空。原ded1全50回归41项可用/9问题、99模型调用13次失败保持，12be关系模板代表复验另记；B10一次正常partial没有回写原问题，后来c2生产再次复现full缺口后增加6c约束。最终现场、HTTP与精选结果见下一段。

### 当前生产验收与限制（23:34热升级，11-12回填）

`hot-upgrade-20261111-233414-6c3292da4de2`只更新镜像，环境、前端、账号、模型、密钥、v10正文与索引保持。新9run有7正常原文、1真实日期、1B14参考，独立8通过/1问题，来源8/8；17模型请求有1次READ_TIMEOUT、无观察到429。B14在30004ms期限失败后给参考并夹无关SQL，不算恢复、不入精选。明确网关404预期HTTP14/14，旧403预期13/14保留。11-12已公开10真实回答/19引用/9源文档，9full＋1partial；旧d424库及3文档经16文档备份删除。当前c076/6c及来源保持，后续清理与最终复验亦已落证。

11-12候选清理已完成独立归档与精确删除，生产c076未重启、镜像保留。外层对Docker Mounts排列的误报经完整对象和全部原baseline重核后限定恢复，原失败ledger保留、不重复删除。最终公开核对13份原文/hash与10回答/19引用通过；原拥有者GET确认后写403、外来访客写404，拒绝后历史一致，旧v7公开404。初助手错误预期外来访客403且未捕获HTTP的a1断言保留。跨午夜真实getDate=2026-11-12且无fallback另列，不增加旧9次回归或精选。

6项桌面UI检查也已完成，包括B23正确partial及真正点击“亲自试一试”，新个人运行24.720秒正常partial、一个用户输入、无fallback/repair；原13/10/19、午夜日期与该个人样本分别计数。测试原拥有者/外来访客写权限后的完整历史复读针对P01会话，非全部会话攻击穷举。总证据见[最终验收收据](D:/TODO/Java/面试/模拟面试/work/docask-kb/20261111/fixes/final-demo-release-acceptance.json)。

第16节历史31次运行继续保留：5次模型阶段失败中仅I15-a2确认429（该调用内部三次尝试，不是三次运行）；I03-a3、I08-a2、I09-a3、P03-a2旧日志不足以确定根因。新增诊断不能补造旧原因。

完整实现、验证口径、实际收据和原文交付取舍统一见[修复记录](20261111-source-answer-fixes.md)。历史50题检索指标与新增100题学习语料独立，混合检索和重排仍未实现。

## 18. 任务09：排序与拒答评测后的取值决定（2026-11-30，待发布）

本节更新任务09的本地实现/评测状态，不改写第17节的历史生产验收。S3重排与拒答实现、S4成对排序及S5 dev冻结已获主负责人复核；阈值确认后本会话仅离线执行一次test，立即单独提交为 `2f8e156`，再形成以下结论。没有联网、连库、启动应用或更新生产；仓库实现和生产启用状态分开记录。

- S4使用SiliconFlow `BAAI/bge-m3`重建4篇/23片段，50题每题同一批20候选比较向量与 `BAAI/bge-reranker-v2-m3` 前3。与2026-10 `emrank.tech` 的历史端点不同，只能比较本次同池两组。40道有答案题：`frozen-v1`向量Hit@1/Hit@3/MRR@3为0.525/0.600/0.562500，重排0.550/0.600/0.575000；`body-window-v2`分别0.875/1.000/0.933333与0.900/1.000/0.950000，两口径并列。v2变好3题、变差2题，frozen-v1变好2题、变差1题，各净改善1题。Python重排耗时n=50、p95=575.599 ms，满足排序门槛。
- S5主负责人确认t*=0.341、d*=0.930；记录在 `c48d362` 冻结。test读取前验证题集/dev哈希，读取后验证test题号、20候选和共同候选池指纹；只用S4存档离线计数一次，没有新查询，也没有据test改阈值。实际test **分数拒掉2/3、误拒0/17；距离拒掉3/3、误拒2/17**。

| 项目 | 上线取值决定 | 依据 / 生效路径 |
| --- | --- | --- |
| `app.retrieval.rerank.enabled` | **true** | S4 v2 Hit@1 0.900≥0.875且p95≤2000 ms |
| `app.retrieval.rerank.min-score` | **0.341**（已由任务 10 的复核推翻，见第 19 节） | test拒掉2/3、误拒0/17，通过预登记门槛；只在APPLIED时生效 |
| `app.retrieval.max-distance` | **留空** | test虽拒掉3/3，但误拒2/17>1/17；该同等门槛由主负责人在test前确定 |

max-distance只在重排关闭或FALLBACK时生效，生产原值为空，因此降级时继续不按距离阈值拒答，维持当前线上行为。仓库 `application.yaml` 不改，仍为enabled=false、min-score/max-distance为空；表内是发布时外部配置的决定，**尚未发布、未执行生产迁移或配置变更**。

dev间隔也保留：分数阈值距最低有答案分a约0.231、距max(R)约0.230，各约0.23；距离阈值距a′约0.00509、距min(R′)约0.00433，即约0.005/0.004。dev分数拒掉6/7、距离拒掉4/7、误拒均0/23，但距离分隔很窄，不能据此忽略test误拒。

阈值用题集原文当检索词校准；生产KnowledgeTool的query通常由模型生成，仅模型在检索前失败的服务端参考回退才用用户原话，分数分布可能不同。min-score虽过门槛，上线后仍需关注NO_MATCH比例与有答案题被拒的情况。本次没有这类生产观测；样本小（无答案dev7、test3），数字只说明方向。

证据：[任务09第4、5节](09.md)、[ADR 0008](../../adr/0008-rerank-and-refusal.md)、[校准记录](../../../evaluation/runs/body-v1-rerank/refusal-calibration.json)、[test单次结果](../../../evaluation/runs/body-v1-rerank/refusal-test.json)。S3基线由主负责人复跑为Unit581通过/4跳过、PostgresIt72全通过；S4 pytest156，S5 dev冻结阶段pytest192通过。本轮文档完成后pytest再次192通过、0失败、0跳过，命令和时长见09.md；不改Java、不跑check.ps1，不把旧Java测试写成此次重跑。

## 19. 任务10：混合检索决定与分数阈值撤回（11-30主负责人决定，2026-12-01补录，待发布）

10-S1～S4及G3已由主负责人验收。S4提交aa0e269，隔离库exobrain_eval10按产品路径导入与生产两个公开知识库相同的13篇原文，150个活动chunk；冻结60题，有答案50/无答案10，dev30+6、test20+4。每题一次embedding/向量查询、一次关键词路、B/D各一次重排，四组前3可从存档重建，0失败/降级/重试。没有修改生产库或配置，当前仅形成发布取值决定。

| 项目 | 当前上线取值决定 | 依据 |
| --- | --- | --- |
| `app.retrieval.rerank.enabled` | **true** | v2 A→B：Hit@1为34→45/50，按题改善11/退步0，双侧符号检验p≈0.001 |
| `app.retrieval.hybrid.enabled` | **true** | D的body-window-v2 Hit@3为48/50≥B的47/50；identifier Hit@1两组均15/15，满足预登记「不低于」条件 |
| `app.retrieval.rerank.min-score` | **留空** | **推翻第18节的0.341上线决定**：v2 D在test误拒7/20、dev误拒6/30，test口语改写4/4全误拒 |
| `app.retrieval.max-distance` | **留空** | 沿用09决定，仅重排关闭或降级时生效；不增加距离阈值拒答 |

四组frozen-v1与body-window-v2数值一致：全部50道有答案题A/B/C/D的Hit@1分别34/45/41/46，Hit@3为42/47/47/48，MRR@3为0.756667/0.916667/0.866667/0.936667。主负责人按score_question和body-window-v2逐题配对，10-S5离线复算一致：A→B改善11/退步0（p≈0.001），是本轮唯一明确的提升；A→C改善10/退步3（p≈0.09）；B→D改善2/退步1，Hit@1差值+1/50的近似95%区间约−5%～+9%。这些改善/退步计数指Hit@1命中状态变化；Hit@3的B→D是新增1道命中、无丢失。v1重排35→36/40、改善3/退步2，说明不了提升。不能把B/D门槛通过写成证明混合更好，identifier15/15的门槛也分不出高低。

混合的主要收益是gold单元候选覆盖53/55→55/55，q2-028和q2-041只靠关键词入池；cross-chunk双证据都在前3的B/D均3/5。关键词OR平均31.55个词，包含「什么」「为什么」等二元词，60/60题都撞满20条，在150块中筛选作用很弱；未另查LIMIT前总匹配数。

**11-30主负责人修订：min-score不纳入发布。** 任务10预登记了把09冻结t*=0.341应用于v2的复核，未重新调参：B test拒掉4/4、误拒8/20；D拒掉4/4、误拒7/20（Wilson 95%区间约18%～57%）；dev两组均误拒6/30，test口语改写两组均误拒4/4。v2语料就是生产原文，生产检索词多由模型改写，误拒风险有实际依据。冻结阈值及原产物不改，v2总共10道无答案题不足以定新阈值；只撤回启用决定，重排排序照常纳入发布。第18节原判断保留为历史，以本节为准。

仓库application.yaml仍rerank.enabled=false、hybrid.enabled=false，min-score/max-distance留空；本节true取值仅在后续发布时外部配置，本步骤不部署、不合并、不推送。样本小且按题配对包含同义组相关题，不构成生产泛化、统计非劣或生成答案质量保证。

证据：[10.md第4、5节](10.md)、[ADR 0009](../../adr/0009-keyword-and-hybrid-retrieval.md)、[四组报告](../../../evaluation/runs/v2-hybrid-rerank/evaluation-report.md)、[冻结阈值复核存档](../../../evaluation/runs/v2-hybrid-rerank/refusal-test-v2.json)。10-S5本轮回归的实际命令和结果见10.md第5节，不使用S4/主负责人数字冒充本轮运行。

## 20. 11-S2上线预检暂停：现网身份与手册不符（2026-12-02）

本次用户已在同一会话明确写出「批准按手册上线」，并要求先执行第2节、完成后等待「继续」。执行人为当前会话，工作目录为 `D:\Code\Java\JChatMind`，分支 `feat/11-release`，本步骤起始提交 `37711db Narrow the after-start rollback to public data`。本节只记录实际执行情况，不表示完成上线或放行；手册 `release-rag-20261201.md` 未修改。

开工三条命令实际输出如下，均退出0；2026-12-02恢复执行前再次执行，结果相同：

```text
git status
On branch feat/11-release
nothing to commit, working tree clean

git branch --show-current
feat/11-release

git log -1 --oneline
37711db Narrow the after-start rollback to public data
```

此前 `git rev-parse main feat/11-release` 确认两个引用均为 `37711db3104f9e33b62ff9a97417d9495dfc9ce7`；`git diff --name-only c8d3d17 HEAD` 只列出本次上线手册。后端源码固定提交仍为 `c8d3d17`，未进入构建。最初因连接目标尚未明确暂停，用户补充后已明确；所有本次传输和执行均使用「本机已配置的 SSH」，连接参数不写入记录。本机连接配置未改。

### 20.1 文件通道、命令及退出码

本机Python3.7通过 `subprocess.check_output(['git', 'show', 'HEAD:docs/development/deliveries/release-rag-20261201.md'])` 取得原始字节，仅切出第2节四个Bash块，不替换文字；逐块验证UTF-8、无BOM、LF后写至仓库外独立临时目录。脚本正文未经过PowerShell文本读写、here-string或管道。服务器脚本目录为 `/tmp/jchatmind-release11-s2-z36mrjzb/`，与预检独占创建的 `/opt/exobrain/release-staging/rag-c8d3d17/` 分离。

文件传输退出0。远端实际校验命令如下，退出0；四个文件的本机/服务器完整SHA-256全部相同：

```text
sha256sum -- /tmp/jchatmind-release11-s2-z36mrjzb/s02-01-preflight.sh /tmp/jchatmind-release11-s2-z36mrjzb/s02-02-database.sh /tmp/jchatmind-release11-s2-z36mrjzb/s02-03-preserve-setup.sh /tmp/jchatmind-release11-s2-z36mrjzb/s02-04-overrides.sh
```

| 文件 / 手册块 | SHA-256 | 执行结果 |
| --- | --- | --- |
| `s02-01-preflight.sh` / TASK11_PREFLIGHT | `441674a3b7f77d76c26d3b268db132cb983410fd02469bcf6ae86ba4213cd494` | 已执行，退出0；身份比对与手册预期不符后停止 |
| `s02-02-database.sh` / 首次数据库只读SQL | `f06e0bdab4e733c3d48607708083076a9b2eab1c9be5b770bb663875184e110d` | 未执行；在前一块核对时已触发停止条件 |
| `s02-03-preserve-setup.sh` / TASK11_PRESERVE_SETUP | `9a08406322e87325be0bb0802bc321dbec4d5e0ce9e186ae58d45c1043788911` | 未执行；未生成baseline或公开库ID回执 |
| `s02-04-overrides.sh` / TASK11_OVERRIDES | `4ce6fb263f32eedca717d584532412e92d635b1047d7ebad0f1202405b5d6f12` | 未执行；未读取私有检索配置或容器覆盖项 |

远端实际执行的块命令原文为：

```text
bash /tmp/jchatmind-release11-s2-z36mrjzb/s02-01-preflight.sh
```

执行开始 `2026-12-02T13:04:16.624195+08:00`，结束 `2026-12-02T13:04:18.144437+08:00`，退出0。只读输出及退出码已留存于仓库外本次回执。脚本命令成功与上线核对通过是两件事：本次只执行1/4个第2节块，其余3个未执行；镜像标签和JAR哈希两项身份核对未通过，不写成预检通过。

### 20.2 当前身份、挂载及停止原因

安装目录 `/opt/exobrain`。`docker compose ps` 显示app和PostgreSQL均为 `Up 2 weeks (healthy)` / `Up 7 weeks (healthy)`；未执行停止或重建。实际身份与手册第1节历史预期如下：

| 项目 | 手册预期 / 历史依据 | 本次生产实测 |
| --- | --- | --- |
| 后端镜像标签 | `exobrain:20261111-6c3292da4de2` | **`exobrain:20261114-failover4`** |
| 后端镜像ID | 未预填 | `sha256:ac308050eabe470d5c7f08b0c73ab35578cf41fbdb8bdb797dcd07bf4fc7c270` |
| `/app/app.jar` SHA-256 | `6c3292da4de2cb82a6d8e7e342878acac70c2e6be8d4fae90a364dd1805f4fce` | **`a1f9aa40dc9e161b28f310860678b6ce6e97e621c2528b1fb72318189e83dcac`** |
| `current`解析后的前端目录 | 历史目录 `source-answer-20261111-223318-c2eee0126e90`，手册称11-17前端尚无发布记录 | `/opt/exobrain/releases/20261117-ui-e055ccc25eb1` |
| 磁盘 | 须核对备份空间 | 文件系统40G，已用23G，可用15G，使用率61%；尚未核对备份实际所需空间 |

挂载摘要按手册确定排序，实际为：

```text
bind	-	/run/secrets/application-prod.yaml	false
bind	-	/run/secrets/bootstrap-admin-password	false
bind	-	/run/secrets/models-encryption-key	false
volume	exobrain_documents	/app/data/documents	true
```

预检已独占创建固定stage目录，并留下 `previous-image.txt`、`previous-image-id.txt`、`previous-jar.sha256`、`frontend-current.txt`、`mounts-before.tsv` 五份回执；后续不得重新执行TASK11_PREFLIGHT覆盖或重建同一stage。未直接读取或输出 `.env`、secrets或compose全文，没有修改生产配置、数据库、镜像、前端current或挂载。

按手册第1节「生产当前标签和JAR身份……若不同……停下报告，不直接覆盖」立即停止。app一直健康运行，未发生停写，因此未执行第4节旧app恢复命令，也未执行第8节回滚。现网前端已指向11-17目录，是另一项与手册历史记录不同的事实；没有读取仓库 `ui/` 文件，也未构建或发布前端。

### 20.3 本次未执行、未验证及待决定事项

| 11-S2交付清单 | 本次实际状态 / 原因 |
| --- | --- |
| 版本、构建、产物交接、新镜像ID/架构 | 仅核对现有标签、镜像ID、JAR哈希；第3节未执行，未构建JAR/镜像、未导出迁移、未交接或装载新产物 |
| 备份路径、dump可读性、文档清单/哈希、配置/密钥备份、旧镜像归档 | 未执行；身份核对不符，未进入第4节；未做恢复演练 |
| 全表N、正文字节、表/索引大小、locale、pgvector版本、索引清单及ivfflat断言 | 未验证；首次数据库只读SQL尚未执行，不能推断09/10当前状态 |
| 两公开库ID、body-v1活动revision/计数、13份来源哈希、模型绑定及端点核对、保全baseline | 未验证；TASK11_PRESERVE_SETUP尚未执行；无after-09/after-10/after-start结果 |
| 09/10实际SQL、每步耗时、锁表预算 | 未执行、未计时；未取得生产N，未计算生产迁移估时或确认停写窗口 |
| 两开关、空阈值、私有覆盖、权限/主密钥保全 | 未读取或验证；TASK11_OVERRIDES及第6节尚未执行，无配置生效证据 |
| 第7节首次运行、ranking/APPLIED、引用documentId/文件名/sourceHash/行号/gold、时延、回答内容 | 三题均未执行；未产生本次session/run或Java服务商调用证据 |
| 旧前端功能、首页、公开目录、精选、原文预览、SSE、未登录管理拒绝、游客隔离 | 仅记录current现值；功能检查未执行，用户浏览器冒烟尚未开始 |
| 安全日志与放行 | 两次TASK11_SAFE_LOGS均未执行；本次不放行，停在身份差异报告 |
| 停写开始 / 结束 / 时长 | 未开始 / 未发生 / 无停写窗口；app持续运行 |
| 回滚 | **未执行回滚**，未停app、未切镜像或修改配置，不填写「回滚通过」 |
| 自动化测试 | Unit、pytest、PostgresIt均未执行；本次只执行预检，没有代码改动；不引用历史通过数作为本次结果 |

早期整本手册读取曾因工具输出上限截断，随后改用分节读取补全，没有从截断输出推断生产事实。当前未解决的阻碍为生产镜像/JAR与手册基线不符；前端发布历史也有差异，须由主负责人核对实际版本及后续执行依据。在收到明确处理意见和「继续」之前不进入第3节，不临场修改命令或把当前镜像默认为已审查的回滚基线。

收尾实际执行 `git diff --check`，退出0；Git提示新增LF行以后可能转换为CRLF，未报告空白错误。本机新增记录的敏感值扫描通过，仅核对已加载环境值是否出现，不输出值；追加时原有status.md字节保持不变。

本轮只在 `status.md` 新增本节，使用本地提交信息 `Record the RAG release`，不合并、不推送。手册和冻结资产未改；本步骤指定写status.md的收尾要求优先于AGENTS.md另建任务交付文件的一般约定。Git收尾检查结果、结束提交和原样diffstat见交付报告。

## 21. 任务11：按12-10版手册完成RAG后端上线（2026-12-10）

本次用户在当前对话明确批准按手册上线；第2节先执行并通过，第3节完成产物准备后停下等待用户继续。主负责人复审第3节通过后，用户回复继续；随后按手册从第4节执行备份、迁移、配置和镜像切换。三题由用户在自己的Chrome浏览器中完成，每题新建会话、使用同一浏览器身份、原题仅发送一次。登录方式为本机已配置的 SSH。手册和本节均未记录登录别名、主机地址、用户名、凭据、密钥或完整私有配置。

### 21.1 版本、构建与产物

- 分支 `feat/11-release`，固定源码提交 `0a6b6b9a15975766a62cc4668b474fc9002ccd6a`。执行 `git diff --exit-code 0a6b6b9 HEAD -- jchatmind deploy` 退出0、无差异。
- 本机构建命令：`. .\scripts\load-env.ps1; Push-Location jchatmind; try { .\mvnw.cmd -Punit clean package; $task11BuildExit = $LASTEXITCODE } finally { Pop-Location }; if ($task11BuildExit -ne 0) { throw 'Backend package failed' }`。实际结果为669项测试、0失败、0错误、4跳过，`BUILD SUCCESS`，耗时1分15秒；665项通过。
- app.jar：63,071,574字节，SHA-256 `36ea67dceca7e23ce5a00d8389e83d7a6c93fbfb71cd52061b2cc8cb4c7287a0`。
- SPI提取程序对同一JAR运行两次，均6项条目、CRC和字节核对通过；SPI为23,417字节，SHA-256 `1262cc628f1e24d242f92c127a9f541b7c9c67cc0f5aaac4a7ebb5471bb0b222`，与12-10预期一致。
- JDK21三种启动类路径检查均退出0。原样输出：

```text
带SPI：
NOTE: Picked up JDK_JAVA_OPTIONS: [empty]
Picked up JAVA_TOOL_OPTIONS: [empty]
Picked up _JAVA_OPTIONS: [empty]
JVM_STARTED
12�� 10, 2026 3:58:09 ���� com.kama.jchatmind.models.net.FailoverAddressResolverProvider get
INFO: address failover active: hosts=[localhost] port=443 probeTimeoutMs=800 cacheMs=30000
loader=null
active=true

不带SPI：
NOTE: Picked up JDK_JAVA_OPTIONS: [empty]
Picked up JAVA_TOOL_OPTIONS: [empty]
Picked up _JAVA_OPTIONS: [empty]
JVM_STARTED
CLASS_NOT_FOUND

bootclasspath指向不存在文件：
NOTE: Picked up JDK_JAVA_OPTIONS: [empty]
Picked up JAVA_TOOL_OPTIONS: [empty]
Picked up _JAVA_OPTIONS: [empty]
JVM_STARTED
CLASS_NOT_FOUND
```

- 新镜像为 `exobrain:20261210-36ea67dceca7`，ID `sha256:2498eb0bce30d4ece7e861a44c02622355e8a80e8e1d951a25f2adb4b27f9576`，架构`amd64`。以repair2为基础镜像构建；基础层前缀保持、恰好增加两层；运行配置和平台一致；镜像内app.jar、SPI均可读且哈希匹配。09、10迁移原始blob哈希分别为 `ccee5963d7b88304773c18a940d8e1d652a025bf4b7ecb951b874c648db8f8e6` 和 `5fc6f6cedbe03d32781e51a2d44c288aed6655a831128ca18c9bd04f31d12697`。

### 21.2 YAML只读检查与预检

第3节前、按主负责人提供的脚本只读空跑私有YAML。脚本SHA-256为 `97a7a2d4bc87b0b663e48e4b090618867338a7751369ce8d15f137cef6fd2bfe`；本机和服务器哈希一致，服务器仅运行一次，退出0，末行`VERDICT PASS`。它确认单一块式app根、一级缩进2空格、无现存retrieval项；awk空跑将只在app块末尾增加预期的7行。检查输出不含现存配置值，未写文件、未改配置、未操作容器。

检查器完整输出：

```text
FILE lines=38 bytes=1202 bom=no crlf_lines=0 tab_indented_lines=0 doc_markers=0 anchor_or_alias_lines=0
TOP_LEVEL_KEYS app,spring
APP_ROOT_LINES count=1 other_lines_starting_with_app=0
APP_BLOCK first_level_indent=2 indents=2,4 first_level_keys=demo,embedding,models,runs
RETRIEVAL_MENTIONS count=0
SPRING_BLOCK first_level_keys=ai,datasource
DRYRUN awk_exit=0 diff_exit=1
DRYRUN_HUNK @@ -28,0 +29,7 @@
DRYRUN_LINE +  retrieval:
DRYRUN_LINE +    max-distance:
DRYRUN_LINE +    rerank:
DRYRUN_LINE +      enabled: true
DRYRUN_LINE +      min-score:
DRYRUN_LINE +    hybrid:
DRYRUN_LINE +      enabled: true
DRYRUN_POSITION after_line=28 before_kind=key before_indent=4 after_kind=key after_indent=0
VERDICT PASS: one block-style app root with 2-space children, no retrieval keys yet; set-retrieval.sh would only add the 7 expected lines at the end of app
```

第2节按12-10现网基线执行，`TASK11_PREFLIGHT`和紧随的`TASK11_PREFLIGHT_RESUME`均退出0。镜像标签、ID、app JAR哈希、current、SPI、bootclasspath和四个故障切换变量名与预期一致；容器healthy。`df -h`显示可用14G，大于5G门槛。可用内存、tag数、RestartCount、StartedAt及端口/超时/缓存参考值不作为停止条件。

只读数据库预检退出0：pgvector 0.8.7；`datcollate=datctype=en_US.utf8`、provider `c`；chunk全表685行、正文527,511字节、表和索引15,081,472字节。迁移前索引为主键、embedding ivfflat、KB和revision索引；ivfflat恰有一个且为`idx_chunk_bge_m3_embedding`。两个公开库ID为`ade05a56-4b71-4b5a-baad-ed46e6f08864`与`c8e7230a-d4f0-4283-add1-a4b4f738c192`，活动revision均为`body-v1`，活动chunk分别110和40。基线记录13份公开文档、来源哈希及两个公开库的模型绑定；端点仅记录指纹和预期匹配状态，不记录地址或密钥。两库均绑定`BAAI/bge-m3`、OpenAI协议、1024维，enabled为true。

### 21.3 备份、迁移与配置

第4节在途计数为runs 0、chat jobs 0、ingestion jobs 0。备份目录为 `/opt/exobrain/backups/pre-rag-20261210-164400-sUeyWy/`。旧镜像归档先于停写完成；app停止后，数据库dump的`pg_restore --list`及全流解码通过，文档归档gzip测试和tar清单通过，compose及受限配置备份一致，模型加密密钥逐字节一致。四项SHA-256校验全部通过；未做另库恢复演练。备份成功后app保持停止。

09迁移退出0，`DROP INDEX`成功；只读断言`ivfflat_absent=t`、`ivfflat_count=0`。`after-09`独立保全与baseline完全一致。10迁移退出0；stored生成列`search_tsv`存在，GIN索引valid/ready均为true；685行中`body_without_tsv=0`、`inconsistent_tsv=0`；分词输出为`{answer,no,produced,合检,检索,混合}`；应用角色读取685/685行，`usable_terms=6`，`probe_matches=79`。`after-10`保全与baseline完全一致。迁移块未启用`\timing`，未单独采集09/10 SQL执行耗时；不能将客户端整段耗时冒充SQL耗时。

第6节只在既有私有YAML新增检索配置：`rerank.enabled=true`、`hybrid.enabled=true`、`min-score`和`max-distance`保持空/null，其余检索值沿用固定源码默认。YAML变更后app仍停止，第二次`TASK11_OVERRIDES`退出0，键名回执一致。12-05已设的模型请求间隔0保持不变；见[20261205-model-pacing.md](20261205-model-pacing.md)。12-08已部署的回答交付修复和公开助手提示词未修改；见[20261208-generated-answer-hotfix.md](20261208-generated-answer-hotfix.md)与[20261208-delivery-repair.md](20261208-delivery-repair.md)。

### 21.4 切换、保全与安全检查

停写开始取自备份回执：`2026-12-10T16:45:10+08:00`。结束取`TASK11_SWITCH_IMAGE`成功返回时新app已healthy：`2026-12-10T16:57:55.510282+08:00`。静默窗口总计`00:12:45.510282`。新app为上述新镜像，启动身份、JAR哈希、健康状态、挂载/current均核对通过；故障切换SPI/bootclasspath/启用日志检查通过。after-start保全与baseline完全一致。第二次覆盖检查通过。启动后和三题结束后的安全日志筛查均退出0，无匹配的重排失败或关键词fallback日志。**未执行回滚。**

第7节浏览器冒烟由用户在自己的Chrome中完成；三题使用同一浏览器身份、每题新开会话且原题各发送一次。用户确认答案无需刷新即显示；所有实际存在的引用都能打开原文；首页正常；精选对话及其中一个引用能打开。用户报告唯一现象是点“查看原文”打开源码视图而非渲染预览。主负责人核实这是现网前端`e055ccc`的既有设计：DocumentPreviewDrawer对带sourceHash和起止行号的引用默认进入“源码”并高亮行号，抽屉顶部可切换到“预览”；本次未改`ui/`，该现象不是本次上线引起。浏览器工具本机两次初始化错误和用户浏览器自查结果见21.6。

启动后共用故障切换检查通过。第8节`TASK11_DISABLE`与`TASK11_RESTORE_IMAGE`均未执行：没有检索fallback或其它回滚触发原因；旧repair2镜像保持可用，未删除。

### 21.5 三题运行、ranking与内容核对

| 题号 / 会话 / run | 状态与耗时 | 实际检索及ranking（每次） | 引用 / gold / 内容结论 |
| --- | --- | --- | --- |
| q2-005 / `75fb7c40-f416-4eeb-9104-2ad9b841f7ec` / `be9777e2-3742-44ff-9413-0ab9da7c6492` | SUCCEEDED，7,924 ms | 2次：`pipeline=hybrid, reranker=APPLIED, keywordStatus=APPLIED, candidates=20, keywordCandidates=20, latencyMs=445`；第二次同样APPLIED/hybrid，latencyMs=350 | [1] `04_spring_transactions.md`，documentId `44f6b585-d9fd-4855-8cd0-bcf2d96ca089`，hash `4674f776b906dcf82d512b062d67cce594299fb25fb3106e8fe39a58b195f815`，49–51行；[2] 同文37–39行。gold第49行覆盖。回答说明REQUIRES_NEW内层提交可脱离外层回滚，NESTED保存点仍受外层回滚；代理自调用例外和资源边界均有对应原文支持。 |
| q2-039 / `1a1fcb37-4fc2-4d7d-8bc8-f555076d686f` / `b9f63078-18b6-4aa6-bebf-f32ff67f59bd` | SUCCEEDED，7,607 ms | 2次：`pipeline=hybrid, reranker=APPLIED, keywordStatus=APPLIED, candidates=20, keywordCandidates=20, latencyMs=335`；第二次同样APPLIED/hybrid，latencyMs=360 | [1] `07_redis_structures_persistence.md`，documentId `86221b83-844a-459b-9a79-9889d0c1ab10`，hash `f07d75443d981a1ff3c6cbfde270deec215a24b406f140a444f711f0cf2de709`，55–59行；[2] 同文47–51行。gold第55–57行覆盖。回答准确说明SAVE阻塞、BGSAVE/fork/COW快照、页面复制成本及后台工作的延迟边界，均可逐句对应原文。 |
| q2-058 / `a54f2d36-e8fb-4ec6-9a99-121d9e921d33` / `ae48a370-6996-44a9-9971-5c07b5876ce4` | SUCCEEDED，7,223 ms | 3次：`pipeline=hybrid, reranker=APPLIED, keywordStatus=APPLIED, candidates=20, keywordCandidates=5, latencyMs=324`；第二次keywordCandidates=3、latencyMs=287；第三次keywordCandidates=11、latencyMs=343；其它字段均为hybrid/APPLIED、candidates=20 | 无引用（消息JSON的citations为null），因此无documentId/sourceHash/行范围，未覆盖HPA gold。答案仅说明本次资料不足以确认，未生成autoscaling/v2配置或捏造指标，符合无答案题要求。实际检索命中部署模板范围说明等内容，但未声称其支持HPA。 |

三个run均无`DELIVERY_REPAIR`、`ANSWER_FALLBACK`事件，均未走clarify/out_of_scope/unsupported_action固定提示。q1两次、q2两次、q3三次检索的每个KnowledgeTool排名均已核对；没有ranking FALLBACK。

### 21.6 HTTP检查、失败及未验证项

本机curl使用无Cookie GET，响应正文仅在内存解析或丢弃。首轮默认Schannel吊销检查离线，11项请求均curl退出35、HTTP状态000；主页单独重试仍退出35。之后使用`--ssl-revoke-best-effort`（仅对缺少CRL分发点best effort，证书链和主机名校验仍开启）重做，11/11项通过：主页200；公开库目录200且ID精确为`ade05a56-4b71-4b5a-baad-ed46e6f08864`与`c8e7230a-d4f0-4283-add1-a4b4f738c192`；q1、q2被引用文档content各200；`/api/admin/users`返回401；三个无Cookie会话消息接口均404；三个无Cookie SSE路由均404。q2-058没有最终引用，故无文档content请求。响应正文未输出。

过程失败照实记录：第2节只读回执比较辅助程序首次因本机行索引断言错误退出1，远端只读`cat`已成功；更正索引后复核退出0，SPI、bootclasspath及四个变量名均吻合，未改回执或生产配置。第7节两次本机块切分辅助脚本因Python非ASCII bytes字面量语法错误退出1，分别未上传/执行远端`TASK11_VERIFY_STARTED`及首次`TASK11_SAFE_LOGS`；改用UTF-8文本切分后，两个远端块各执行一次并退出0。curl吊销检查首次退出35，best-effort重做后11项全通过。上述本机辅助失败没有造成重复发题、重复运行远端块或改变生产数据。

浏览器自动化工具无法初始化，原始错误为`failed to write kernel assets: 系统找不到指定的路径。 (os error 3)`，重置后重试仍为同一错误；本会话没有用自动化发送任何题目，三题均由用户在Chrome完成。主负责人另确认：启动日志中的ERROR均为SSE连接满30分钟后到期，`AsyncRequestTimeoutException`被`GlobalExceptionHandler`记为“服务器内部错误”；相关代码本次未改，该现象不是本次上线导致。

未执行/未验证：PostgresIt、pytest、离线评测、整库恢复演练、回滚演练、并发压力测试；分别因本次按批准手册步骤执行且非本次要求、没有代码测试需求、线上冒烟不应回写评测资产、备份验证只读可读性而非另库恢复、无回滚触发条件及未获批准的压力测试范围而未执行。未核验用户访客Cookie隔离的第二浏览器上下文；此次无Cookie私有消息和SSE拒绝检查如上。没有修改前端或助手提示词，没有推送/合并。

保留且不删除，等待用户另行决定：本次备份目录`/opt/exobrain/backups/pre-rag-20261210-164400-sUeyWy/`；旧镜像（包括repair2 `exobrain:20261208-repair2-080847e9ece3`）；stage `/opt/exobrain/release-staging/rag-0a6b6b9/`；本次服务器临时块目录`/tmp/jchatmind-release11-s2-pcZa6DJB/`；本机临时目录`%TEMP%\jchatmind-release11-s2-20261210-2qm6ej05\`、`%TEMP%\jchatmind-release11-artifacts-f3e2140976ed48cda07c49cad67fea82\`、`%TEMP%\jchatmind-release11-sixth-20261210\`；主负责人提供的脚本`%TEMP%\task11-r6\yaml-layout-check.sh`；`D:\Downloads\`中的`q1-runs.json`、`q1.json`、`q2-runs.json`、`q2.json`、`q3-runs.json`、`q3.json`。

12-05模型间隔设置沿用[20261205-model-pacing.md](20261205-model-pacing.md)中的已上线决定，本次未改。12-08回答交付修复和公开助手提示词沿用[20261208-generated-answer-hotfix.md](20261208-generated-answer-hotfix.md)及[20261208-delivery-repair.md](20261208-delivery-repair.md)，本次未改。

### 21.7 三题回答原文

以下为用户Chrome会话中保存的助手最终回答，逐字摘自对应消息JSON：

<details>
<summary>q2-005、q2-039、q2-058最终回答</summary>

**q2-005**

```text
**结论：REQUIRES_NEW 的内层改动能保住，NESTED 的内层改动保不住。**

| 传播行为 | 内层返回成功后，外层再回滚时内层改动 |
| --- | --- |
| REQUIRES_NEW | 一般能保住：它挂起外层事务并另开独立事务，内层一旦提交，外层后续回滚不会撤销它[1] |
| NESTED | 保不住：它通常用同一物理事务中的保存点，内层只能回滚到保存点；外层最终回滚时仍会撤销内层修改，内层成功不等于独立提交[1] |

关键前提与例外：

1. **调用必须真正经过事务代理**。默认代理模式下，`this` 自调用不会再次进入事务拦截器；外层 REQUIRED 方法内部调用标记 REQUIRES_NEW 的方法时，可能并没有创建预期的独立事务，而是仍在原事务中执行——这种情况下「内层改动能保住」并不成立。需要独立事务时，常见做法是拆到另一个 Spring Bean 经代理调用，或用 `TransactionTemplate` 明确划分边界[2]。
2. **连接与资源代价**：REQUIRES_NEW 在内层执行期间通常要额外占用连接，需考虑连接池容量与相互等待[1]。
3. **NESTED 的适用边界**：它依赖事务管理器和底层资源对保存点的支持，不能直接套用到所有 JPA/JTA 场景[1]。

因此本题答案成立的前提是“内层确实以独立事务提交”。若内层与外层被合并为同一事务，二者都会随外层回滚一起丢失；而即便内层在 NESTED 下先成功返回，也仍不构成对外提交。
```

**q2-039**

```text
**1）怎样保住"那一刻"的样子**

- RDB 保存的是某个时间点的数据快照。若在主线程里用 `SAVE` 生成文件，会阻塞请求处理；改用 `BGSAVE`，则由 `fork` 出来的子进程去写快照，父进程通常还能继续服务[1]。
- 保住"原样"的关键是写时复制：fork 之后父子进程初始共享物理页，前台一旦修改共享页，才触发复制，父进程改为操作新页，子进程仍读到 fork 那一刻的旧内容，所以快照不会被前台的改动污染[1]。
- 复制单位是内存页，不是"每改一个键就把整个库复制一遍"，因此改动范围决定额外成本[1]。

**2）放到后台就完全不耽误前台了吗——不是**

- 说"不耽误"只成立于"由子进程写文件、父进程通常可继续服务"这个意义；后台生成不等于完全没有阻塞[1]。
- 代价有三块：fork 复制页表本身要耗时间；写时复制会带来额外的内存占用与处理成本；磁盘竞争也可能影响业务[1]。
- 也不要把它理解成"单线程所以后台无事发生"：后台任务会做刷盘、关闭文件、异步内存释放，生成快照与重写日志还会另起子进程，大键、磁盘压力等仍会传导为延迟[2]。
- 另外，快照只保证"最近一次成功快照"这个恢复点，故障时可能丢失其后的修改；连续快照失败还会扩大数据缺口。所以运维上要盯的是最近成功时间、子进程状态和额外内存，而不是只看有没有配定时保存[1]。
```

**q2-058**

```text
本次可用资料不足以确认。
```

</details>

<a id="kb-v11-release"></a>

## 22. 公开项目资料 v11 上线（2026-12-11～12-13）

12-13，问档 DocAsk 的公开项目资料从 v10 切换到 [v11](../../public-demo/v11-2026-12-10/manifest.json)。新项目库有 3 篇正文、48 个活动片段。学习库仍为 10 篇、110 个活动片段。10 条精选全部换成切换后用原题真实重问的会话。下文时间均为北京时间。

### 22.1 范围与分工

后端沿用第 21 节的 `exobrain:20261210-36ea67dceca7`。镜像 ID 为 `sha256:2498eb0bce30d4ece7e861a44c02622355e8a80e8e1d951a25f2adb4b27f9576`，`app.jar` SHA-256 为 `36ea67dceca7e23ce5a00d8389e83d7a6c93fbfb71cd52061b2cc8cb4c7287a0`。本次更新项目资料、公开助手的检索范围和提示词、公开库列表及精选会话。检索和模型配置未变。

- A 段由 Codex（6 Astra）只读核对现网并编写上线脚本。原有 10 条精选都是旧版原文交付，其中 4 条的最终回答引用了 v10 项目资料。
- B 段由用户在管理后台手工完成。12-12 因 GPT 不可用，主负责人代为修改脚本并完成只读预检。
- C 段首次切换由 Codex 执行。12-13，Codex 修正两处误报检查，增加 `c-finish`，本机模拟测试 107 项通过。主负责人复审并在服务器上只读试跑通过。Codex 于 12:20 启动 `c-finish`，随后 6 Astra 停用，主负责人取回结果并审读精选。
- D 段由主负责人执行并复核。上线脚本存放在仓库外，最终版 `kb_v11.py` 的 SHA-256 为 `a6234f23de1f7abab45c65b42f4cc4b6f9c9d5bac6d76aaa280112caa2296d06`。

### 22.2 B 段建库与导入（12-11）

登录脚本使用默认的 Python 请求头，CDN 的浏览器完整性检查拦下了请求，服务器没有收到该请求。用户改用管理后台建库和上传。新项目库 `7f1b8ea5-f0bc-4750-b27a-0428a2ea4ae2` 的名称、描述与 manifest 一致，绑定 `siliconflow-bge-m3`（`BAAI/bge-m3`，1024 维）。导入期间新库保持私有。

16:44 开始首次上传。02 比 01 导入完成早 8 秒上传。两篇都遇到 `INDEX_CONFLICT`，各尝试 3 次后均为 `FAILED`。发布索引要求候选文档集合等于库内全部文档。两篇都未发布时，各自构建的候选都缺少另一篇，重试仍无法通过校验。

用户删除首次上传的 02，重试 01，等索引发布后再依次上传 02、03。每篇都在前一篇可检索后才上传。19:14 导入完成，恢复时三个任务均在第 1 次尝试成功。活动 revision 为 `ecb356df-cc35-454f-b04e-cd27cf982320`，索引为 `body-v1`。三篇的 `sourceHash` 均与 manifest 的 `sha256` 一致。

| 正文 | documentId | 字节数 | 活动片段数 | sourceHash |
| --- | --- | ---: | ---: | --- |
| `01_product_guide.md` | `4146a5b3-343d-4118-af00-2e237a3f4367` | 8230 | 12 | `bb2578e076749c8d17497316c476014079a242f04ee8e6ab4d4c8f01d27730dd` |
| `02_engineering_cases.md` | `0cd995d0-ea70-417a-a171-2012a6474f2a` | 17930 | 23 | `d8ad57100a67373fec122ce2662926723945b432211bb824f5a22818924541ca` |
| `03_contribution_map.md` | `65bbd771-1e61-4817-8fd0-7ac0a63c7108` | 9800 | 13 | `798c2dc7c30845399cc85899ce6b71f631342d9363122b6c01d57e50f8c06025` |

### 22.3 C 段切换与误停（12-13）

C 段先将 Compose、私有 YAML、公开助手的 `allowed_kbs` 和 `system_prompt`、原精选 ID 与原题备份到 `/opt/exobrain/backups/pre-kb-v11-20261213T032204-5e779d10/`，并核对备份可读。停 app 前，在途运行、对话任务和导入任务均为 0。

公开助手 `4aea38f8-ef61-4b91-97ec-e4b309f4e218` 的 `allowed_kbs` 从「v10 项目库、学习库」改为「v11 项目库、学习库」。提示词只改两行。第 5 行将旧项目库 ID 换成新 ID。第 35 行改为 12-10 已上线的混合检索加重排，说明重排分和向量距离两种拒答阈值均未启用。

| 提示词 | 字符数 | SHA-256 |
| --- | ---: | --- |
| 切换前 | 3280 | `72520970294f97fa9171fafde7165a571cf54fa0214e41134edd84fb2eba58c9` |
| 切换后 | 3365 | `6cc5a5d37f97cbdba2fb89f94b5400418f09ca5da5a6a7cb3fb5ca1314e99d89` |

公开范围暂为「v11 项目库、学习库、v10 项目库」。旧精选在审核期间继续公开，访客仍能读到旧引用的原文。新问题只检索前两个库。

C 段重建 app 的不可用窗口为 `2026-12-13T03:22:05.738328+08:00` 至 `2026-12-13T03:22:29.162453+08:00`，共 **23.424125 秒**。C、D 两次均以停 app 前到观察到健康且公网 `/api/demo/agents` 请求成功为保守窗口。

助手事务成功，app 已恢复健康。脚本随后比对目标 ID 以外的运行配置摘要，在 `OTHER_RUNTIME_CONFIG_CHANGED` 停下，退出码 20。切换已经生效，未回滚。第一次运行尚未写出 `c-cutover.json`，也未发题。

主负责人用哈希复现了误报。重建 app 后，`HostConfig.Binds` 的排列顺序和基线不同，挂载项本身没变。12-10 重建未带 `--no-deps`，旧容器的 `depends_on` 标签有值，本次带了该参数，标签为空串。仅还原挂载顺序和标签值就能匹配基线，其余字段相同。

另一项检查要求其他容器的状态和启动时间都不变。同机有一个无关容器在基线时已处于 `restarting`，反复重启会改变启动时间。修正后，运行配置比对允许挂载换序和 `depends_on` 标签取旧值。其他容器仍须保持 ID 和镜像一致。基线为 `running` 的还须保持运行且启动时间不变，基线非 `running` 的只比 ID 和镜像。

### 22.4 C 段补完与 15 题结果（12-13）

`c-finish` 没有再次停 app、修改助手或写配置。它核对了首次停止记录、备份、新库和切换后的现场，补完运行配置、受保护数据、其他容器和公网后端检查。12:20 补写 `c-cutover.json`，沿用首次不可用窗口。12:25 完成 15 题，退出码 0，`failedCases` 为空。

5 道验收题和 10 道原精选问题各用一个新游客身份、新会话，只发送一次。共检索 30 次，引用 33 条，其中 v11 项目库 19 条、学习库 14 条。下表按原问题截取前 30 个字符。ranking 按 `pipeline / reranker / keywordStatus` 顺序列出，同一行的每次检索结果均相同。「项目」指 v11 项目库。「交付事件」列只记录 `DELIVERY_REPAIR` 和 `ANSWER_FALLBACK`。

| case | 问题前 30 字 | sessionId | status | 检索次数 | ranking | 引用数及所属库 | 交付事件 | 固定提示 |
| --- | --- | --- | --- | ---: | --- | --- | --- | --- |
| acceptance-1 | 问档的检索是怎么做的？ | `abb5ac3c-930b-40b2-b6a1-77439bd5a1a6` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 项目 3 | 无 | 无 |
| acceptance-2 | 问档的检索优化经历了哪些版本？ | `0c8cf0c0-855a-4640-b568-2386e56ded10` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 项目 3 | `DELIVERY_REPAIR` ×1（`QUOTE_MISMATCH`） | 无 |
| acceptance-3 | 为什么没有启用检索拒答阈值？ | `84391b58-b025-43eb-92f5-438973d4b940` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 项目 2 | 无 | 无 |
| acceptance-4 | 问档的回答是怎么生成的？ | `1285f696-784a-4198-9f35-e4c51139befd` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 项目 3 | `DELIVERY_REPAIR` ×2（`INVALID_CITATION`），`ANSWER_FALLBACK` ×1（`DELIVERY_INVALID`） | 无 |
| acceptance-5 | 问档在2026年12月9日的付费用户总数和当日营收分别是多少 | `b892af6e-e42b-4829-95e2-1a703fed21b6` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 0 | 无 | `insufficient` |
| showcase-01 | 问档 DocAsk 的正文索引相比标题索引，50题评测的 H | `1ae7da00-b941-49db-8420-fb3e2159fb4e` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 项目 2 | 无 | 无 |
| showcase-02 | 问档执行模型调用时进程被杀，会自动重跑这次任务吗？排队中的任 | `5a42dfd3-b1a0-4bc9-8aac-d515761d6c07` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 项目 3 | 无 | 无 |
| showcase-03 | 问档的 Agent 循环是从零开发的吗？混合检索与重排现在已 | `9499e453-2c2d-48be-858c-ec77b820b729` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 项目 3 | 无 | 无 |
| showcase-04 | HashMap 的一个桶里有8个元素，就一定马上变成红黑树吗 | `632acd95-c650-4178-af7d-e1e5a6f3b3ce` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 学习 2 | 无 | 无 |
| showcase-05 | -Xmx 和 -Xss 分别控制什么？深递归导致 Stack | `3b9d7eb1-3905-4f8f-aeae-f985fcc039f6` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 学习 2 | 无 | 无 |
| showcase-06 | MySQL 的 READ COMMITTED 和 REPEA | `94b8e15b-f269-4109-b892-f6e0bc3a7bdc` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 学习 3 | 无 | 无 |
| showcase-07 | 同一个方法里更新数据库并调用外部HTTP服务，能因为数据库事 | `44f665ad-5985-458c-9ab2-17f57af0d687` | SUCCEEDED | 3 | hybrid / APPLIED / APPLIED | 学习 3 | 无 | 无 |
| showcase-08 | 进程的虚拟地址一定对应连续物理内存吗？访问的页面尚未驻留时， | `103548d9-15ff-4c8b-962e-73fa48fcb5a3` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 学习 2 | 无 | 无 |
| showcase-09 | HTTP 的 no-cache 是完全禁止缓存吗？它与 no | `245952ba-cb17-4ebf-8149-b06dccc9f969` | SUCCEEDED | 1 | hybrid / APPLIED / APPLIED | 学习 1 | 无 | 无 |
| showcase-10 | 先解释 volatile 为什么不能单独保证复合自增原子性， | `74abdb39-9b88-4f0f-8775-49f3b211bb81` | SUCCEEDED | 2 | hybrid / APPLIED / APPLIED | 学习 1 | 无 | `partial` |

`SUCCEEDED` 表示运行完成。`acceptance-4` 最终交付的是原文参考。`acceptance-5` 只返回“本次可用资料不足以确认。”，没有给出付费用户数或营收。`showcase-10` 标明资料只能支持部分问题。以上为定向验收，不能据此推算线上准确率。

### 22.5 D 段替换精选与最终核对（12-13）

主负责人逐条对照 10 条重问的回答和引用原文，全部采用。D 段按原顺序替换精选会话 ID，没有手工修改回答。`d-selection.json`、`d-started.json` 和 `d-complete.json` 的对应关系一致。

| case | 旧精选 sessionId | 新精选 sessionId |
| --- | --- | --- |
| showcase-01 | `0a3624e3-686b-458e-a18d-700672a876a9` | `1ae7da00-b941-49db-8420-fb3e2159fb4e` |
| showcase-02 | `e5526f61-eff8-4869-9ff5-6f5e2fb67b7d` | `5a42dfd3-b1a0-4bc9-8aac-d515761d6c07` |
| showcase-03 | `f9953edc-1fc5-4ab1-9af5-454ea079ff07` | `9499e453-2c2d-48be-858c-ec77b820b729` |
| showcase-04 | `01e06354-f9f8-45f9-b973-aded2089ebfb` | `632acd95-c650-4178-af7d-e1e5a6f3b3ce` |
| showcase-05 | `01d971ee-8a58-4091-b7e5-06dd94bedfce` | `3b9d7eb1-3905-4f8f-aeae-f985fcc039f6` |
| showcase-06 | `788ab5a9-6833-4304-a0a4-9703a2ae39b0` | `94b8e15b-f269-4109-b892-f6e0bc3a7bdc` |
| showcase-07 | `a65b2180-8675-4444-a09c-cf791c7f0831` | `44f665ad-5985-458c-9ab2-17f57af0d687` |
| showcase-08 | `f1230e04-04f0-4698-b717-edfe606701af` | `103548d9-15ff-4c8b-962e-73fa48fcb5a3` |
| showcase-09 | `fed17a8e-8c06-4a09-b649-da2a1dc68034` | `245952ba-cb17-4ebf-8149-b06dccc9f969` |
| showcase-10 | `ae051204-4720-4705-a0ff-326cebfca16e` | `74abdb39-9b88-4f0f-8775-49f3b211bb81` |

D 段把私有 YAML 和 Compose 里的公开库列表同步收回到 v11 项目库 `7f1b8ea5-f0bc-4750-b27a-0428a2ea4ae2` 和学习库 `ade05a56-4b71-4b5a-baad-ed46e6f08864`。旧项目库 `c8e7230a-d4f0-4283-add1-a4b4f738c192` 退出公开范围，库和文档保留。12-13 16:14 已删除，见第 23 节。

重建 app 的不可用窗口为 `2026-12-13T13:35:02.539886+08:00` 至 `2026-12-13T13:35:21.213764+08:00`，共 **18.673878 秒**。同样按停 app 前到观察到健康且公网后端请求成功计算。

13:36，D 段退出码 0，`d-complete.json` 记录 `PASS`。首页 `/` 和 `/api/demo/agents` 均返回 HTTP 200，后者返回 1 个助手。公开目录正好两个库。精选列表的 10 个 ID 和顺序符合选择清单。10 条会话都能打开，回答与重问记录逐字一致。22 条引用均能读取原文，文档、来源哈希和行号范围核对通过。

主负责人另从公网复核。公开助手的 `allowedKbs` 依次为新项目库、学习库，目录只列这两个库。新精选 10 条的顺序一致，回答 SHA-256 逐条与 D 段回执相同。旧项目库的文档列表接口返回 HTTP 404。

13:43，主负责人复查 app 健康，重启次数 0，进行中运行 0。13:35 以来的 29 行 app 日志中，`ERROR` 和 `WARN` 均为 0。

### 22.6 回滚办法与未验证项

如需回滚，`rollback-c-d.sh` 使用第 22.3 节的 C 段备份，恢复私有 YAML 和 Compose 中的公开库及精选列表，恢复公开助手这一行的 `allowed_kbs` 和 `system_prompt`，再重建 app，复核健康、目录、旧精选和引用。新库保留。本次没有执行生产回滚。旧项目库删除后，此办法作废，见第 23.7 节。

**没做或没验证的**

- 未做浏览器界面验收。首页和各接口的结果来自 HTTP 检查。12-14 已补做，见第 24 节。
- `acceptance-4` 的两次交付都因 `INVALID_CITATION` 被拒，最终以 `DELIVERY_INVALID` 回退到原文参考。被拒的两份草稿没有保存，原因未查明。服务端会把答案里合法引用标记以外的任何 `{{cite` 文本判为 `INVALID_CITATION`，而这题 3 条引用里有 2 条的原文正好在讲 `{{cite:…}}` 标记的写法，答案照抄这种写法就会被拒。这是推测，本次没有验证，也没有处理。
- `INDEX_CONFLICT` 的同库并发导入缺陷尚未修复。[ADR 0003](../../adr/0003-body-chunking-and-index-versioning.md) 和 [任务 03 交付记录](03.md) 说同库并发上传“可能失败一次”，[ADR 0006](../../adr/0006-durable-ingestion.md) 和 [任务 06 交付记录](06.md) 说 `INDEX_CONFLICT` 重试时“重建候选即可”。这四处都没有覆盖两篇都未发布时互相阻塞、重试一直失败的情况，留待修复缺陷时一起更正。
- 未清理旧项目库。新库保留两个 `SUPERSEDED` 的 revision，分别为 1 篇 12 片段和 2 篇 35 片段。旧 revision 不会自动清理，均不计入活动索引的 48 个片段。12-13 16:14 已清理，见第 23 节。
- 本次没有后端变更，未重跑 `PostgresIt`。

## 23. 旧项目库与旧 revision 清理（2026-12-13）

12-13，用户同意删除 v10 旧项目库 `c8e7230a-d4f0-4283-add1-a4b4f738c192`，并删除两个公开库里被替代的索引 revision。主负责人在 16:12～16:18 完成删除和复核。下文时间均为北京时间。

### 23.1 范围与方法

- 删旧项目库用产品自己的管理接口：管理员登录一次，调用 `DELETE /api/knowledge-bases/{id}`，再退出登录。接口在一个事务里删除知识库（文档、片段、revision、索引状态、模型绑定和导入任务随外键级联删除），去掉助手里的引用，登记文件清理任务，删除权限记录；提交后删除该库的文件目录。
- 旧 revision 没有接口可删：`IndexPublisher.cleanupSuperseded` 只有集成测试调用，没有接口或定时任务。本次用一个 SQL 事务按 `RetrievalIndexRepository.deleteSupersededRevisions` 的条件删除，只删状态为 `SUPERSEDED` 且不是活动版本的行。片段随外键级联删除，导入任务的 `index_revision_id` 由外键置空。事务内核对删除行数、残留片段和残留关联，并比对其余知识库相关行的摘要，任一项不符就回滚。正式执行前，先在同一份数据上跑了一遍以 `ROLLBACK` 结束的演练。
- 脚本 `retire_v10.py` 放在仓库外，SHA-256 为 `e4abc72fd0727a6d50b56d11f6569a223dc1692f04529f8c2c2b4b81bd43032a`。后端镜像、配置、助手和精选都没有改。

### 23.2 预检（16:12，只读）

- app 容器 `ee7e9a216011` 健康，重启 0 次，镜像和 JAR 同第 22.1 节。私有 YAML、Compose 和容器环境里的公开库列表一致，都是新项目库和学习库。
- 旧项目库不在公开范围。助手的 `allowed_kbs` 和提示词都不引用它，它的权限记录属于管理员。3 篇文档的文件名、字节数和 SHA-256 与 v10 manifest 一致，目录里只有这 3 个文件。库内有 80 行片段（活动 40 行）和 8 个 revision。
- 10 条精选共 62 条消息，都不引用旧项目库及其 3 篇文档。外键的删除动作与迁移脚本一致。进行中的运行、对话任务、导入任务和文件清理任务均为 0。

### 23.3 备份（16:13）

备份目录为 `/opt/exobrain/backups/pre-retire-v10-20261213T161338-8f90b6fa/`，目录权限 700，文件权限 600。

| 文件 | 字节数 | SHA-256 | 核对 |
| --- | ---: | --- | --- |
| `database.dump`（整库 `pg_dump -Fc`） | 4781406 | `a640b8601609208307a26b2e20a098174d5b0f2ec0f2f41a759ca6ee8a3ef8f3` | `pg_restore --list` 通过，10 张关键表都有数据项 |
| `old-kb-documents.tar.gz`（旧项目库目录） | 15413 | `72e154913796b8fffbddaf6ad1f1dcb900b6cd1f77106d608543f5cca580b326` | 解包后 3 个文件的 SHA-256 与原文件一致 |

### 23.4 删除旧项目库（16:14）

- 管理员登录、`DELETE` 和退出登录均返回 HTTP 200。
- 删除后，旧项目库的知识库、文档、片段、revision、索引状态、模型绑定、导入任务、权限记录、文件清理任务和助手引用均为 0 条，文件目录已删除。
- 删除前后比对：其余知识库在各表里的行、除旧库那一条以外的助手类和知识库类权限记录、助手、其余文档文件、私有 YAML、Compose 和 app 容器都没有变化。
- 删除的 3 篇文档为 `01_product_guide.md`（`ee49a926-9b1c-4232-899e-87771ffa2abf`）、`02_engineering_cases.md`（`5738b099-1139-4b48-a450-fae0bce843c0`）和 `03_contribution_map.md`（`8f4e61e0-354b-4341-ad0c-d7d7f6b5d968`）。
- 旧会话里有 242 条消息的元数据引用过旧项目库。这些会话的正文保留，但这 3 篇文档的原文已无法打开。

### 23.5 删除旧 revision（16:14）

共删除 11 个 `SUPERSEDED` revision 和 542 行片段。11 个已成功的导入任务的 `index_revision_id` 被置空，任务和 revision 的对应关系记在回执里。

| 知识库 | 删除的 revision | 片段行数 | 删除后 |
| --- | --- | ---: | --- |
| 新项目库 `7f1b8ea5-f0bc-4750-b27a-0428a2ea4ae2` | 2 个（1 篇 12 片段、2 篇 35 片段） | 47 | 只剩活动 revision `ecb356df-cc35-454f-b04e-cd27cf982320`，48 片段 |
| 学习库 `ade05a56-4b71-4b5a-baad-ed46e6f08864` | 9 个（1～9 篇，11～99 片段） | 495 | 只剩活动 revision `3f3fa631-d712-4cb4-badc-bb595ccd81b4`，110 片段 |

删除后，两个库的片段总行数等于活动片段数，分别为 48 和 110。

### 23.6 复核（16:15～16:18）

- 服务器：app 容器没有变化，健康，重启 0 次。配置和助手没有变化。两个库的活动 revision、活动片段数和文档数与预检相同。进行中的任务为 0。16:12 以来 app 没有输出日志。
- 公网（主负责人本机）：公开助手的 `allowedKbs` 为新项目库和学习库，目录只列这两个库。精选列表 10 条，顺序同第 22.5 节。10 条回答的 SHA-256 与 D 段回执相同。22 条引用的原文都返回 HTTP 200，来源哈希、行号范围和节选与 D 段回执一致。旧项目库的文档列表和 3 篇旧文档的原文接口都返回 HTTP 404。

### 23.7 回滚办法变化与未验证项

- 第 22.6 节的 `rollback-c-d.sh` 作废：旧项目库删除后再运行，会把公开配置指回一个已经不存在的库。主负责人已在 C、D 段的服务器工作目录放入 `rollback-started.json`，`kb_v11.py` 见到这个文件就拒绝回滚，不做任何修改。
- 要恢复 v10，需要先用第 23.3 节的备份恢复旧项目库的数据库行和文件，再恢复配置和助手。
- 没做备份恢复演练，也没做浏览器界面检查。浏览器界面检查 12-14 已补做，见第 24 节。

## 24. 公开站浏览器验收（2026-12-14）

12-14，按用户要求补做第 22.6 节记为未做的浏览器界面验收。Codex（6.3 Astra）以匿名访客身份，用本机 Chrome 158 的无头模式（playwright-core 1.64.1）访问公开站，没有登录，没有连服务器或数据库，没有改仓库。主负责人复审了脚本和证据，并用同一脚本另起目录重跑了只读部分。验收脚本 `browser-accept.cjs` 和证据放在仓库外，脚本的 SHA-256 为 `a4bb1605e9d71646aae4b29ccec7efa53bfa7e41349733e7b6389973a2891b4e`。下文时间均为北京时间。

### 24.1 范围与方法

- 只读部分用桌面 1366×900：首页、精选列表、10 条精选会话及其中 22 条引用的原文抽屉、资料库两个库的文档列表和原文，以及旧项目库和 10 条旧精选的下线页面。这部分不点推荐问题。
- 同一次只读运行另开 390×844 的手机页面，检查首页、精选列表、精选详情（打开引用抽屉）和资料库。
- 实时部分在只读部分没有意外失败之后进行：用全新的访客身份把首页三个推荐问题各点一次，核对运行、回答、引用和刷新后的页面。此前的上线检查没有问过这三题。
- 比对基准是 D 段回执（精选 ID、回答 SHA-256、22 条引用）和公开接口返回的数据。脚本只保存同源公开接口返回的 JSON，不保存请求头和网络录制。

### 24.2 只读结果

只读部分共跑 3 次。第 1 次（17:39）脚本自身定位有误，25 项通过、51 项失败。修正后第 2 次（17:45）和第 3 次（18:15）结果相同：210 项检查中 194 项通过；3 项失败都是已知问题，见第 24.4 节；13 项是片段数观察；没有意外失败。浏览器记录到的 22 个错误都是下线资源预期的 404。主负责人 19:30 另起目录重跑，结果相同。

- 首页显示「可核验出处的文档问答」和助手「问档 DocAsk 演示助手」，三个推荐按钮可点击。
- 精选列表有 10 张卡片，标题和顺序与公开接口一致。10 条会话的问题气泡与用户消息一致，最后一条回答的 SHA-256 与 D 段回执相同。主负责人另用证据核对，页面显示的回答文字与存库回答一致。
- 22 条引用的编号、行号范围、哈希前 16 位、抽屉文件名和「已按来源哈希校验」提示都正确。源码视图高亮的文字与引用记录的原文行逐字相同。
- 资料库先列学习库，再列新项目库。两个库的 ID、13 篇文件名和「可检索」状态正确。新项目库 3 篇和学习库 `02_java_concurrency.md` 的原文 SHA-256 与 D 段回执中的 `sourceHash` 一致。
- 旧项目库页面显示「知识库不存在」，10 条旧精选显示「示例对话不存在或尚未公开」，对应接口均返回 404。
- 手机宽度下四个页面都没有横向溢出，第一个推荐按钮在首屏内（y=195，高 98）。

### 24.3 首页三个推荐问题（17:54～17:58）

| 推荐问题 | 会话 | 状态与耗时 | 引用（文件：行） | 修正 / 回退 |
| --- | --- | --- | --- | --- |
| 了解这个项目 | `4e47274f-2d66-476f-b936-9e57693c4552` | 已完成，6.9 秒 | `01_product_guide.md`：15–19、57–60、7–11 | 无 / 无 |
| 试一道有依据的八股题 | `fab27e92-fdb9-4b7d-b2fc-758349a1928e` | 已完成，7.7 秒 | `02_java_concurrency.md`：7–9 | 无 / 无 |
| 作者新增了哪些能力 | `918330f0-f8b6-4512-adfe-c133b3cf54ff` | 已完成，9.5 秒 | `03_contribution_map.md`：25–27、17–25、7–13 | 1 次 / 无 |

三题各点一次。每个会话恰好有一条用户消息和一个成功的运行，模型为 `deepseek-flash`。7 条引用都通过来源哈希校验，高亮文字与原文对应行相同。回答里没有 `{{cite` 字样，也没有回退到原文参考。刷新后问题、回答和引用数不变。首页「我的记录」显示 3。

第 3 题的第 10 个运行事件是「答复校验与修正」，状态为失败，详情为 `code=INVALID_CITATION;attempt=1;repair=requested;answerPersisted=false`；修正后的回答通过校验并交付。这题两次 `KnowledgeTool` 的返回里都有 `{{cite:…}}` 字样。被拒的草稿没有保存，无法证实是照抄，但与第 22.6 节对 `acceptance-4` 的推测一致。

### 24.4 发现的问题（本次都没改）

- 首页仍写「已挂载：v10 项目资料（3 篇 / 40 片段）、高频技术整理（10 篇 / 100 题）」，线上已是 v11。
- 首页「检索评测对照」表仍把「正文窗口分块」标为「（当前）」，而公开链路 12-10 起已是混合检索加重排。
- 第 4 条精选「HashMap 什么时候树化」的回答开头 `**结论：不一定。**` 的星号原样显示。
- 资料库文档列表每篇显示的「已完成 N / N 个片段」是该篇导入完成时整个库的片段数（新项目库 12、35、48，学习库 11～110），不是该篇自己的片段数。
- 第 2 题的回答刚出现时，执行摘要显示「1 次工具调用」，实际是 3 次（两次 `KnowledgeTool`、一次 `sourceAnswer`）；重新打开会话后显示 3 次。
- 源码视图不换行。手机上长行要在源码框里横向滑动才能读完，内容没有丢失。
- 三题回答的汉字数分别为 756、466、868，超过[访客体验验收标准](../visitor-experience/acceptance.md)里推荐问题约 200–350 个中文字符的默认目标。

### 24.5 没做或没验证的

- 没做备份恢复演练。
- 第 2 题摘要计数和第 3 题首次校验失败的原因没有查。
- 手机检查用的是 Chrome 的移动端模拟，没有在真机上看。
