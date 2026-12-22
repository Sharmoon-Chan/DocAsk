# 2026-12-22 原文引用示例校验修复

## 2026-12-23 混合检索回归与候选包验收

**结论：可推送功能分支供审查，不能据此切换生产。** 本轮在 `codex/citation-example` 上从 `66e0bf7` 开始，开工时工作区干净。只改回归测试和本记录，不改业务代码、生产配置或冻结资产。两组 HTTP 测试都由脚本决定检索和交付，只有第二组接入真实向量服务，不能当作真实对话模型自主检索通过。

### 回归和集成

[公开来源执行循环测试](../../../jchatmind/src/test/java/com/kama/jchatmind/agent/JChatMindSourceAnswerTest.java#L190) 增加 10 个执行项：同批 `OK / NO_MATCH / UNAVAILABLE` 全部 6 种排列、无命中与不可用两种次序、整批不可用且修正和兜底检索均失败、两次检索之间混入日期工具。核对模型上下文、调用与响应 ID、保存顺序、检索事件及错误分类、唯一用户答复和来源编号。整批不可用不得当成无命中成功交付。

| 口径 | 通过 | 失败 / 错误 | 跳过 |
| --- | ---: | ---: | ---: |
| 引用专项（包含在单测中） | 172 | 0 / 0 | 0 |
| 后端单测（73 份 XML，716 项） | 712 | 0 / 0 | 4 |
| PostgreSQL 集成首次执行（60 项） | 46 | 4 / 10 | 0 |
| PostgreSQL 集成原样重跑、收尾复测（8 份 XML） | 各 90 | 各 0 / 0 | 0 |

- 最初 3 项新增测试均因把 `sourceAnswer` 回执也计入检索批次而失败。改为单独断言回执名称和调用 ID，再逐条核对其余工具消息，3/3 通过，随后扩展到 10 项。4 项跳过来自 Windows 不可创建符号链接；Mockito、Byte Buddy、JVM 类共享、Git 换行提示为已知情况。
- 首次集成 10 个错误的底层异常均为 `java.net.BindException: Address already in use`。容器未重启，未确认端口持续耗尽，亦未证明另外 4 个断言失败均由此导致。未改系统网络配置。末轮真实向量服务处理 6 份合成文档，发布 17 个片段；检查 `exobrain_it_` 前缀临时库为 0。

### 隔离候选与 HTTP 回读

从 383 个跟踪文件复制到 Git 忽略的 `output/rc-citation-66e0bf7/`，含当前测试文件（Git blob `1a0f40e98ae46fd716b416cd53c4058fc7fdde1e`），不复制旧 target 或开发配置。JDK 21 离线构建通过。JAR 内 418 个应用条目（含 410 个 class）与隔离编译目录逐字节一致，含 149 个依赖 JAR。另核对 3 个关键 class 与本地测试编译目录一致、未带入开发配置。不要误用仓库原 target 旧包或基于 `a00fcd5` 的 F7 镜像。

| 本机文件（未提交） | 字节 | SHA-256 |
| --- | ---: | --- |
| `app.jar` | 63,076,687 | `5610aab2f2b1dc93031c49379eab4fe62955b21a92f72a46c3fc4aedb64c5c05` |
| `failover-spi.jar` | 23,417 | `1262cc628f1e24d242f92c127a9f541b7c9c67cc0f5aaac4a7ebb5471bb0b222` |
| `verify_guest.py`（增加真实向量模式后） | 26,457 | `1db5208c8344dc9da8ac9219bc0e6a08c0a3f6b4132a79e8858cbf3c8eeb3459` |

按[发布记录](release-rag-20261201.md#L545)提取 SPI，5 个 class 和服务声明的 CRC 与字节均匹配；仅挂载正确 SPI 时 `loader=null active=true`，未挂载、路径缺失均为 `CLASS_NOT_FOUND`。新包摘要与[历史完整记录](status.md#L579)一致；[F7 记录](13.md#L181)中仅 62 位的摘要不能作为旧包校验依据，本次未复核服务器原件。

在 `127.0.0.1` 启动候选包，使用一次性 PostgreSQL 库、基线及 10 个迁移。经管理 API 导入 2 库 3 份合成 Markdown，重启后由游客提交问题。检查运行状态、消息 ID、工具顺序、回读一致性、卡片与本轮真实命中、文档和原文行号。原题沿用用户问法，不是原线上语料。两组各 5/5 通过，均停止 JVM 并删除各自临时库。

| 每组场景 | 脚本对话次数 | 检索次数 | 卡片数 | 验收结果 |
| --- | ---: | ---: | ---: | --- |
| 能力归属原题 | 2 | 2 | 2 | 行内代码示例保留，真实编号可回读 |
| 跨库正序、反序 | 各 2 | 各 2 | 各 2 | 两序正文一致，卡片与原文对应 |
| 首答引用未选来源 | 3 | 2 | 1 | 仅已选证据进入修正，交付 partial |
| 连续两次错误短引 | 3 | 2 | 2 | 首答和修正各被拒一次，按预期仅回退一次，错误草稿未交付 |

每组 12 次脚本对话、10 次检索、9 张卡片。第一组使用模拟向量；第二组通过本地适配器请求 SiliconFlow `BAAI/bge-m3`，13 次向量请求成功（3 次入库和 10 次查询，可能计费）。应用、持久队列、检索和原文回读均走实际实现。两组都没有让真实大模型做工具选择或生成正文。

**过程与限制。** 首次 HTTP 可访问时管理员及模型目录可能尚未初始化（观察到 `0|f`），过早登录返回 401。脚本改为等待初始化完成。模型替身最初假定有 `Content-Length`，分块请求导致 `TypeError`，异常诊断还触发过 `UnboundLocalError`，已修正。一次跨库场景在 120 秒内仍为 RUNNING；改为持续消费 JVM 输出后在相同超时下通过，未独立证明根因。排查期间命令转义、输出分页、PowerShell 参数与工具调用错误均在复核时更正，不计作成功用例。

未配置验收对话模型的环境变量，未用其他服务密钥代替。下文 15 题正反序是真实对话模型配固定检索快照，与本次对照互补，不能合并视为全链路通过。D5 缺少 E77 的既有检索缺口仍保留。生产切换前需补真实对话模型驱动的候选 HTTP 原题和跨库验收，确认最终发布提交、镜像与恢复条件。未合并、推送、部署或访问生产。

### 复核命令

在仓库根目录执行；以下列出实际子命令，省略输出筛选和退出码转发。隔离目录、脚本与探针仅在本机留存，单独拉取分支不能直接复跑这两组 HTTP。集成仅针对本地 Docker 的 `127.0.0.1:15432`；真实向量模式和集成可能产生服务费用。

~~~powershell
git status; git branch --show-current; git log -1 --oneline
. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit
. .\scripts\load-env.ps1; $env:EXOBRAIN_IT_REQUIRE_DATABASE='true'
if ($env:EXOBRAIN_IT_JDBC_URL -notmatch '^jdbc:postgresql://(127[.]0[.]0[.]1|localhost):15432/[a-zA-Z_0-9]+$') {throw 'Unexpected database target'}
if (!$env:EXOBRAIN_EVAL_EMBEDDING_API_KEY) {throw 'Missing embedding configuration'}
$env:EXOBRAIN_REAL_EMBEDDING_BASE_URL='https://api.siliconflow.cn/v1'
$env:EXOBRAIN_REAL_EMBEDDING_API_KEY=$env:EXOBRAIN_EVAL_EMBEDDING_API_KEY
powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -PostgresIt -RequireDatabase
. .\scripts\load-env.ps1; $rc='output/rc-citation-66e0bf7'; Push-Location (Join-Path $rc 'jchatmind')
try {
    .\mvnw.cmd -o -Punit '-Dtest=GroundedAnswerAssemblerTest,JChatMindSourceAnswerTest,CitationRegistryTest,AnswerFormatGuardTest' test
    if ($LASTEXITCODE) {throw 'focused tests failed'}
    .\mvnw.cmd -o -Punit package
} finally { Pop-Location }
. .\scripts\load-env.ps1; & 'D:\Soft\Python\Anaconda5.3.0\python.exe' -B 'output/rc-citation-66e0bf7/verify_guest.py'
. .\scripts\load-env.ps1; & 'D:\Soft\Python\Anaconda5.3.0\python.exe' -B 'output/rc-citation-66e0bf7/verify_guest.py' --real-vector
~~~

## 恢复首答证据覆盖并稳定同批查询顺序

分支 `codex/citation-example`，开工时 `git status` 显示工作区干净，`git branch --show-current` 和 `git log -1 --oneline` 确认起点为 `b777cdb Restore full retrieval context for first answers`。下文的旧版实测指 `4ff12d4` 首答裁剪版。此次在 b777cdb 的完整上下文基础上补齐同批排序、修正限制和正反序验证。

### 计划与实现

1. 固定原 15 题、32 组查询、96 条命中和 39 个目标行，检查证据从检索到首答的传递。复用同一快照，避免重新检索引入变量。
2. 首答保留完整检索结果。对于公开来源回答的同批多次 KnowledgeTool，先按调用 ID 配对请求与响应，按工具参数字符串排序，参数相同时以响应内容打破并列。只调整提供给模型的历史及引用登记顺序，保留组内排名、每个引用 ID、原始保存记录及工具事件的执行顺序。单工具、混合工具和无法配对的记录沿用原流程。
3. 恢复来源错配时的修正限制。b777cdb 曾把修正候选扩大到全部授权命中。该做法会重新引入未选 ID，也无法补上检索缺失的 E77。本轮仅允许首次已核验来源的子集，禁止换源、伪造短引及额外工具。证据不足仍可明确声明。
4. 回归测试交换跨库同名手册的查询顺序及调用 ID，检查编号、原文、请求与响应配对、实际保存顺序。另测三组查询的全部 6 种排列、重复命中与第三名证据，同时覆盖检索过但未选的来源和伪造 ID。相对 b777cdb 共增加 8 个单测执行项。

### 真实模型与顺序复验

| 口径 | 4ff12d4 正序（历史） | 本轮正序 | 本轮反序 |
| --- | ---: | ---: | ---: |
| 原始检索命中目标 | 38/39 | 38/39 | 38/39 |
| 首答可见目标 | 35/39 | 38/39 | 38/39 |
| 全部必需证据可见 | 11/15 | 14/15 | 14/15 |
| 最终卡片覆盖目标 | 37/39 | 38/39 | 38/39 |
| 首答协议通过 | 11/15 | 12/15 | 13/15 |
| 修正后交付 / 尝试修正 | 2/4 | 3/3 | 2/2 |
| 原文回退 | 2 | 0 | 0 |
| 人工核对答全 | 13/15 | 14/15 | 14/15 |
| 对话请求 | 19 | 18 | 17 |
| 服务商返回 tokens | 77,306 | 88,975 | 85,301 |
| 平均每题耗时（秒） | 2.23 | 2.37 | 2.13 |

正反序都完整保留了原始返回中的 96 条命中。先前 6/15 题会随查询组顺序改变可见目标，本轮降至 0/15。两轮逐题核对了首答有序 ID、消息和工具定义的 SHA-256，15 对全部一致。原次序与反转次序共 30 个会话，35 次有效请求，174,276 tokens，可能产生费用。固定 ID 和查询仅用于控制变量。模型输出仍有波动，M5 仅正序发生修正，D1 的补充出处和 D4 的卡片排列存在差异。两次来源顺序不同的 D4 均按实际来源编号正确关联。

单文档、跨文档、跨库的首答可见证据分别为 12/12、12/13、14/14。原先首答遗漏的 M4 传输槽、K3 南区正常发车、K5 南区退货凭证均恢复。D5 缺少[旧轮工具结果隔离的原文](../../public-demo/v11-2026-12-10/02_engineering_cases.md#L77)。两次模型都用迟到写回保护解释旧工具处理，虽标记为 full，按未答全计。覆盖结果限定在这些固定命中及本轮用例。保留完整上下文增加了首答输入用量。

| 题号 | 首答可见 / 所需（两序相同） | 正序 / 反序 | 毫秒（正 / 反） | 逐题事实核对 |
| --- | ---: | --- | ---: | --- |
| M1 | 2/2 | 首答 / 首答 | 2147 / 2178 | 身份、会话、幂等键；20 秒与约 22.1 秒。 |
| M2 | 2/2 | 首答 / 首答 | 2862 / 3137 | 事务起始时间与实时钟；独立心跳、续租连接及短事务。 |
| M3 | 3/3 | 首答 / 首答 | 1756 / 1895 | partial、私有库和他人会话限制、7.2～7.9 秒。 |
| M4 | 3/3 | 首答 / 首答 | 2380 / 2191 | 旧轮丢弃工具结果、排队中变更拒绝、4 个执行槽且无等待队列。 |
| M5 | 2/2 | 修正 / 首答 | 5413 / 2293 | 上游循环和工具、持久化队列与权限复核均有出处。 |
| D1 | 2/2 | 首答 / 首答 | 2209 / 2363 | 7.2～7.9 秒及 0.650、0.875；补充引用位置不同。 |
| D2 | 2/2 | 首答 / 首答 | 2074 / 1986 | 保留日期并继续检索；丢弃未完成旧轮的工具结果。 |
| D3 | 3/3 | 首答 / 首答 | 2044 / 2166 | 640/80、k=60 和 first + 1。 |
| D4 | 3/3 | 首答 / 首答 | 2007 / 1743 | 4 个工具、120 秒、并非全部账号装配；来源顺序有差异。 |
| D5 | 2/3 | 修正 / 修正 | 3918 / 4113 | 仅答对 20 步和 20 秒。旧工具结果隔离被误答为迟到写回保护，缺 E77。 |
| K1 | 2/2 | 首答 / 首答 | 1121 / 1227 | 11 天白色验收单、19 天蓝色签收单。 |
| K2 | 3/3 | 首答 / 首答 | 1190 / 1285 | 4600 元、7200 元和北区 36 小时。 |
| K3 | 3/3 | 修正 / 修正 | 2657 / 2821 | 北区 17:20、南区 16:40、南区暴雨 14:35。 |
| K4 | 3/3 | 首答 / 首答 | 1914 / 1204 | 36 小时、54 小时、120 秒。 |
| K5 | 3/3 | 首答 / 首答 | 1792 / 1367 | 白色验收单、蓝色签收单及南区 7200 元。 |

### 证据与复现

使用上轮公开 v11 和两区合成手册的快照，校验 SHA-256 为 `278CF16E1FDAF620F530CC0793E38C8D6DA63FC7D54BC69017A912E775FBBC71`。仅反转组顺序，查询与对应调用 ID 一起移动。使用 DeepSeek 的 `deepseek-flash`，采样温度 0.2，最多 4096 tokens，关闭思考。固定检索和工具调用由本地适配器提供，首答请求使用运行时排好序的工具请求和结果，交付和一次修正由真实模型完成，保存使用测试替身。适配器仅接受单个 sourceAnswer，未验证自主补检或线上 HTTP 流程。线上应用与生产数据库均未访问。

本地压缩包 `output/coverage-order-b777cdb-recheck.zip`（Git 忽略）包含 15 题 CSV 对照表、快照、真实回答、两份离线输入验证记录和 RunAudit.java。SHA-256 为 `23F8EF26B94CC34109F74E0B140B6A2600CD148799119AD1061F3EE37C498BE2`。解压后已按 README 重新编译并核对 4 份记录，每份 15 个唯一题号。适配器检查载入路径及文件独占，按固定 15 题执行。候选 JChatMind.java Git blob 为 `86450a0f1c24bfbf53e44c2fdbc01b0b1ea02f48`，独立编译 class SHA-256 为 `ACF6BC4506C2F9D22C6B4ABDED4D6717FC8D35FDC5EFAA05F11C9C9B2397FCB7`。

在仓库根执行。下列模型复核命令使用包内 README 说明的目录和类路径，真实请求通过进程环境传入密钥。每轮分别执行，输出过滤仅保留诊断和状态行。

~~~powershell
. .\scripts\load-env.ps1;
javac -parameters -proc:full -encoding UTF-8 -cp $testPath -d "$trialRoot/classes" jchatmind/src/main/java/com/kama/jchatmind/agent/JChatMind.java "$trialRoot/RunAudit.java"
if($LASTEXITCODE){exit $LASTEXITCODE}
Get-FileHash -LiteralPath "$trialRoot/classes/com/kama/jchatmind/agent/JChatMind.class", "$trialRoot/input/retrieved.json" | Select-Object -ExpandProperty Hash
java '-Dfile.encoding=UTF-8' -cp "$trialRoot/classes;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot candidate dry
java '-Dfile.encoding=UTF-8' -cp "$trialRoot/classes;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot candidate reverse-dry
java '-Dfile.encoding=UTF-8' -cp "$trialRoot/classes;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot candidate live
java '-Dfile.encoding=UTF-8' -cp "$trialRoot/classes;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot candidate reverse-live
~~~

### 本地测试

~~~powershell
. .\scripts\load-env.ps1; Push-Location jchatmind
try {
    .\mvnw.cmd -o -Punit '-Dtest=GroundedAnswerAssemblerTest,JChatMindSourceAnswerTest,CitationRegistryTest,AnswerFormatGuardTest' test 2>&1 | Select-String '^\[ERROR\]|^\[WARNING\]|Tests run:|BUILD ' | ForEach-Object {$_.Line}
    $testExit=$LASTEXITCODE
} finally {Pop-Location}
exit $testExit
~~~

~~~powershell
. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit 2>&1 | Select-String '^\[WARNING\]|^\[ERROR\]|^WARNING:|VM warning|BUILD |^\[INFO\] Tests run:.*(GroundedAnswerAssemblerTest|JChatMindSourceAnswerTest|CitationRegistryTest|AnswerFormatGuardTest)|^PASS |^exit:' | ForEach-Object {$_.Line}
exit $LASTEXITCODE
~~~

~~~powershell
. .\scripts\load-env.ps1; $env:EXOBRAIN_IT_REQUIRE_DATABASE='true'
$env:EXOBRAIN_REAL_EMBEDDING_BASE_URL='https://api.siliconflow.cn/v1'
$env:EXOBRAIN_REAL_EMBEDDING_API_KEY=$env:EXOBRAIN_EVAL_EMBEDDING_API_KEY
if ($env:EXOBRAIN_IT_JDBC_URL -notmatch '^jdbc:postgresql://(127[.]0[.]0[.]1|localhost):15432/[a-zA-Z_0-9]+$') {throw 'Unexpected database target'}
if (!$env:EXOBRAIN_REAL_EMBEDDING_API_KEY) {throw 'Missing embedding configuration'}
powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -PostgresIt -RequireDatabase 2>&1 | Select-String 'Tests run:|BUILD |^\[ERROR\]|^\[WARNING\]|WARNING:|VM warning|cleanup warning|^\[INFO\] Running|real embedding published|^PASS |^exit:' | ForEach-Object {$_.Line}
exit $LASTEXITCODE
~~~

~~~text
[INFO] Tests run: 162, Failures: 0, Errors: 0, Skipped: 0
[WARNING] Tests run: 706, Failures: 0, Errors: 0, Skipped: 4
PASS  backend unit profile (-Punit)
[INFO] Tests run: 90, Failures: 0, Errors: 0, Skipped: 0
PASS  real PostgreSQL integration (-Ppostgres-it)
~~~

三次构建均为 BUILD SUCCESS。定向 162 项属于全量单测，合计通过 702 项。已核对 4 项 Windows 符号链接跳过。仍有 Mockito、Byte Buddy 动态加载、类共享和 Git 换行提示。集成测试包含真实向量服务对 6 份合成文档生成的 17 个片段，测试结束后本机 exobrain_it_ 库剩余 0 个。

### 过程记录

此前尝试中，旧裁剪断言及换源用例分别出现一次定向失败。旧脚本曾匹配 0 题、误读历史 JSONL，另遇到错误的类判定、JDK 版本、命令转义、缺失进程密钥导致的 401，以及自动审批策略拦截临时文件清理。早期正反序输出属于中间实现，独立保留，排除在上表之外。上一阶段同时启动过单元和集成检查，最终复核按定向、全量单测和集成依次完成。此次重建使用新目录、原快照哈希、独立文件和逐题校验。首次源码补丁上下文失配，按实际代码重新应用成功。

## 15 题配对覆盖率测试（d95ff2c 与 4ff12d4）

**原始检索命中 38/39 个证据点。首答可见的证据从 38/39 降至 35/39。** 按必需证据全部可见计，从 14/15 题降至 11/15 题。两版都在 11/15 题首次生成符合协议的答案。新版通过一次修正补回了 M4、K5 的缺口，K3 最终仍缺南区标准发车时刻。D5 的旧工具处理证据在检索阶段就缺失。

### 试验设计

- 在 `codex/citation-example` 的 `4ff12d4` 干净工作区执行。以 `d95ff2c` 为基线，两版生产代码差异仅在 JChatMind.java。将旧类编译到独立目录，运行时确认基线不含 answerMessages，优化版含有该方法。
- 检索前写定 15 题、32 个子查询和 39 个目标行。测试材料为一个含 3 篇 v11 问档公开资料的项目库（48 片），以及北、南两区各一个独立库（各 6 片）。两份合成手册同名，地区与规则数值不同。每组 5 题，每题 2 或 3 次同批检索。M 组的目标证据在同一文档，D 组分布在不同文档，K 组分布在 2 或 3 个库。
- 使用本机 exobrain-dev-pg 临时数据库、项目分块和索引服务。真实 SiliconFlow BAAI/bge-m3、PostgreSQL 关键词融合、BAAI/bge-reranker-v2-m3。32 次检索全部为 OK，关键词和重排均为 APPLIED，每次取前三条。结束后本机 exobrain_it_ 隔离库残留为 0。
- 每题同一份真实检索返回分别交给两个版本。子查询、调用顺序及库由试验指定。真实 deepseek-flash 负责回答和一次修正，温度 0.2、关闭思考、最大 4096 tokens。沿用既有 sourceAnswer 提示、工具定义与本地执行循环，观察首答模型实际收到的工具响应。适配器只接受单次 sourceAnswer，其他响应归为 MISSING_DELIVERY，未实测自主补检。保存使用测试替身。未访问生产应用或生产库。
- 目标行落在对应文档的片段行号范围内即计命中；同一片段可以覆盖多个目标。卡片指标包括原文回退卡片。人工复核以各子问是否由证据支持并正确回答为准，接受等价出处，原文回退不计作完整回答。每题每版本各一次，结果只描述这批样本。

### 主对照

| 范围 | 原始命中 | 首答可见 旧→新 | 首次通过 旧→新 | 回退 旧→新 | 人工核对答全 旧→新 |
| --- | ---: | ---: | ---: | ---: | ---: |
| 单文档多问 | 12/12 | 12→11 | 4→4 | 0→0 | 5→5 |
| 跨文档 | 12/13 | 12→12 | 3→4 | 0→1 | 4→4 |
| 跨知识库 | 14/14 | 14→12 | 4→3 | 0→1 | 5→4 |
| 合计 | 38/39 | 38→35 | 11→11 | 0→2 | 14→13 |

按 39 个目标行计算，首答证据覆盖率从 97.4% 降至 89.7%，下降 7.7 个百分点。两版最终卡片均覆盖 37/39，但遗漏对象不同，且回退卡片也会计入。基线 D1 的 E97 和 E85 支持相同的 Hit@1 数值；D5 在基线虽声明 full，却将历史工具处理误答为迟到写回与超时。优化版 D5、K3 均在缺失有效交付后修正时出现 UNSELECTED_CITATION 并回退。只有 K3 同时存在首答裁剪丢失和最终答全退化。

主对照每版各 19 次对话请求。旧版合计 91,981 tokens，平均每题 2.81 秒；新版 77,306 tokens，平均每题 2.23 秒。计时自本地运行开始至唯一最终消息保存，检索快照预先计算。含追加反序的 6 次会话，共 36 次真实对话试验、47 次接口请求、205,876 tokens，另有向量与重排调用，可能产生费用。

### 逐题判定

P、E、C 分别表示[产品导览](../../public-demo/v11-2026-12-10/01_product_guide.md)、[工程案例](../../public-demo/v11-2026-12-10/02_engineering_cases.md)和[能力归属](../../public-demo/v11-2026-12-10/03_contribution_map.md)，N、S 表示北区和南区合成手册，数字为行号。表中首答新增遗漏只统计检索已命中、被新版筛掉的目标。

| 题号 | 问题 | 目标 | 检索缺失 | 首答新增遗漏 | 交付 旧→新 | 人工核对 |
| --- | --- | --- | --- | --- | --- | --- |
| M1 | 问档工程案例中，重复提交由哪三个字段识别？同机双实例强杀演练中租约临时压到几秒、多久标为中断？ | E7、E29 | — | — | 首次→首次 | 两版均给出身份、会话、幂等键和演练的 20 秒、约 22.1 秒。 |
| M2 | 按工程案例，写回租约判断为什么用 clock_timestamp()？线程等行锁时心跳如何避免一起卡住？ | E19、E35 | — | — | 首次→首次 | 两版均说明事务时间固定、独立心跳连接及短事务。 |
| M3 | 按产品导览，部分覆盖用哪个标志？游客不能访问哪些资料？公开体验的线上三题冒烟耗时范围是多少？ | P31、P59、P70 | — | — | 首次→首次 | 两版均覆盖 partial、私有资料范围和 7.2～7.9 秒。 |
| M4 | 按工程案例，失败的旧提问和旧工具结果如何进入新一轮？排队中变更助手配置怎么办？模型调用的传输槽和等待队列是多少？ | E77、E43、E129 | — | E129 | 首次→修正 | 新版首次缺 E129，修正时恢复了 4 个传输槽、无等待队列。 |
| M5 | 问档能力归属里，上游继承了哪些能力，本仓库增加了哪些执行和权限能力？请分开摘录原文。 | C13、C17 | — | — | 修正→首次 | 旧版修正后才通过，新版首次交付继承和新增两部分。 |
| D1 | 分别引用产品导览和工程案例，说明公开体验三道冒烟题的整轮耗时范围，以及旧版 40 道有答案题的两种 Hit@1 数值。 | P70、E85 | — | — | 修正→首次 | 旧版 E97 同样支持 E85 的数值 65% 和 87.5%，人工判覆盖。 |
| D2 | 产品导览怎样处理同时询问当前日期和知识点的请求？工程案例怎样处理失败旧轮的工具结果？请分开标注。 | P43、E77 | — | — | 首次→首次 | 两版均说明日期与知识检索并行需求及旧轮工具结果丢弃。 |
| D3 | 对照能力归属和工程案例，列出正文切块的目标和重叠预算、RRF 的 k 值，以及卡在单个 atom 时下一块起点的修复公式。 | C68、C70、E147 | — | — | 首次→首次 | 两版均给出 640/80、k=60、起点未前进时 first + 1。 |
| D4 | 请逐份列出产品导览的公开工具清单、工程案例的默认租约秒数，以及能力归属中 sourceAnswer 是否装配到所有账号工具。 | P58、E29、C33 | — | — | 首次→首次 | 两版均引用三篇文档，清单、租约 120 秒及账号侧装配范围正确。 |
| D5 | 按产品导览和工程案例回答，排队步骤上限是多少，如何避免旧工具结果被继续用作证据，模型重试等待上限是多少秒？ | P51、E77、E123 | E77 | — | 修正→回退 | 两版均缺 E77。旧版把迟到写回当作旧工具隔离，答全 2/3；新版回退。 |
| K1 | 分别列出北区和南区手册中普通退货的天数及所需凭证。 | N3、S3 | — | — | 首次→首次 | 两版均区分 11 天白色验收单与 19 天蓝色签收单。 |
| K2 | 北区和南区采购手册的一级审批最高金额各是多少？北区紧急采购的补单期限呢？ | N6、N9、S6 | — | — | 首次→首次 | 两版均给出 4600 元、7200 元和北区 36 小时。 |
| K3 | 对照南北两区的配送手册，标准件最晚发车时刻分别是多少？南区暴雨时临时改到几点？ | N12、S12、S15 | — | S12 | 修正→回退 | 新版丢 S12，回退卡片缺南区 16:40，旧版三项齐全。 |
| K4 | 分别说明北区紧急采购补单时限、南区紧急采购补单时限和问档工程案例的默认运行租约时长，写明单位。 | N9、S9、E29 | — | — | 首次→首次 | 两版均给出 36 小时、54 小时和 120 秒。 |
| K5 | 请比较北区和南区的退货凭证，并补充南区一级审批最高金额。按地区分开列出。 | N3、S3、S6 | — | S3 | 首次→修正 | 新版首次缺 S3，修正后补回南区蓝色签收单。 |

### 顺序敏感性

保持各组内排名、正文和 ID 固定，只反转查询组的先后。对 15 题离线重放后，6 题可见目标变化，另用真实模型复验这 6 题。

| 题号 | 原序遗漏 | 反序遗漏 | 反序交付 |
| --- | --- | --- | --- |
| M3 | — | P59 游客权限 | 修正通过 |
| M4 | E129 传输槽及队列 | — | 首次通过 |
| M5 | — | C13 上游继承 | 回退 |
| K2 | — | N9 北区补单期限 | 修正通过 |
| K3 | S12 南区标准发车 | — | 首次通过 |
| K5 | S3 南区退货凭证 | — | 首次通过 |

反序总覆盖仍为 35/39。K3 原序中，第三个名额给了 N15 北区暴雨发车时间，遗漏了同为第二名的 S12 南区标准时间 16:40。反序后答出了所问的北区 17:20、南区 16:40 和南区暴雨 14:35，但表格还称北区手册未记载暴雨预案，实际上 N15 有记录。M5 两个第三名在章节多样性上并列，反序后历史验证 C58 挤掉继承段 C7–13。

代码位于 [JChatMind.answerMessages](../../../jchatmind/src/main/java/com/kama/jchatmind/agent/JChatMind.java#L998)。两次查询各保留一条后，第三个位置优先新章节，并列时沿用排名和查询顺序。下一步应对并列候选比较尚未覆盖的子问、地区和例外条件，保留跨库最低覆盖，并用两种顺序复验上述 6 题。此次仅作评估。

### 本地证据与复核

本地归档 `output/coverage-d95ff2c-4ff12d4.zip`，由 Git 忽略。含原始问题与查询、合成文档、检索快照、36 条逐题回复和卡片、CSV、两个 Java 适配器及离线复核说明。压缩包 SHA-256 为 `7A660A4AD2D184A2E94F5E50C1815D3B1C7EC7B881192E56F4B5B32D446FEE81`。从压缩包重新编译两版并离线重放旧版、新版、新版反序共 45 条输入记录，命中位置、首答位置和可见目标比对差异为 0。

复核命令见包内 README.md。正式运行使用以下参数，当前目录为仓库根，$trialRoot 指向独立试验目录，$testPath 为 Surefire 测试类路径，密钥仅在调用进程内提供。

~~~powershell
. .\scripts\load-env.ps1; $env:EXOBRAIN_IT_REQUIRE_DATABASE='true'
java "-Dfile.encoding=UTF-8" -cp "$trialRoot;$testPath" com.kama.jchatmind.integration.BuildSet $trialRoot live
java "-Dfile.encoding=UTF-8" -cp "$trialRoot/before;$trialRoot;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot before live 'M[1-5]'
java "-Dfile.encoding=UTF-8" -cp "$trialRoot;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot after live 'M[1-5]'
java "-Dfile.encoding=UTF-8" -cp "$trialRoot;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot after live 'D[1-5]'
java "-Dfile.encoding=UTF-8" -cp "$trialRoot/before;$trialRoot;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot before live 'D[1-5]'
java "-Dfile.encoding=UTF-8" -cp "$trialRoot/before;$trialRoot;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot before live 'K[1-5]'
java "-Dfile.encoding=UTF-8" -cp "$trialRoot;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot after live 'K[1-5]'
java "-Dfile.encoding=UTF-8" -cp "$trialRoot;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot after reverse-dry '[MDK][1-5]'
java "-Dfile.encoding=UTF-8" -cp "$trialRoot;$testPath" com.kama.jchatmind.integration.RunAudit $trialRoot after reverse-live 'M[345]|K[235]'
~~~

准备期间，文件通配符搜索改用 rg 的 -g 选项。初次离线筛选未匹配题号，随后显式指定题号范围。临时适配器最初缺少参数名，工具解析失败；带 -parameters 重编译后两版均完成 15 题预检。上述准备过程未计入对话结果。此次未重跑常规单元测试及全量集成套件。

## 首次回答的证据选择与集成复测

本轮从 `codex/citation-example` 的 `d95ff2c` 开始，开工时工作区干净。原题固定检索复测共启动 8 次，7 次首答通过，另 1 次验收脚本中断。已完成的 7 次平均耗时 4.28 秒。上轮同题 5 次均需要修正，平均耗时 7.01 秒。两轮为不同时间的小样本，耗时包括模型请求，不能外推到总体流量。

### 实施范围

- 首轮有 2 或 3 次同批知识检索且已授权候选超过 3 条时，按每次查询的排名选择首个尚未选中的片段。按知识库和片段 ID 去重。剩余位置优先给其他章节，同等条件按排名、检索顺序取舍。章节按知识库、文档和非空标题路径区分。
- 只修改首答请求中的工具消息副本。原始命中、排名、完整引用 ID、服务端登记和持久化记录保留。若无法给每个查询选出独立证据，则保留原始上下文。单次查询、混合工具、补检和修正继续沿用已有流程。
- 选择依据是排名和章节覆盖。低排名的同章片段可能含有必要信息。模型可以补检，另有按已选证据重写的机会。测试验证了补检时能看见原来的 6 条命中和新增证据。此次未对其他题型进行召回评估。

### 原题与真实模型

沿用下节的原题、C 组命中、模型和调用参数。本地 JShell 适配器从 Spring AI Prompt 的实际工具响应中读取命中，沿用上轮首答系统提示和工具定义。调用 DeepSeek 生成答案，模拟检索与保存。每次自动选中片段 0、1、2，保留第一组第 1、3 名和第二组第 1 名的原 ID。前 6 次使用上一轮的固定 UUID，后 2 次分别生成新 UUID。

| 轮次 | 请求毫秒 | 完整会话毫秒 | tokens | 结果 |
| --- | ---: | ---: | ---: | --- |
| 1 | 3819 | 4082 | 4314 | 首答通过 |
| 2 | 3290 | 3328 | 4287 | 首答通过 |
| 3 | 646 | — | 3306 | 返回的单个工具调用未匹配 sourceAnswer，脚本进入普通修正路径后中断 |
| 4 | 3675 | 3941 | 4332 | 首答通过 |
| 5 | 3584 | 3625 | 4375 | 首答通过 |
| 6 | 6386 | 6424 | 4347 | 首答通过 |
| 7 | 3926 | 4167 | 4417 | 新 UUID，首答通过 |
| 8 | 4183 | 4415 | 4452 | 新 UUID，首答通过 |

7 次首答均无越出所选列表的 ID，仅保存一条答复，3 张卡片均有可见编号，包含上游继承、新增能力、手动 Agent 循环、持久化队列及固定代码示例。第 3 次的临时适配器只识别受限重写的消息结构，无法判定该会话的最终交付结果。补上普通修正的消息处理后继续第 4 次，保留第 3 次中断记录。

另做了两组仅在临时请求中生效的探索。调整字段顺序的 2 次仍各有 2 个未选标记，均经重写通过。位置标记实验的 2 次能完成格式映射，但存在把其他片段内容标到已选编号的风险。最终代码沿用完整 ID 协议。探索与复测共调用 14 次真实对话接口，返回用量合计 64,248 tokens，可能产生费用。

### 检查记录

定向用例、全量单测及 PostgreSQL 集成命令如下。实际顺序为定向、集成、全量单测。

~~~powershell
. .\scripts\load-env.ps1; Push-Location jchatmind
try {
    .\mvnw.cmd -o -Punit '-Dtest=GroundedAnswerAssemblerTest,JChatMindSourceAnswerTest,CitationRegistryTest,AnswerFormatGuardTest' test 2>&1 | Select-String '^\[ERROR\]|^\[WARNING\]|^WARNING:|VM warning|Tests run:|BUILD ' | ForEach-Object { $_.Line }
    $testExit=$LASTEXITCODE
} finally { Pop-Location }
exit $testExit
~~~

~~~powershell
. .\scripts\load-env.ps1; $env:EXOBRAIN_IT_REQUIRE_DATABASE='true'
$env:EXOBRAIN_REAL_EMBEDDING_BASE_URL='https://api.siliconflow.cn/v1'
$env:EXOBRAIN_REAL_EMBEDDING_API_KEY=$env:EXOBRAIN_EVAL_EMBEDDING_API_KEY
if ($env:EXOBRAIN_IT_JDBC_URL -notmatch '^jdbc:postgresql://(127[.]0[.]0[.]1|localhost):15432/[a-zA-Z_0-9]+$') {throw 'Unexpected database target'}
if (!$env:EXOBRAIN_REAL_EMBEDDING_API_KEY) {throw 'Missing embedding configuration'}
powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -PostgresIt -RequireDatabase 2>&1 | Select-String 'Tests run:|BUILD |^\[ERROR\]|^\[WARNING\]|WARNING:|VM warning|cleanup warning|^\[INFO\] Running|real embedding published|^PASS |^exit:' | ForEach-Object {$_.Line}
exit $LASTEXITCODE
~~~

~~~powershell
. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit 2>&1 | Select-String '^\[WARNING\]|^\[ERROR\]|^WARNING:|VM warning|BUILD |^\[INFO\] Tests run:.*(GroundedAnswerAssemblerTest|JChatMindSourceAnswerTest|CitationRegistryTest|AnswerFormatGuardTest)|^PASS |^exit:' | ForEach-Object {$_.Line}
exit $LASTEXITCODE
~~~

~~~text
[INFO] Tests run: 154, Failures: 0, Errors: 0, Skipped: 0
[INFO] Tests run: 90, Failures: 0, Errors: 0, Skipped: 0
PASS  real PostgreSQL integration (-Ppostgres-it)
[WARNING] Tests run: 698, Failures: 0, Errors: 0, Skipped: 4
PASS  backend unit profile (-Punit)
~~~

三次构建均为 BUILD SUCCESS。全量单测 694 项通过，4 项为 Windows 符号链接限制，已核对 XML。集成测试 8 个类共 90 项通过，含真实 SiliconFlow 向量调用，6 份合成文档共 17 个片段，结束时本地 exobrain_it_ 隔离库残留 0 个。提示包括既有的 Mockito 自加载、Byte Buddy 动态加载、类共享及 Git 换行转换。查找工具源码时误用了 KnowledgeTool.java，实际文件为 KnowledgeTools.java。差异空白检查通过。未连接生产服务或生产数据库。

## 正文引用超出已选来源时的受限重写

本轮从 `codex/citation-example` 的 `0d0b33d` 开始，开工时工作区干净。沿用分支上已有的 13-F7 候选镜像准备记录。工作范围为本地来源答复流程、单测和本文。

### 实施计划与结果

1. 保留完整检索供首次回答选择证据。装配器先校验候选来源登记、权限与短引。正文标记指向本轮另一个已授权但未选中的命中时，记录 `UNSELECTED_CITATION`，事件只含受控错误码和修正状态。
2. 复用一次交付修正预算。仅从已校验的 `sources` 取得 ID，按登记顺序从服务端读取相应原文。使用系统提示、原始问题和已选证据 JSON 重新生成。排除被拒草稿和历次检索记录，工具只提供 `sourceAnswer`。
3. 服务端检查修正响应。拒绝换源、混用工具、重做检索及用无关通知结束。允许仅引用已选来源的子集、标明部分覆盖或按原协议声明资料不足。再次校验授权、逐片段短引、覆盖要求及 Markdown 可见性。修正仍无效时按原流程回退，直接交付成功的会话不增加模型请求。
4. 用双检索回归测试、完整后端单测和下述 5 次真实模型试验核对。此次仅针对已登记、已授权却未选中的来源。伪造 ID、标记语法错误及短引错误沿用原有校验路径。

### 原题真实模型复测

复用下文 C 组检索顺序 `0,3,1 / 2,3,7`，相同问题及 v11 分块、固定两组 UUID、`deepseek-flash`、温度 0.2、最多 4096 tokens、关闭思考。每轮新建会话。通过 JDK 21 JShell 临时适配本地 ChatModel，检索和保存使用测试替身。首答使用此前测试的系统协议、工具历史和 `sourceAnswer` 定义，修正请求直接取本次代码经 Spring AI ChatClient 构建的消息和工具。两个回答阶段均实际请求 DeepSeek。模型名沿用上次已验证的可用名称，开发配置文件保持原值。

| 会话 | 首答未选标记数 | 首答 / 修正耗时（毫秒） | 修正未选标记数 | 总耗时（毫秒） | 首答 / 修正 tokens |
| --- | ---: | ---: | ---: | ---: | ---: |
| 1 | 3 | 4057 / 2692 | 0 | 6998 | 5515 / 3666 |
| 2 | 2 | 4497 / 2681 | 0 | 7222 | 5649 / 3618 |
| 3 | 2 | 4039 / 2532 | 0 | 6819 | 5542 / 3617 |
| 4 | 2 | 3686 / 3568 | 0 | 7293 | 5545 / 3911 |
| 5 | 1 | 3581 / 3087 | 0 | 6705 | 5463 / 3813 |

10 次请求均为 HTTP 200，用量合计 46,339 tokens，可能产生接口费用。首答 0/5 通过，修正 5/5 通过，回退 0/5。平均总耗时 7007.4 毫秒。修正时逐次检查原题、工具数量和 6 个候选 ID 的可见范围。结果均只保存一条正式答案，编号和卡片对应 0、1、2，保留固定示例、上游继承与本仓库新增两部分，正文含“手动 Agent 循环”和“持久化队列”。本轮验证来源绑定和关键内容，未逐句判定全文语义。这里采用固定命中和真实回答，结果限于该题及该检索组合。生产应用、数据库和部署配置均未访问。未重跑 PostgreSQL 集成，先前 90 项通过的记录属于早前版本。

### 回归验证

新增 13 个来源答复测试用例。覆盖同批重复命中、修正请求隔离、来源越界、工具调用、重复错配、隐藏引用、伪造锚点、普通错误修正、部分覆盖、资料不足、撤权、取消和租约失效。定向运行先覆盖 9 个新增用例，随后 4 个随全量运行验证。

~~~powershell
. .\scripts\load-env.ps1; Push-Location jchatmind
try {
    .\mvnw.cmd -o -Punit '-Dtest=GroundedAnswerAssemblerTest,JChatMindSourceAnswerTest,CitationRegistryTest,AnswerFormatGuardTest' test 2>&1 | Select-String '^\[ERROR\]|^\[WARNING\]|^WARNING:|VM warning|Tests run:|BUILD ' | ForEach-Object { $_.Line }
    $testExit=$LASTEXITCODE
} finally { Pop-Location }
exit $testExit
~~~

~~~powershell
. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit 2>&1 | Select-String '^\[WARNING\]|^\[ERROR\]|^WARNING:|VM warning|BUILD |^\[INFO\] Tests run:.*(GroundedAnswerAssemblerTest|JChatMindSourceAnswerTest|CitationRegistryTest|AnswerFormatGuardTest)|^PASS |^exit:' | ForEach-Object {$_.Line}
exit $LASTEXITCODE
~~~

~~~text
[INFO] Tests run: 147, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[WARNING] Tests run: 695, Failures: 0, Errors: 0, Skipped: 4
[INFO] BUILD SUCCESS
PASS  backend unit profile (-Punit)
exit: 0 failing step(s) of 1
~~~

全量 691 项通过。来源回答流程 97 项、装配器 31 项、引用登记 11 项、格式守卫 12 项全部通过。已核对 XML，跳过项仍是下文所列 4 个符号链接用例。Mockito、Byte Buddy 动态加载及类共享提示与基线一致。Git 提示工作区 LF 将转换为 CRLF，差异空白检查通过。

以下保留修复前的基线、原题和逐轮记录。

## 优化记录与真实对话模型验收

原题为“请检索问档的能力归属资料，展示区分上游继承与本仓库新增能力的原文。”历史运行连续两次返回 `INVALID_CITATION` 后展示原文参考。被拒草稿未保存，能够确认的是本地逐字复制资料中协议示例会触发相同错误。

| 版本 | 优化及验证 |
| --- | --- |
| `a00fcd5` | 相同的合规原文草稿连续提交两次，模拟流程回退到 3 张原文卡片。 |
| `efe2e7c` | 允许原文中带反引号的固定示例，仅在代码区保留，要求已授权且实际引用的片段含同一示例。 |
| `75e3252` | 依据最终 Markdown 检查示例位置和真实编号可见性，覆盖去缩进及部分覆盖提示。 |
| `3a36a16`、`fe59e2c` | 记录组合测试、集成测试和双版本回放。合规原文首次交付 2 张正确卡片，连续两次 ID 错配仍回退。 |

### 真实对话模型验证（2026-12-22）

**六条命中时，12 个会话都在修正后回退。** 模型提交的正文引用超出了它自己在 `sources` 中选择的范围。把可见证据预先限定为三个片段后，7 次启动中 6 次首次交付，另 1 次测试脚本中断。R18 的真实工具参数逐字含有[能力归属资料第 23 行](../../public-demo/v11-2026-12-10/03_contribution_map.md#L23)，保存结果保留示例，并生成三张带可见编号的来源卡片。

#### 测试条件

在 `codex/citation-example` 的 `065f6b9` 上执行。早期预检中，`EXOBRAIN_ACCEPTANCE_LLM_API_KEY` 为空。该变量仅供[验收脚本创建缺失的对话模型](../../../scripts/acceptance/account-and-admin.ps1#L113)。本轮使用用户确认的本机开发配置，测试进程通过环境变量接收密钥。

- 本地开发配置指向 `https://api.deepseek.com`，配置名 `deepseek-v4.1-flash` 探测返回 HTTP 400。目录列出 `deepseek-flash`、`deepseek-v4-pro`。本轮临时选用前者。开发文件和部署配置均保持原值。两次 Flash 连通性探测返回 HTTP 200，其中检查了响应内容的那次在 8 token 上限结束，内容为空。探测独立于下表。
- JDK 21 本地 JShell 使用 Java HTTP 客户端调用 `/chat/completions`，`temperature=0.2`，`max_tokens=4096`，关闭思考模式。原题固定，系统提示拼接 [生成答案协议](../../../deploy/prompts/20261208-source-answer.md) 与 [交付修正规则](../../../deploy/prompts/20261208-delivery-repair.md)，工具定义来自本地 `SourceAnswerTool`。B 组另加下述规则。
- 真实模型负责生成交付和修正。使用本地 `BodyChunker` 默认预算切分公开 v11 文档为 13 片，编号从 0 起。将两次固定检索的响应放入同一轮工具历史，来源 ID 为两组固定 UUID 加组内排名。用 `JChatMindSourceAnswerTest` 模拟检索与保存，交由 `JChatMind.run()` 完成校验和回退。每个会话最多修正一次；测试读取运行时生成的修正提示，连同初始证据再次请求模型。未启动 HTTP 应用或连接生产服务。
- 共发出 31 次正式对话请求，均返回 HTTP 200，服务商返回的用量合计 178632 tokens，可能产生接口费用。30 次返回单个 `sourceAnswer`，另 1 次见 R14。耗时为本地运行期间的墙钟时间，含外部请求和模拟工具执行，排除 JShell 启动及连通性探测。

| 组别 | 两组片段序号 | 会话 | 请求 | 首次通过 | 修正通过 / 已执行修正 | 回退 | 中断 | 完整会话平均耗时 |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| A 原有回放输入 | 0,3,1 / 2,3,10 | 5 | 10 | 0 | 0/5 | 5 | 0 | 9.38 秒 |
| B 额外核对提示 | 0,3,1 / 2,3,10 | 5 | 10 | 0 | 0/5 | 5 | 0 | 9.38 秒 |
| C 按历史片段开头调整 | 0,3,1 / 2,3,7 | 2 | 4 | 0 | 0/2 | 2 | 0 | 9.31 秒 |
| D 预选三片段 | 0,1 / 2 | 7 | 7 | 6 | 无 | 0 | 1 | 5.05 秒 |

B 组在测试进程中追加的提示为

> 交付前先选定最多三条直接回答用户问题的证据，再撰写正文。正文所有真实引用 ID 的集合必须与 sources 中的 citationId 集合完全相同。检索命中但未选入 sources 的片段不能用于正文。若需要第四个来源，删去依赖它的次要内容，切勿换成不支持该内容的编号。交付前逐个核对，确保每个 ID 在 sources 中逐字出现。

#### 逐次记录

A、B、C 组的每个会话均记录两次 `INVALID_CITATION`。表中“未选标记”统计正文中 ID 属于所选列表之外的标记次数，排除原文省略号占位符，按首答 / 修正排列。每次回退保存的来源片段均为 0、3、2。片段 1 的上游继承明细未出现在三张回退卡片中。

| 会话 | 未选标记 | 会话毫秒 |
| --- | --- | ---: |
| R1 | 2 / 2 | 9833 |
| R2 | 2 / 2 | 9665 |
| R3 | 2 / 2 | 8576 |
| R4 | 3 / 3 | 9637 |
| R5 | 3 / 3 | 9172 |
| R6 | 3 / 2 | 9317 |
| R7 | 2 / 2 | 10353 |
| R8 | 2 / 2 | 9575 |
| R9 | 2 / 2 | 8728 |
| R10 | 1 / 1 | 8934 |
| R11 | 2 / 2 | 10014 |
| R12 | 2 / 2 | 8597 |

R1 仅记录未选标记数量。从 R2 起核对到片段级，R2 至 R12 的首答与修正均选择 0、1、2。R2 至 R9 的正文还引用了 3 和 10，R10 另引 3，R11 和 R12 另引 3 和 7。这些片段虽在本轮检索结果内，但对应的 ID 未列入所选来源。R5、R12 的修正稿去掉了反引号示例，仍出现引用错误。A、B 组的片段 10 位于第 74 行，C 组换成了与历史记录开头相符的第 58 行起的片段 7。

D 组选取前几组反复选择的三个片段，重排后组内排名及引用 ID 随之变化。R13、R15、R16、R17、R18、R19 分别耗时 5121、4772、4794、4896、5554、5153 毫秒。6 次均保留固定示例、覆盖上游和新增两个主题且编号与卡片相符，只有 R18 在原始回答中逐字包含第 23 行全文。来源校验通过不能证明整篇答复满足逐字引用要求。

R14 的首次请求耗时 573 毫秒，工具返回形态未满足单个 `sourceAnswer` 条件。临时脚本查找修正提示时强制要求出现已拒草稿字段，触发 `NoSuchElementException`，修正请求未发出。改按修正提示正文定位，并用缺少工具调用的模拟响应验证后继续新会话；保留 R14 中断记录。预检命令路径转义、临时脚本和文档补丁的字符串构造错误已更正。测试仍出现既有 Byte Buddy 动态加载提示。

#### 优化方向

优先验证先选取最多三条可覆盖原题的证据，再将所选片段送入生成环节。保留来源登记、授权、逐条短引和可见编号检查。另在修正时指出正文中哪些标记超出已选来源。D 组使用人工预选，自动挑选的召回与覆盖效果另需验证。上述结果来自固定证据和本地验收入口，历史线上故障的具体草稿仍不可追溯。

## 首次修复

分支 `codex/citation-example`，起点 `a00fcd5`。开工时仅有本次装配器及其测试的未暂存修改。

## 复现与修复范围

本地对照使用 [能力归属资料第 23 行](../../public-demo/v11-2026-12-10/03_contribution_map.md#L23)。修复前，在有效引用之外逐字复制该句会触发 `INVALID_CITATION`，去掉占位符后通过。历史失败草稿未保存，不能据此断定当时模型的具体输出。

`GroundedAnswerAssembler` 仅保留 Markdown 代码区中带反引号的固定示例 `` `{{cite:…}}` ``，要求正文实际引用的已验证来源中含相同示例。示例不占编号，也不能替代可见引用。来源登记、授权、原文锚点以及真实引用的可见性检查保持原样。

新增 4 个测试覆盖原样输出及编号、缺少有效引用或仅未使用来源带示例、未知和隐藏标记、授权撤销及原文不匹配。

## 本地单测对照

| 版本 | 总数 | 通过 | 失败 | 错误 | 跳过 | 装配器通过 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| a00fcd5 离线基线 | 674 | 670 | 0 | 0 | 4 | 23 |
| efe2e7c 首次修复 | 678 | 674 | 0 | 0 | 4 | 27 |

两次均为 `BUILD SUCCESS`。基线在独立临时目录运行，修复版使用上一步的单测报告。按基线 Surefire XML 文件名限定单测范围，排除工作目录中以前的 90 项集成测试记录。按测试名、结果和跳过原因对比，唯一新增的是上述 4 个通过的测试。

两次均出现 JDK 21 动态加载 Byte Buddy 1.17.8 及引导类路径追加后的类共享警告。两次均因 Windows 测试环境无法创建符号链接而跳过以下方法，未调整 JVM 参数或测试条件。

- `DocumentStorageCleanupTest.symbolicLinksInsideDeletedKnowledgeBaseCannotDeleteAnotherKnowledgeBase`
- `DocumentStorageServiceImplTest.rejectsDocumentDirectorySymlinkIntoAnotherDocument`
- `DocumentStorageServiceImplTest.rejectsKnowledgeBaseDirectorySymlinkIntoAnotherKnowledgeBase`
- `DocumentStorageServiceImplTest.rejectsFileSymlinkOutsideTheDocumentDirectory`

## 执行记录

修复版命令

```powershell
. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit
```

基线命令

```powershell
. .\scripts\load-env.ps1; $base=[IO.Directory]::CreateTempSubdirectory('jcm-base-').FullName; Write-Output $base
git archive --format=tar -o "$base/base.tar" a00fcd5 -- jchatmind
if ($LASTEXITCODE) {exit $LASTEXITCODE}
tar -xf "$base/base.tar" -C $base
if ($LASTEXITCODE) {exit $LASTEXITCODE}
Push-Location "$base/jchatmind"
try { .\mvnw.cmd -o -Punit test 2>&1 | Select-String 'WARNING:|VM warning|\[WARNING\]|\[ERROR\]|BUILD SUCCESS|GroundedAnswerAssemblerTest|Tests run: 674' | ForEach-Object {$_.Line}; $rc=$LASTEXITCODE } finally {Pop-Location}
exit $rc
```

未重跑 PostgreSQL 集成测试或真实模型端到端测试。未访问线上，未更改资料和部署配置。

## 代码验收后的 Markdown 边界修复

本轮起点为 `efe2e7c`，分支 `codex/citation-example`，开工时工作区干净。原始答案仍需通过来源登记、授权、原文短引、标记格式及可见性检查。装配器在移除首尾空白并添加部分覆盖提示后，按最终正文重新计算 Markdown 区域。检查真实编号时扣除已移除的前导空白并计入提示长度，检查保留的示例时要求它仍处于代码区。

使用 JDK 21 的 JShell 调用本地 `JChatMindSourceAnswerTest` 模拟检索、模型响应和消息保存，走 `JChatMind.run()` 和 `sourceAnswer`。两种首行缩进输入在 `efe2e7c` 中均直接交付，本轮均进入修正流程。以下结果取自装配器异常码和交付给模拟保存接口的消息。

| 输入 | 结果 |
| --- | --- |
| 首行四个空格，示例的首反引号被转义 | 移除缩进后示例离开代码区，报 `INVALID_CITATION` |
| 首行四个空格后接 `~~~`，空一行后给出真实引用 | 移除缩进后编号进入代码围栏，报 `HIDDEN_CITATION` |
| 能力归属资料第 23 行加合法引用 | 首次交付保留示例，正文编号可见，有一张来源卡片 |
| 越权来源列入候选 | 正文引用和未引用该来源的两种情况均触发修正 |

新增 4 个测试方法，覆盖上述两种缩进、原始隐藏引用、编号转链接、部分覆盖提示和多来源交替编号、二次授权失效。扩展已有测试覆盖省略号变体和转义反引号。

定向与全量命令分别从仓库根目录执行。

```powershell
. .\scripts\load-env.ps1; Push-Location jchatmind
try {
    .\mvnw.cmd -o -Punit '-Dtest=GroundedAnswerAssemblerTest' test
    $testExit=$LASTEXITCODE
} finally { Pop-Location }
exit $testExit
```

```powershell
. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit
```

```text
GroundedAnswerAssemblerTest: Tests run: 31, Failures: 0, Errors: 0, Skipped: 0
JChatMindSourceAnswerTest: Tests run: 84, Failures: 0, Errors: 0, Skipped: 0
[WARNING] Tests run: 682, Failures: 0, Errors: 0, Skipped: 4
[INFO] BUILD SUCCESS
PASS  backend unit profile (-Punit)
```

全量通过 678 项。对比 `a00fcd5` 的 Surefire XML，跳过方法及原因差异为 0，仍为上文列出的 4 项。JDK 21 动态加载 Byte Buddy 和类共享提示与基线一致。Git 提示工作区 LF 将转为 CRLF，`git diff --check` 通过。

单独记录的既有问题涉及 `CitationRegistry.sourceKey`。默认分块预算下，一行中连续 640 个汉字后再接含示例的文字会产生两个行号相同的片段。两段同时引用时均标为 `[1]`，卡片只保留第一段。本轮范围为最终 Markdown 校验，来源去重规则留待独立验收。验证限于本地单测及模拟交付，PostgreSQL 集成和真实模型端到端测试未执行。

## 75e3252 补充验证

在本地分支 codex/citation-example 上核对引文、编号和保存时的卡片。JShell 调用当前编译的装配器及 JChatMindSourceAnswerTest 的模拟交付流程，模型回复和检索顺序由测试指定。以下两组为临时验证，独立于 Maven 测试数。

| 场景 | 实测结果 |
| --- | --- |
| 三个 UUID 格式来源 ID 的 6 种顺序、6 种 Markdown 排版、4 种前导空白、完整和部分覆盖 | 288 组均满足正文、编号可见性、示例代码区和来源卡片断言 |
| 用 BodyChunker 切分 v11 能力归属资料，按两组各 3 个命中、共享 1 个片段模拟检索 | 同轮调用两次工具、分两轮各调用一次工具，每种流程各 5 个场景，10/10 符合预期 |

两种流程都能直接交付带示例的原文。来源 ID 错配、示例脱离代码区、编号进入代码围栏均在一次修正后交付。连续两次无效时返回 3 张原文卡片，保存的正文不含被拒草稿标识。首次回放缺少两个 JShell 导入，补齐后按逐项输出计数。

### PostgreSQL 与向量检索

连接本机 Docker 容器 exobrain-dev-pg。先筛选本地 89 项，随后运行包含真实向量用例的完整 90 项。两轮均为 0 失败、0 错误、0 跳过，第二轮包含第一轮全部用例。核对 8 份 Surefire XML，并在结束后只读确认前缀 exobrain_it_ 的残留数据库为 0。

真实向量用例 realEmbeddingAnswersBodyOnlyFacts 调用 SiliconFlow 的 BAAI/bge-m3，处理 6 份合成测试文档生成的 17 个片段和 4 条测试查询。确认工具不可用，在收到外部调用确认前已执行，可能产生接口费用。线上应用与生产数据库均未访问。真实对话模型的同题成功率未评测。

本地筛选命令

~~~powershell
. .\scripts\load-env.ps1; $env:EXOBRAIN_IT_REQUIRE_DATABASE='true'
if ($env:EXOBRAIN_IT_JDBC_URL -notmatch '^jdbc:postgresql://(127[.]0[.]0[.]1|localhost):15432/[a-zA-Z_0-9]+$') {throw 'Unexpected database target'}
Push-Location jchatmind
try {
  .\mvnw.cmd -o -Ppostgres-it '-Dtest=IngestionJobIntegrationTest,KeywordSearchIntegrationTest,PostgresBaselineIntegrationTest,RerankMigrationIntegrationTest,RunQueueIntegrationTest,RunResultGuardIntegrationTest,RunTracingIntegrationTest,RetrievalIndexIntegrationTest#migrationAddsVersionedStructures+migrationIsIdempotentAndKeepsLegacyRowsReadable+metadataRoundTripsAndDimensionsAreEnforced+failedPublishKeepsTheOldIndex+deletionBlocksPublishing+publishingWaitsForTheKnowledgeBaseLock+legacyAndBodyRowsDoNotMix+documentDeletionLeavesNoRetrievableIndex+rollbackRefusesCleanedRevisions+knowledgeBaseDeletionRemovesIndexes+retrievalFiltersByKnowledgeBaseAndRevision+rebuildRecordsFailureAndKeepsPreviousRevision' test 2>&1 | Select-String 'Tests run:|BUILD |^\[ERROR\]|^\[WARNING\]|WARNING:|VM warning|cleanup warning|^\[INFO\] Running' | ForEach-Object {$_.Line}
  $code=$LASTEXITCODE
} finally {Pop-Location}
exit $code
~~~

完整集成命令

~~~powershell
. .\scripts\load-env.ps1; $env:EXOBRAIN_IT_REQUIRE_DATABASE='true'; $env:EXOBRAIN_REAL_EMBEDDING_BASE_URL='https://api.siliconflow.cn/v1'; $env:EXOBRAIN_REAL_EMBEDDING_API_KEY=$env:EXOBRAIN_EVAL_EMBEDDING_API_KEY
if ($env:EXOBRAIN_IT_JDBC_URL -notmatch '^jdbc:postgresql://(127[.]0[.]0[.]1|localhost):15432/[a-zA-Z_0-9]+$') {throw 'Unexpected database target'}
if (!$env:EXOBRAIN_REAL_EMBEDDING_API_KEY) {throw 'Missing embedding configuration'}
powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -PostgresIt -RequireDatabase
exit $LASTEXITCODE
~~~

~~~text
[INFO] Tests run: 89, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Tests run: 90, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
PASS  real PostgreSQL integration (-Ppostgres-it)
exit: 0 failing step(s) of 1
~~~

本地测试仍出现既有的 Mockito 自加载、Byte Buddy 动态加载和类共享提示。辅助检索正则及首次文档补丁的引号转义错误均已修正。

## 3a36a16 修复前后对照

在分支 `codex/citation-example` 的干净工作区复跑后端单测，JDK 21.0.1。使用已有的 `a00fcd5` 临时基线和 `3a36a16` 的本机编译结果做 JShell 对照。两个版本采用相同的原文、来源和模拟回复，以下对照独立于 Maven 单测计数。

### 原题交付

使用 v11 能力归属文档的默认分块。同一轮模拟两次 KnowledgeTool，命中序号分别为 0、3、1 和 2、3、10（从 0 开始）。正文选第一组第 3 条的上游原文及第二组第 1 条中的第 23 行，来源列表逆序提交。入口为 `JChatMind.run()`，核对模型调用数、工具调用数、唯一保存的答案及卡片顺序。

| 在首次及修正时预置的模型回复 | a00fcd5 | 3a36a16 |
| --- | --- | --- |
| 两次均为含固定示例且有合法引用的原文 | 修正后回退 | 首次直接交付 |
| 两次均把第二个 ID 换成已检索但未选中的 ID | 修正后回退 | 修正后回退 |
| 首次错配，修正时给出带示例的合法原文 | 修正后回退 | 修正后交付 |

每个版本的 3 项均符合预期。直接交付调用模型 2 次，其余调用 3 次，均检索 2 次。正常交付逐字匹配预期正文和编号，来源片段依次为 1、2。回退时片段依次为 0、3、2，保留资料原文，正文不含错误草稿的测试标记。回放使用脚本指定的回复，线上历史草稿和真实对话模型的首次成功率仍无法据此确定。

### 装配器对照

每个版本各 260 组。25 种正文和来源组合分别搭配 5 种前导空白、完整或部分覆盖，共 250 组。另在两种覆盖方式下分别测 11999、12000、12001 字符及两种缩进情形，共 10 组。按预期正文、来源 ID 顺序或异常原因逐项比对，两版偏差均为 0。临时对照脚本首次拼接路径时转义出错，修正后完成两版验证。

| 结果 | a00fcd5 | 3a36a16 |
| --- | ---: | ---: |
| 成功交付 | 22 | 44 |
| UNKNOWN_SOURCE | 30 | 30 |
| QUOTE_MISMATCH | 10 | 10 |
| SOURCE_UNAUTHORIZED | 10 | 10 |
| MISSING_CITATION | 10 | 20 |
| RAW_CITATION | 10 | 10 |
| INVALID_CITATION | 116 | 82 |
| HIDDEN_CITATION | 50 | 52 |
| EMPTY_ANSWER（超长） | 2 | 2 |

24 组带合法示例的回答从拒绝变为交付，2 组去缩进后编号被围栏隐藏的回答从交付变为拒绝。仅有示例的 10 组均遭拒绝，原因从无效标记变为缺少真实引用。

### 后端单测

~~~powershell
. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit
~~~

~~~text
[WARNING] Tests run: 682, Failures: 0, Errors: 0, Skipped: 4
[INFO] BUILD SUCCESS
PASS  backend unit profile (-Punit)
exit: 0 failing step(s) of 1
~~~

678 项通过，4 项为此前记录的 Windows 符号链接跳过。格式守卫 12 项、装配器 31 项、来源回答流程 84 项、引用登记 11 项全部通过。Mockito、Byte Buddy 和类共享提示与此前相同。上一轮 PostgreSQL 集成测试的 8 份 XML 共 90 项通过，本轮仅核对已有报告。
