# 2026-12-08：恢复公开 RAG 生成答案的紧急修复

## 授权、范围与基线

用户明确要求“做紧急修复，并留档，测试后上线”，随后补充“本地有其他改造任务在改造rag检索，不要影响”。本次只恢复公开问答的答案组织能力，保留来源权限、当前轮身份、原文锚点、引用编号、一次修正与明确原文回退。

开工：`git status --short` 无输出；分支 `feat/11-release`；起始提交 `2ef107f Record the production model pacing update`。

这不是任务11-S2的检索升级。只修改 `agent/JChatMind.java`、`agent/GroundedAnswerAssembler.java`、`agent/tools/SourceAnswerTool.java`、`demo/DemoCatalogService.java`、对应回答交付测试、新版交付提示词和本记录。所有检索、重排、阈值、Mapper、数据库结构、冻结语料/题集和 `ui/` 不改。用户没有为本次提供文件清单，以上是针对已授权紧急修复确定的最小文件范围。

## 复现与根因

北京时间15:12–15:15，两个新公开游客会话都正常完成，但请求三句话总结、三行比较表时分别返回 `02_java_concurrency.md` 第7–9行、第13–15行整段原文。显示耗时8.7s、2.8s；两轮均是 KnowledgeTool → sourceAnswer、coverage=full，未显示修正或回退。

- 总结会话：`d056429c-bf45-44d5-bbc6-976772772b5a`。
- 表格会话：`84657a7a-8790-49e3-8812-242e3349c4f6`。

提交51c2abe为防止模型改写丢失否定/条件及正文与引用错配，将公开正常回答改成只取来源正文。提示词、工具参数与后端均禁止答案字段，因此用户的表达要求无处交付。来源身份/短引存在也不能证明语义支持，取消生成只是功能取舍。

## 实现与发布隔离

sourceAnswer接收正式Markdown `answer`、一到三项来源及连续原文锚点。模型在陈述或表格单元格使用 `{{cite:完整citationId}}`；服务端验证本轮身份、权限、锚点、可见引用标记、全部来源被使用，再生成去重编号。禁止手编数字引用，保留内部动作与用户答案分离。支持full/partial及真实检索后的insufficient；无合法答案时只修正一次，再明确降级原文参考。

发布以实际线上app.jar为底，仅替换此次四个生产类及它们的内部类，其他ZIP条目原样保留并逐条比较。使用线上依赖和原类编译补丁，避免将本地尚未发布的检索实现带到生产。线上failover-spi.jar、镜像基础层、应用环境、文档卷与数据库结构保留。只更新公开助手的交付协议提示词，备份原提示词和旧镜像以备回滚。

## 测试、上线与回执

部署前验证：

- 定向Maven测试：111项，0失败、0错误、0跳过。随后增加了引用隐藏与多来源映射回归。
- `. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit`：654项，650通过、0失败、0错误、4跳过，BUILD SUCCESS；跳过来自既有Windows文件系统测试。
- 使用线上原JAR提取的依赖与类，通过JDK21 javac仅编译四个生产文件，再注入原JAR。172项交付、引用、工厂、历史投影、重试、运行追踪、公开控制器测试使用实际待发布JAR提取类和线上依赖，全部通过、0跳过，不加载本地target/classes。
- `git diff --check`通过；Git提示部分LF文件以后检出将转CRLF，没有修改仓库配置。

隔离产物：原JAR SHA-256 `a1f9aa40dc9e161b28f310860678b6ce6e97e621c2528b1fb72318189e83dcac`；新JAR `d68b98e758c2af9087f095f5a643c78191de5012b460ce300719b95c8a8c1c40`，63,023,743字节。ZIP内16项变化均属于四个获准类及内部类，703项逐字节内容相同，检索/Mapper/模型/配置/依赖/引用登记/运行类相关280项均不变。

原镜像 `exobrain:20261114-failover4` / `sha256:ac308050eabe470d5c7f08b0c73ab35578cf41fbdb8bdb797dcd07bf4fc7c270`，原SPI SHA-256 `8da544ffa38ca47c3d4b2269b4b4abee5f9b3dbc2e1235cbc0c737ce692a9432`。只读预检健康、活动运行0。服务器本次回执目录 `/opt/exobrain/release-staging/answer-hotfix-20261208/`，保存原JAR、SPI、原提示词、基线回执；公开助手ID为 `4aea38f8-ef61-4b91-97ec-e4b309f4e218`。

北京时间2026-12-08 16:20完成切换。代码提交 `042e09b Restore generated public answers with verified source bindings`；部署只使用该提交的四个生产文件在现网依赖上编译的补丁，未发布本地完整JAR。

新镜像 `exobrain:20261208-answer-d68b98e758c2`，ID `sha256:f6539d8877ea3e1e68d84bbbba63921232df758bd77ced3d4e9c9047ece82b45`。基础镜像标签在构建前校验ID，镜像层只增加一层COPY，完整运行配置与旧镜像一致，两个JAR在镜像和实际容器内哈希通过。

