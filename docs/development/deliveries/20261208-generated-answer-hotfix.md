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

上线及线上复验尚未完成，完成后补录。

## 没做或没验证的

- 不进行检索评测、阈值选择、语料导入或检索升级。
- 实际产物测试首轮入口误写不存在的AnswerCitationFormatterTest，JUnit发现阶段失败；改用真实JChatMindCitationTest并扩展到9个测试类后，172项全部执行通过。首次Maven选择器包含同一不存在类名，Maven忽略该未匹配名称；111项是实际执行计数，不声称该类通过。
- 本次未运行PostgresIt：没有数据库结构/查询/检索改动，交付校验通过真实运行循环和待发布二进制测试，生产持久化将由公开实际问答复验。

## 语义边界

服务器验证来源及格式，不宣称原文蕴含生成的每一条结论。线上必须人工核对总结、表格、条件否定、多来源与不足问题；运行SUCCEEDED仅表示有交付，不能作为答对的证明。
