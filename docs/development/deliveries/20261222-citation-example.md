# 2026-12-22 原文引用示例校验修复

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