提示词只更新公开助手这一个agent的system_prompt和updated_at，其他字段与其他agent不变。协议文本见 `deploy/prompts/20261208-source-answer.md`。生产提示词保留原知识库ID和检索规则，去除禁止生成的旧交付指令；数据库文本归一换行后的SHA-256为 `9a9c5d35801f7abfdc7343772f0f6512728134ea46b73c3ab040eb276896fd29`，Windows准备文件的原始字节SHA-256为 `76694cf41c6fd2e10c85c7f2ea9529360e952d6a263a8c5772e54c5d5010bc8e`，差异来自CRLF/LF，不混用两个口径。

切换前检查无QUEUED/RUNNING运行；停止app后再次检查为0，再修改提示词和compose镜像并重建app。数据库容器未重启。备份目录 `/opt/exobrain/backups/pre-generated-answer-20261208T082022Z/` 保存旧compose、提示词和基线回执；精确含换行的原数据库提示词另存于stage的 `previous-prompt-exact.json`。旧镜像和原JAR/SPI均保留。

启动核验与五题结束后的最终核验均通过：HTTP 200、healthy、restartCount=0、两项failover启用日志存在、ERROR行计数0；环境变量、挂载、私有应用配置、前端current指向均与基线一致。knowledge_base、document、chunk_bge_m3（含向量内容）、index revision/state、model记录及文档文件的前后摘要一致，其他agent与目标agent非提示词字段摘要一致。聊天/运行记录预期新增，不纳入数据不变断言。

## 线上真实验收（16:23–16:32）

五题均由公开浏览器新建独立游客会话发送；随后限定这五个session进行只读数据库核对，原始用户消息、答案、工具参数与事件保存，不手改答案。共5次SUCCEEDED、11次MODEL_CALL成功，0失败事件、0 MODEL_RETRY、0 DELIVERY_REPAIR、0 ANSWER_FALLBACK。

| 验收项 | 实际结果 | 后端耗时 | 引用数 / coverage |
| --- | --- | ---: | --- |
| 原样复测volatile三句话 | 返回自行组织的三句话，保留复合操作与多字段锁的边界；没有整段替换成原文 | 6580ms | 1 / full |
| 原样复测锁的三行比较表 | 实际页面渲染三行表格；资料没有明确给出的synchronized中断/公平能力标为未记载，另附边界说明 | 3294ms | 1 / partial |
| 未记载的用户数/营收/P99 | 三个数字均明确无法确认，没有把评测指标当业务数字；以partial解释资料限制 | 8011ms | 2 / partial |
| volatile与Redis Cache Aside两个要点 | 生成两个主题的解释，三处引用分别对应并发原理、删除补偿和Cache Aside，保留非强一致边界 | 5745ms | 3 / full |
| 广州指定日期降雨量 | 两次真实检索后交付insufficient:true，固定提示“本次可用资料不足以确认。”，无虚构数字或引用 | 3883ms | 0 / insufficient |

| 验收项 | sessionId | runId |
| --- | --- | --- |
| 三句话 | `857f41b8-1491-4493-8d7e-c4349a2d2820` | `a63744b9-cfec-457d-a811-b2917a4dc0de` |
| 表格 | `f2f6bd40-5b36-4154-a793-a728cec8e62c` | `cd10d2f5-5211-4f50-b2e3-5d4875d898c2` |
| 业务数据不足 | `f8b851b8-487e-4eb0-9832-b18a0b72f56d` | `5daf4501-eb20-4dd1-8650-9b0d63d5622c` |
| 多来源 | `5a267895-ae62-469f-aa09-ea500c1ff1de` | `cd5a7ea5-6ef3-4c00-bd0e-8965b7c508c1` |
| 完全不足 | `df17273f-da79-454a-a22d-f8354a0f78d3` | `12be45e9-b1b0-46fe-9b6d-34ecd0265a8c` |

表格来源能打开02_java_concurrency.md第13–15行，页面显示“已按来源哈希校验”。多来源编号1/2/3分别映射并发第7–9行、Redis第15–19行和第7–11行，正文引用未按模型选择顺序错配。浏览器查看并截图确认表格渲染；五个新会话保留在当前浏览器个人记录，未公开为精选。

`live-run-evidence.json` SHA-256：`5b41cdf687fb0e1c54c4c787f6b6c8bfbe9f20ec99f76ef1c8a9170e9fae150b`。stage同时保存 `overlay-receipt.json`、`image-receipt.json`、`switch-receipt.json`、`startup-verification.json`、`final-verification.json`、`live-verification.json` 和执行脚本。测试日志及本机补丁编译脚本保存在本次工作目录；交付归档另提供副本。

## 实际命令与结果

以下本机命令从仓库根执行；所有Java/检查/Python脚本前均使用load-env。不读取或打印.env，不输出密钥。生产连接目标使用既有本机SSH配置，登录方式不写入本报告。

