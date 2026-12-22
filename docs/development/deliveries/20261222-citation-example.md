# 2026-12-22 原文引用示例校验修复

## 优化记录与真实对话模型验收

原题为“请检索问档的能力归属资料，展示区分上游继承与本仓库新增能力的原文。”历史运行连续两次返回 `INVALID_CITATION` 后展示原文参考。被拒草稿未保存，能够确认的是本地逐字复制资料中协议示例会触发相同错误。

| 版本 | 优化及验证 |
| --- | --- |
| `a00fcd5` | 相同的合规原文草稿连续提交两次，模拟流程回退到 3 张原文卡片。 |
| `efe2e7c` | 允许原文中带反引号的固定示例，仅在代码区保留，要求已授权且实际引用的片段含同一示例。 |
| `75e3252` | 依据最终 Markdown 检查示例位置和真实编号可见性，覆盖去缩进及部分覆盖提示。 |
| `3a36a16`、`fe59e2c` | 记录组合测试、集成测试和双版本回放。合规原文首次交付 2 张正确卡片，连续两次 ID 错配仍回退。 |

### 真实对话模型测试准备（2026-12-22）

在 `codex/citation-example` 的 `fe59e2c` 上执行环境预检。真实对话模型请求 0 次，首次通过率、修正率、回退率和延迟均待测。此前的真实向量检索测试仅覆盖嵌入和召回。此次交互确认工具不可用，密钥配置需经本机完成。

~~~powershell
. .\scripts\load-env.ps1; [bool]$env:EXOBRAIN_ACCEPTANCE_LLM_API_KEY
~~~

进程中该项为 `False`，用户和系统级环境也缺失。配置项、默认模型名和端点见 [本地验收脚本](../../../scripts/acceptance/account-and-admin.ps1#L115)。仅记录配置状态，密钥由本机环境提供。

后续用公开资料和原题进行真实对话测试。固定两组各 3 条检索结果，其中 1 个片段重复。每次新建会话，记录首答结果、至多一次修正的结果、错误码、耗时和最终卡片。核对原文示例、正文编号、短引和来源对应关系。单列实际输出包含示例的次数，以便区分协议修复生效和模型自行改写两种情况。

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