```powershell
. .\scripts\load-env.ps1; & .\jchatmind\mvnw.cmd -f jchatmind/pom.xml -Punit '-Dtest=JChatMindSourceAnswerTest,GroundedAnswerAssemblerTest,AnswerFormatGuardTest,AnswerCitationFormatterTest,DemoControllerTest' test
. .\scripts\load-env.ps1; powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit
. .\scripts\load-env.ps1; & 'D:/Soft/Python/Anaconda5.3.0/python.exe' 'D:/codex/2026-12-08/zhe/work/rag-answer-hotfix/build_overlay.py'
. .\scripts\load-env.ps1; & 'D:/Soft/Python/Anaconda5.3.0/python.exe' 'D:/codex/2026-12-08/zhe/work/rag-answer-hotfix/test_production_binary.py'
. .\scripts\load-env.ps1; & 'D:/Soft/Python/Anaconda5.3.0/python.exe' 'D:/codex/2026-12-08/zhe/work/rag-answer-hotfix/prepare_prompt.py'
git diff --check
git diff --exit-code 2ef107f -- jchatmind/src/main/java/com/kama/jchatmind/retrieval jchatmind/src/main/java/com/kama/jchatmind/models jchatmind/src/main/java/com/kama/jchatmind/mapper jchatmind/src/main/resources deploy/migrations
```

前三类测试结果分别111通过、650通过/4跳过、实际线上二进制172通过，详见前文。真实ChatClient的PromptMarkerProbe另通过，确认 `{{cite:...}}` 能原样穿过Spring AI提示词渲染器。最后的检索相关路径差异检查退出0。

服务器文件通道上传后逐步执行的命令：

```text
python3 /tmp/docask-answer-preflight-20261208.py
python3 /opt/exobrain/release-staging/answer-hotfix-20261208/deploy_hotfix.py build
python3 /opt/exobrain/release-staging/answer-hotfix-20261208/deploy_hotfix.py switch
python3 /opt/exobrain/release-staging/answer-hotfix-20261208/deploy_hotfix.py verify
python3 /opt/exobrain/release-staging/answer-hotfix-20261208/verify_live_runs.py
python3 /opt/exobrain/release-staging/answer-hotfix-20261208/deploy_hotfix.py final
```

最终均退出0；构建与验收脚本初次失败及修正见下一节。switch实际调用 `docker compose stop app`、提示词compare-and-set、`docker compose config --quiet`、`docker compose up -d --no-deps --force-recreate --pull never app`。未执行迁移、整库恢复、检索配置调整或语料重建。

## 没做或没验证的

- 不进行检索评测、阈值选择、语料导入或检索升级。
- 实际产物测试首轮入口误写不存在的AnswerCitationFormatterTest，JUnit发现阶段失败；改用真实JChatMindCitationTest并扩展到9个测试类后，172项全部执行通过。首次Maven选择器包含同一不存在类名，Maven忽略该未匹配名称；111项是实际执行计数，不声称该类通过。
- 本次未运行PostgresIt：没有数据库结构/查询/检索改动，交付校验通过真实运行循环和待发布二进制测试，生产持久化已由五次公开实际问答及只读记录核对复验。
- 查找TimedToolCallback时误用agent目录，Get-Content失败；随后rg定位到execution目录，无未解决阻碍。
- 首次镜像构建把完整image ID写在FROM中，BuildKit将其当远程sha256仓库名而失败；一次显式重跑取得相同原因。此时没有停服或切换。改用已核对ID的本地原镜像标签后构建通过，并验证基础层一致与仅多一层COPY。
- 浏览器闲置导致内核重置，首次调用未执行；重新初始化后五题真实验收完成。
- 运行证据脚本第一次对insufficient答复的null citations调用len而失败；兼容null为空列表后重新只读采集五题，全部断言通过，原生产答复未改写。
- 未做并发压测、账号登录问答、线上故障注入或实际回滚演练；旧镜像、配置、精确提示词及rollback操作已保留，不将可回退材料写成已演练。
- 未改前端：首页和工具展示名称仍有“原文摘录/原文交付”的旧文案，本次功能已经生成答案，文案需后续独立前端任务调整。v10历史知识正文按冻结要求保留，可能描述旧机制；新系统提示明确这些是历史资料。
- 五题是定向验收，不能推导全站准确率或性能分位数。业务数据题说“资料库中没有任何按日期记录”比“本轮未找到记录”更强，运行成功不证明全库穷尽；本次核验重点是未编造业务数字。此类措辞仍属于生成语义评测范围。

## 语义边界

服务器验证来源及格式，不宣称原文蕴含生成的每一条结论。线上必须人工核对总结、表格、条件否定、多来源与不足问题；运行SUCCEEDED仅表示有交付，不能作为答对的证明。

## 交接与下一步

紧急修复已完成并上线，无待批准操作。后续本地RAG检索改造上线时需要同时保留本次回答交付修复；不能从旧42acdef/旧完整JAR覆盖当前镜像而丢失本补丁。当前线上仍为原检索实现，本次没有发布本地任务09/10的检索改造。后续执行检索发布手册时，应以本记录的新镜像/JAR和提示词为现网基线重新核对，而非继续套用旧failover4身份断言。

需要回退时先确认无活动运行，再执行本次stage中 `deploy_hotfix.py rollback`，将app镜像和公开助手提示词一起恢复；随后核验健康、旧JAR/SPI与数据保全。这个操作本轮未执行。
