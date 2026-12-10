# RAG 后端上线手册（2026-12-10，第六轮返工待审）

## 0. 执行边界与分工

执行人：本步由当前会话编写，主负责人审查；预计审查 15～20 分钟。后续各节的生产命令均由**获得用户明确批准的 11-S2 执行人**操作，主负责人复核回执。

本文件是操作计划，不是发布记录。11-S1 没有登录服务器、连接生产库、读取服务器 compose/secrets、构建镜像或执行生产命令。主负责人审完手册后，仍须用户明确回复 **「批准按手册上线」**，才能进入 11-S2。没有此授权就停在文档交付；不合并、不推送。

沿用 [status 第17节](status.md) 的 `hot-upgrade-20261111-233414-6c3292da4de2`：在现有安装目录中备份、替换后端镜像、重建 app、检查真实游客运行。只增加本次必需的 09→10 增量迁移和私有检索配置。按 2026-12-08 repair2 现网镜像重定基线；保留 PostgreSQL/文档卷、模型加密主密钥、账号、知识库绑定、活动 revision、12-08 已更新的公开助手提示词、公开白名单、精选、Nginx 和前端 current 指向；不重导语料、不重建向量。本轮不修改 12-05 的模型调用间隔或 12-08 的助手提示词。

操作依据：

- [deploy/README：Build](../../../deploy/README.md#build)、[Runtime and updates](../../../deploy/README.md#runtime-and-updates)、[Verification record](../../../deploy/README.md#verification-record)。Build 中全栈发布的前端构建步骤不用于本次仅换镜像的热升级。
- [status 第11、13、14、17～19节](status.md)，以及 [11-11 修复/验收记录](20261111-source-answer-fixes.md)。旧发布的镜像、备份位置和通过数只作历史依据。
- 本次配置决定以 [10.md 第5节](10.md#5-结论与收尾) 和 [status 第19节](status.md) 为准，第18节的旧阈值决定已失效。

下文 Bash 块只供 11-S2 在既有安装目录本地执行，不包含服务器登录方式。`/opt/exobrain` 是 deploy/README 的目录约定，执行时核对；若现值不同，先记录差异，不把模板覆盖到现网。凡有失败、现值不符或待填项未确认，停止后续变更并报告；已经切换后按第8节回滚，**第2节after-start仅全表计数或私有库记录（含绑定）新增、删除、改动的分支除外：停止报告，不回滚**。after-start只有公开文档、公开库活动revision或公开库向量绑定的差异才触发保全回滚。

## 1. 版本与本次一起交付的改动

执行人：11-S1 编写人已查本地 Git；11-S2 执行人复核源码/产物，用户决定是否另行推送。预计 5～10 分钟，不计构建。

### 代码与镜像身份

- 后端源码固定为 **`0a6b6b9a15975766a62cc4668b474fc9002ccd6a`**。本手册提交只增加文档，不改变该版后端；第3节构建前检查、镜像 revision label 和迁移导出均固定到此提交。11-S2若HEAD在该提交后又有 `jchatmind` 或 `deploy` 代码变化，停止并重新审查，不换一个提交继续构建。
- 12-10 09:59 的只读现网回执由主负责人提供，本轮未连接生产：当前镜像 **`exobrain:20261208-repair2-080847e9ece3`**，ID `sha256:7aeb1fbd6795e7b075d4fe4a36e743d891de9c8f2cac52ac5a50251a27addbfb`；容器 `healthy`、`RestartCount=0`、`StartedAt=2026-12-08T09:24:37Z`。`/app/app.jar` SHA-256 为 `080847e9ece31e323dea993a4d0ed7eb74ff4c5cdf8e09aaa4376ec5122fe6ee`；`/app/failover-spi.jar` SHA-256 为 `8da544ffa38ca47c3d4b2269b4b4abee5f9b3dbc2e1235cbc0c737ce692a9432`。12-10 现网 `current` 指向 `/opt/exobrain/releases/20261117-ui-e055ccc25eb1`；报告的可用磁盘为14G、可用内存为878 MB、exobrain镜像tag数为24。
- 现网镜像/JAR沿革为 `exobrain:20261114-failover4`（JAR `a1f9aa40dc9e161b28f310860678b6ce6e97e621c2528b1fb72318189e83dcac`）→ `exobrain:20261208-answer-d68b98e758c2`（JAR `d68b98e758c2af9087f095f5a643c78191de5012b460ce300719b95c8a8c1c40`）→ `exobrain:20261208-repair-b6269322931b`（JAR `b6269322931b66b065c2b0d785e53c7b24c9553a50d8ebf65d51e64fe4f9d4c9`）→ 当前 `exobrain:20261208-repair2-080847e9ece3`（JAR `080847e9ece31e323dea993a4d0ed7eb74ff4c5cdf8e09aaa4376ec5122fe6ee`）。三次12-08回答交付补丁均以当时现网JAR为底逐轮发布；因此完整JAR构建必须从repair2继续，不能回到failover4。
- 本轮再次逐条比较 failover4 的 `previous-app.jar` 与 repair2 的 `app.jar`：前者719个ZIP条目，后者721个；17项修改、2项新增、0项删除，另有702项逐字节相同。全部修改/新增均限于 `BOOT-INF/classes/com/kama/jchatmind/agent/`、`agent/tools/` 和 `demo/DemoCatalogService` 下的回答交付类；新增项为 `InvalidAnswerFormatException$Reason.class` 与 `SourceAnswerTool$Notice.class`。检索、模型、mapper、resources、迁移及依赖没有变化。两JAR SHA-256分别为 `a1f9aa40dc9e161b28f310860678b6ce6e97e621c2528b1fb72318189e83dcac` 和 `080847e9ece31e323dea993a4d0ed7eb74ff4c5cdf8e09aaa4376ec5122fe6ee`。本轮实际构建的HEAD JAR与repair2的 `BOOT-INF/lib/` 清单逐名、逐字节比较：各有149个依赖JAR文件，新增、缺少、内容不同均为0。
- 当前12-08提示词仍与repair2配套，本轮不改助手提示词；12-05的模型间隔设置也保留。前端仍保留 `e055ccc`，不构建、不发布前端，也不切换 `current`。
- 新标签沿用 `exobrain:<构建日YYYYMMDD>-<JAR_SHA256前12位>` 规则；构建日和短哈希由实际产物产生，不预填未来新JAR哈希。新镜像revision label固定为源码完整哈希 `0a6b6b9a15975766a62cc4668b474fc9002ccd6a`。待填：新标签 `________`；完整JAR SHA-256 `________`；镜像ID/架构 `________`。
- 续做11-S2先按第2节核对12-10现网身份与配置预期，任何不符就停止报告。新SPI SHA-256预期为 `1262cc628f1e24d242f92c127a9f541b7c9c67cc0f5aaac4a7ebb5471bb0b222`，同时记录现场旧SPI `8da544ffa38ca47c3d4b2269b4b4abee5f9b3dbc2e1235cbc0c737ce692a9432`。

### main 的提交清单与范围

本地执行 `git log main --since='2026-11-15 00:00:00 +0800' --reverse --date=short --format='%h %ad %s'`，列出 **11-14 之后**进入当前 main 的全部提交：

```text
8730b02 2026-11-17 Redesign the frontend into an engineering-dossier split workbench
71e8617 2026-11-17 Make AddressFailoverSelectorTest latency and cache TTL checks deterministic
e5602aa 2026-11-17 Update DocAsk brand mark to geometric D-prism logo
e055ccc 2026-11-17 Remove template pills, decorative numbering, and AI-style phrasing across UI
7d6c23e 2026-11-29 Add the rerank and hybrid retrieval task briefs, the agent rules and a local env loader
f703665 2026-11-29 Record the rerank provider contract from live probes
fd938c2 2026-11-29 Draft the rerank design and contract changes
472ac6b 2026-11-30 Pin the disabled-path envelope bytes before adding rerank
944c1a1 2026-11-30 Add cross-encoder rerank with whole-batch fallback and score refusal
7590027 2026-11-30 Record the accepted rerank design and the implementation results
98075fe 2026-11-30 Run the paired vector and rerank evaluation on the SiliconFlow index
c48d362 2026-11-30 Calibrate the refusal thresholds on the dev split
2f8e156 2026-11-30 Evaluate the frozen refusal thresholds once on the test split
fff2987 2026-11-30 Record the rerank and refusal switch decisions
ba00ef9 2026-11-30 Freeze the v2 corpus and question set for hybrid retrieval
d9c7fbc 2026-11-30 Clarify an ambiguous paraphrase question and re-freeze the v2 set
ac99e9b 2026-11-30 Add database-side keyword search for chunk text
ef81ce9 2026-11-30 Add hybrid keyword and vector retrieval with RRF fusion
84c6604 2026-11-30 Record the hybrid retrieval design and contract changes
aa0e269 2026-11-30 Run the four-way vector, hybrid and rerank evaluation on the v2 set
c8d3d17 2026-12-01 Record the hybrid decision and withdraw the score threshold rollout
```

另查 11-14 当天的 `f653235`（中转地址切换）、`93cfeeb`（调用期限/安全重试）、`51c2abe`（原文交付/覆盖约束）、`76957f7`（租约/步数边界）、`486dbf8`（分块前进修复）、`37013a1`（评测判据）、`208ca37`（v10资料/记录）、`42acdef`（地址切换说明）。其中原文交付、期限、分块等生产事实以第17节/11-11记录为据，不把提交日期晚于打包日期误读成这些修复都没在旧生产产物中。

以这批代码末端 **`42acdef` 为源码比较锚点**，`git log --format='%h %s' 42acdef..c8d3d17 -- jchatmind/src/main` 得到四项生产代码变化，本次会一并打进 JAR：

| 提交 | 后端变化及上线影响 |
| --- | --- |
| `71e8617` | 地址探测/缓存时间改为可注入 `LongSupplier`；原公有构造器仍传 `System::nanoTime`，默认运行逻辑保持；同时使测试确定化 |
| `944c1a1` | 复用 KB 绑定向量模型的 OpenAI 兼容接入重排；全候选单次请求、3000 ms、不重试、整批校验/降级；信封增加可空 ranking/hit.rerankScore；具有可选拒答能力但本次不启用阈值 |
| `ac99e9b` | 关键词 SQL Mapper、可空 keywordScore；数据库10迁移提供正文生成列/GIN/分词函数；09迁移删除 ivfflat，精确召回候选 |
| `ef81ce9` | KB+活动 revision 内关键词与向量 RRF 融合、状态/安全降级、hybrid 开关；legacy 不走关键词路 |

其余上述提交为文档、评测、校准、测试或前端，不另行导入冻结语料/运行资产到生产。

### 12-08 已上线的回答交付补丁

以下三个改代码提交已通过12-08逐轮补丁发布到现网，本次随固定提交的完整JAR一并交付，避免回到旧完整JAR而丢失回答交付修复：

| 提交 | 本次完整JAR包含的现网修复 |
| --- | --- |
| `042e09b` | 公开回答由模型按本轮证据生成；服务端核对 `{{cite:完整citationId}}`、来源权限/身份、原文锚点和实际使用来源，再生成引用编号；不合法时最多修正一次，之后回退到明确的原文参考 |
| `45845bd` | 将格式拒绝原因细分并提供受限的修正指导；只整理已验证来源，防止无效来源或坏引用在重试中被掩盖 |
| `0a6b6b9` | clarify、out_of_scope、unsupported_action三种互斥固定提示不检索；公开事件写入受控错误码 |

12-08的 `1adac3d`、`48cb784` 只增加交付记录，不改变代码。实际执行 `git log --format='%h %s' c8d3d17..0a6b6b9 -- jchatmind/src/main` 与 `git diff --stat c8d3d17 0a6b6b9 -- jchatmind/src/main`，原样输出如下：

```text
0a6b6b9 Handle unrelated requests with bounded notices and visible repair codes
45845bd Make answer delivery repairs specific and preserve valid answers
042e09b Restore generated public answers with verified source bindings
```

```text
 .../jchatmind/agent/GroundedAnswerAssembler.java   |  70 ++++++++++++
 .../agent/InvalidAnswerFormatException.java        |  52 +++++++++
 .../java/com/kama/jchatmind/agent/JChatMind.java   | 118 +++++++++++++++------
 .../jchatmind/agent/tools/SourceAnswerTool.java    |  27 +++--
 .../kama/jchatmind/demo/DemoCatalogService.java    |   2 +-
 5 files changed, 225 insertions(+), 44 deletions(-)
```

### 保留现网前端 e055ccc 的接口核对

11-S1返工重新核对整个main源码变更，不以不存在的路径退出0作为接口未变证据。实际执行 `git diff --stat 42acdef c8d3d17 -- jchatmind/src/main`，14个文件清单原样如下（没有读取 `ui/` 文件）：

```text
 .../kama/jchatmind/mapper/ChunkBgeM3Mapper.java    |  13 ++
 .../kama/jchatmind/models/ModelRuntimeService.java | 105 ++++++++++++++
 .../com/kama/jchatmind/models/RerankException.java |  24 ++++
 .../com/kama/jchatmind/models/RerankResult.java    |  26 ++++
 .../models/net/AddressFailoverSelector.java        |  13 +-
 .../jchatmind/retrieval/RetrievalEnvelope.java     |  20 ++-
 .../com/kama/jchatmind/retrieval/RetrievalHit.java |  19 ++-
 .../kama/jchatmind/retrieval/RetrievalRanking.java |  64 +++++++++
 .../jchatmind/retrieval/RetrievalServiceImpl.java  | 152 ++++++++++++++++++---
 .../jchatmind/retrieval/RetrievalSettings.java     |  50 ++++++-
 .../com/kama/jchatmind/retrieval/RrfFusion.java    |  54 ++++++++
 .../com/kama/jchatmind/retrieval/ScoredChunk.java  |  13 +-
 jchatmind/src/main/resources/application.yaml      |  11 ++
 .../src/main/resources/mapper/ChunkBgeM3Mapper.xml |  36 ++++-
 14 files changed, 572 insertions(+), 28 deletions(-)
```

清单没有controller、DTO、SSE相关文件；SSE实际代码是 `controller/SseController.java`、`service/SseService.java`、`service/impl/SseServiceImpl.java`、`message/SseMessage.java`，不存在独立的sse目录。以下第一条仅用存在的路径，实际退出0、无差异；第二条用于核对新增的工具信封字段：

```powershell
git diff --exit-code 42acdef c8d3d17 -- jchatmind/src/main/java/com/kama/jchatmind/controller jchatmind/src/main/java/com/kama/jchatmind/auth jchatmind/src/main/java/com/kama/jchatmind/demo jchatmind/src/main/java/com/kama/jchatmind/execution jchatmind/src/main/java/com/kama/jchatmind/runs jchatmind/src/main/java/com/kama/jchatmind/ingestion jchatmind/src/main/java/com/kama/jchatmind/citation jchatmind/src/main/java/com/kama/jchatmind/model/request jchatmind/src/main/java/com/kama/jchatmind/model/response jchatmind/src/main/java/com/kama/jchatmind/model/dto jchatmind/src/main/java/com/kama/jchatmind/model/vo jchatmind/src/main/java/com/kama/jchatmind/service/SseService.java jchatmind/src/main/java/com/kama/jchatmind/service/impl/SseServiceImpl.java jchatmind/src/main/java/com/kama/jchatmind/message/SseMessage.java
git diff 42acdef c8d3d17 -- jchatmind/src/main/java/com/kama/jchatmind/retrieval/RetrievalEnvelope.java jchatmind/src/main/java/com/kama/jchatmind/retrieval/RetrievalHit.java
```

第二条显示工具信封 schemaVersion 仍为1，新增可空 `ranking`、`rerankScore`，原字段/旧构造器保留，null 不输出；不是新增或重命名 HTTP/SSE/引用接口。引用登记、公开精选投影、请求/响应 DTO、游客/账号路由和运行读取 API 均在第一条的无差异范围内。关闭两开关的历史字节测试来自 `472ac6b`；不声称本步又在历史生产 JAR 上执行。源码核对支持保留现网前端 e055ccc，实际兼容仍由11-S2冒烟验收。

12-02 实测 current 指向 `/opt/exobrain/releases/20261117-ui-e055ccc25eb1`。11-17 已发布过 `8730b02`、`e5602aa`、`e055ccc` 三次前端；用户提供的 `git diff e055ccc c8d3d17 -- ui` 为空。本次**保留现网前端 e055ccc，不构建、不发布前端，也不切 current**；本轮不读取 ui/。

对 `c8d3d17..0a6b6b9` 再做同范围接口核对：controller、auth、execution、runs、ingestion、citation、请求/响应 DTO、VO及实际SSE文件均 `git diff --exit-code` 退出0、无差异。唯一触及的 `DemoCatalogService` 变化只改了 `sourceAnswer` 展示说明：

```powershell
git diff --exit-code c8d3d17 0a6b6b9 -- jchatmind/src/main/java/com/kama/jchatmind/controller jchatmind/src/main/java/com/kama/jchatmind/auth jchatmind/src/main/java/com/kama/jchatmind/execution jchatmind/src/main/java/com/kama/jchatmind/runs jchatmind/src/main/java/com/kama/jchatmind/ingestion jchatmind/src/main/java/com/kama/jchatmind/citation jchatmind/src/main/java/com/kama/jchatmind/model/request jchatmind/src/main/java/com/kama/jchatmind/model/response jchatmind/src/main/java/com/kama/jchatmind/model/dto jchatmind/src/main/java/com/kama/jchatmind/model/vo jchatmind/src/main/java/com/kama/jchatmind/service/SseService.java jchatmind/src/main/java/com/kama/jchatmind/service/impl/SseServiceImpl.java jchatmind/src/main/java/com/kama/jchatmind/message/SseMessage.java
git diff c8d3d17 0a6b6b9 -- jchatmind/src/main/java/com/kama/jchatmind/demo/DemoCatalogService.java
```

```diff
-new PublicTool("sourceAnswer", "展示本轮检索到的完整资料原文与来源编号。", ToolType.FIXED),
+new PublicTool("sourceAnswer", "根据本轮资料生成答案，附可核对的原文来源与引用编号。", ToolType.FIXED),
```

没有HTTP/SSE/引用接口变化。12-08已在现网浏览器验证新生成回答可在 `e055ccc` 前端正常显示；本轮继续保留该前端，不读取 `ui/`。

现有 Build/热升级说明不要求先推送 Git 远端；status 第3节曾把推送 `exobrain` 和触发 CI 作为单独获准的动作。**用户决定项：是否另行授权上线前推送 exobrain/main（可能触发CI）**。本手册不包含推送命令，11-S1不推；若另有外部流程要求推送才能取源码，停下等用户决定，不自行推送。

## 2. 11-S2 只读预检与待填现值

执行人：11-S2 执行人查询，主负责人核对；预计 5～10 分钟。此节读完、填完并通过后才进入停写。这里只给查询，不代表11-S1已经读取服务器。

本轮新stage须首次执行 TASK11_PREFLIGHT 一次（它独占创建目录），随后立即执行 TASK11_PREFLIGHT_RESUME补记SPI、bootclasspath和故障切换变量名。历史stage `/opt/exobrain/release-staging/rag-c8d3d17` 是12-02回执目录；本手册的命令、脚本和说明均不再读写或删除它。所有镜像/环境JSON仅在脚本内存解析，不打印全量inspect、compose或私有配置。两块完成后，只比较这两个预检块实际输出或写入回执的值：镜像标签、镜像ID、app JAR哈希、current、SPI哈希、唯一bootclasspath项和四个故障切换变量名；续做块自行断言health为healthy。任何这些必比对项不同都停止并报告，不进入数据库变更、备份或停写。

12-10只读回执中的必比对参考值：镜像 `exobrain:20261208-repair2-080847e9ece3`、ID `sha256:7aeb1fbd6795e7b075d4fe4a36e743d891de9c8f2cac52ac5a50251a27addbfb`、app JAR `080847e9ece31e323dea993a4d0ed7eb74ff4c5cdf8e09aaa4376ec5122fe6ee`、SPI `8da544ffa38ca47c3d4b2269b4b4abee5f9b3dbc2e1235cbc0c737ce692a9432`、current=`/opt/exobrain/releases/20261117-ui-e055ccc25eb1`。JAVA_TOOL_OPTIONS中唯一bootclasspath项为 `-Xbootclasspath/a:/app/failover-spi.jar`；四个故障切换变量名为 `APP_MODELS_FAILOVER_HOSTS`、`APP_MODELS_FAILOVER_PORT`、`APP_MODELS_FAILOVER_PROBE_TIMEOUT_MS`、`APP_MODELS_FAILOVER_CACHE_MS`，hosts值不输出、不写回执。`TASK11_PREFLIGHT`中的`df -h .`输出可用空间不足5G时停止，不进入第4节备份；磁盘估计必须能容纳数据库、文档和旧镜像备份。

12-10参考值但不参与比较、也不因此停止：可用内存878 MB、exobrain tag数24、RestartCount=0、StartedAt=`2026-12-08T09:24:37Z`、端口443/探测超时800ms/缓存30000ms。故障切换日志由第7节`failover.sh`检查；第2节不检查日志。除上文明确列出的可观察字段、health断言和磁盘阈值外，不为快照中其它值添加预检停点。

```bash
bash <<'TASK11_PREFLIGHT'
set -euo pipefail
cd /opt/exobrain
umask 077
mkdir -p release-staging
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
mkdir "$TASK11_STAGE"
TASK11_APP_CID=$(docker compose ps -a -q app)
test -n "$TASK11_APP_CID"
docker compose ps
docker inspect --format '{{.Config.Image}}' "$TASK11_APP_CID" > "$TASK11_STAGE/previous-image.txt"
docker inspect --format '{{.Image}}' "$TASK11_APP_CID" > "$TASK11_STAGE/previous-image-id.txt"
docker exec "$TASK11_APP_CID" sha256sum /app/app.jar > "$TASK11_STAGE/previous-jar.sha256"
cat "$TASK11_STAGE/previous-image.txt" "$TASK11_STAGE/previous-image-id.txt" "$TASK11_STAGE/previous-jar.sha256"
readlink -f current > "$TASK11_STAGE/frontend-current.txt"
cat "$TASK11_STAGE/frontend-current.txt"
docker inspect --format '{{range .Mounts}}{{.Type}}{{"\t"}}{{if .Name}}{{.Name}}{{else}}-{{end}}{{"\t"}}{{.Destination}}{{"\t"}}{{.RW}}{{println}}{{end}}' "$TASK11_APP_CID" |
  LC_ALL=C sort | sed '/^$/d' > "$TASK11_STAGE/mounts-before.tsv"
cat "$TASK11_STAGE/mounts-before.tsv"
df -h .
TASK11_PREFLIGHT
```

### 续做第一块：复核原回执并补记 SPI

本块紧随首次TASK11_PREFLIGHT执行，可重跑；本轮刚写入的五份回执必须存在且与现网逐字节一致，任何不一致都停止报告。不要清理 `/tmp` 的app-failover*.jar或failover-build*/，也不删旧镜像。预期旧SPI为 `8da544ffa38ca47c3d4b2269b4b4abee5f9b3dbc2e1235cbc0c737ce692a9432`；hosts值不记录。故障切换日志由第7节`failover.sh`检查。

```bash
bash <<'TASK11_PREFLIGHT_RESUME'
set -euo pipefail
set -C
cd /opt/exobrain
umask 077
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -d "$TASK11_STAGE"
TASK11_RECEIPT_TMP=$(mktemp)
trap 'rm -f -- "$TASK11_RECEIPT_TMP"' EXIT
task11_record() {
  cat >| "$TASK11_RECEIPT_TMP"
  if [ -e "$TASK11_STAGE/$1" ]; then
    cmp -- "$TASK11_RECEIPT_TMP" "$TASK11_STAGE/$1"
  else
    cat "$TASK11_RECEIPT_TMP" > "$TASK11_STAGE/$1"
  fi
}
for TASK11_NAME in previous-image.txt previous-image-id.txt previous-jar.sha256 frontend-current.txt mounts-before.tsv; do
  test -s "$TASK11_STAGE/$TASK11_NAME"
done
TASK11_APP_CID=$(docker compose ps -a -q app)
test -n "$TASK11_APP_CID"
test "$(docker inspect --format '{{.State.Health.Status}}' "$TASK11_APP_CID")" = healthy
docker inspect --format '{{.Config.Image}}' "$TASK11_APP_CID" | task11_record previous-image.txt
docker inspect --format '{{.Image}}' "$TASK11_APP_CID" | task11_record previous-image-id.txt
docker exec "$TASK11_APP_CID" sha256sum /app/app.jar | task11_record previous-jar.sha256
readlink -f current | task11_record frontend-current.txt
docker inspect --format '{{range .Mounts}}{{.Type}}{{"\t"}}{{if .Name}}{{.Name}}{{else}}-{{end}}{{"\t"}}{{.Destination}}{{"\t"}}{{.RW}}{{println}}{{end}}' "$TASK11_APP_CID" |
  LC_ALL=C sort | sed '/^$/d' | task11_record mounts-before.tsv
printf 'PASS: five previous receipts\n'
docker exec "$TASK11_APP_CID" sha256sum /app/failover-spi.jar | task11_record previous-spi.sha256
TASK11_ENV_SUMMARY=$(python3 - "$TASK11_APP_CID" <<'TASK11_RESUME_PY'
import json, re, shlex, subprocess, sys
try:
    raw = subprocess.check_output(['docker', 'inspect', '--format', '{{json .Config.Env}}', sys.argv[1]], stderr=subprocess.PIPE)
    env = json.loads(raw)
    assert isinstance(env, list) and all(isinstance(x, str) and '=' in x for x in env)
    pairs = [x.split('=', 1) for x in env]
    assert len({x[0] for x in pairs}) == len(pairs)
    options = [x for x in shlex.split(dict(pairs).get('JAVA_TOOL_OPTIONS', '')) if x.startswith('-Xbootclasspath')]
    assert options == ['-Xbootclasspath/a:/app/failover-spi.jar']
    names = sorted(k for k, v in pairs if k.startswith('APP_MODELS_FAILOVER_'))
    assert all(re.fullmatch(r'[A-Z0-9_]+', k) for k in names)
    print(options[0])
    for name in names:
        print(name)
except Exception:
    sys.exit('STOP: failover environment check failed')
TASK11_RESUME_PY
)
printf '%s\n' "$TASK11_ENV_SUMMARY" | head -n 1 | task11_record previous-bootclasspath.txt
printf '%s\n' "$TASK11_ENV_SUMMARY" | tail -n +2 | task11_record previous-failover-env-names.txt
printf 'PASS: SPI, bootclasspath and failover environment name receipts\n'
TASK11_PREFLIGHT_RESUME
```

本次固定发布记录目录为 `/opt/exobrain/release-staging/rag-0a6b6b9`（仓库外）；首次预检以mkdir独占创建，紧接着执行可重跑补充块，任何回执都不覆盖。历史目录 `/opt/exobrain/release-staging/rag-c8d3d17` 仅保留12-02记录，手册不从中读写或删除。两个预检块内的命令除stage路径外保持原样；预期值由上面的12-10回执对照说明约束。执行人需核对 `previous-image.txt`、`previous-image-id.txt`、`previous-jar.sha256`、`frontend-current.txt`、`previous-spi.sha256`、`previous-bootclasspath.txt`、`previous-failover-env-names.txt` 及首块输出；SPI/bootclasspath/变量名、容器状态、资源和current任何不符均停止，不覆盖或修补回执。hosts值不记录。后续块自己重设TASK11_STAGE，不依赖上一个bash子进程的变量。记录目录和数据备份目录不同，文件不进Git。首次预检要求repair2 app正在运行且健康，才能docker exec核对旧JAR；之后的配置检查可在停止状态运行。容器查询统一用 `docker compose ps -a -q app`，不会把已停止容器当不存在。

挂载摘要只输出类型、卷名、容器目标路径、RW布尔值（true=读写、false=只读），不含绑定源目录或环境；LC_ALL=C排序后与第7节新容器摘要逐字节比较，不能再次把Mounts数组排列变化判成数据变化（11-12教训）。勿把全量环境、密钥或私有compose内容写入公共报告。

下列 SQL 通过现有数据库服务的本地 psql 执行（角色名 `exobrain`、库名 `exobrain` 是 deploy 约定，11-S2先核对；现值不同停止确认）。不经任何远端数据库地址，不把口令放命令行：

```bash
cd /opt/exobrain
docker compose exec -T postgres psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 -P pager=off <<'SQL'
BEGIN READ ONLY;
SELECT extversion AS pgvector_version FROM pg_extension WHERE extname = 'vector';
SELECT datcollate, datctype, datlocprovider
FROM pg_database WHERE datname = current_database();
SELECT count(*) AS chunk_rows, sum(octet_length(content)) AS content_bytes,
       pg_total_relation_size('public.chunk_bge_m3') AS table_and_index_bytes
FROM public.chunk_bge_m3;
SELECT indexname, indexdef FROM pg_indexes
WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3' ORDER BY indexname;
SELECT indexname, indexdef FROM pg_indexes
WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3'
  AND indexdef ~* 'USING[[:space:]]+ivfflat([[:space:]]|$)' ORDER BY indexname;
SELECT count(*) AS ivfflat_count FROM pg_indexes
WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3'
  AND indexdef ~* 'USING[[:space:]]+ivfflat([[:space:]]|$)';
DO $$ BEGIN
  IF (SELECT count(*) FROM pg_indexes
      WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3'
        AND indexdef ~* 'USING[[:space:]]+ivfflat([[:space:]]|$)') <> 1
     OR NOT EXISTS (SELECT 1 FROM pg_indexes
        WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3'
          AND indexdef ~* 'USING[[:space:]]+ivfflat([[:space:]]|$)'
          AND indexname = 'idx_chunk_bge_m3_embedding') THEN
    RAISE EXCEPTION 'STOP: expected exactly one ivfflat index named idx_chunk_bge_m3_embedding';
  END IF;
END $$;
COMMIT;
SQL
```

ivfflat预检必须恰好1条，且名字为 `idx_chunk_bge_m3_embedding`；0条、多条或异名都停止报告，不临场改DROP对象。上方DO只读系统目录，不执行DDL；不满足即抛错，psql因ON_ERROR_STOP非0退出，不进入备份/迁移。

这里只查询允许上线的 KB 绑定、模型协议/名称与端点是否匹配，不取 `encrypted_api_key` 或解密值。两个公开库必须是已发布 `body-v1` revision，绑定的模型是可用的 OpenAI 协议、SiliconFlow `BAAI/bge-m3`、1024维。Java重排复用这一绑定的端点和已加密凭据，请求 `/rerank`、模型 `BAAI/bge-reranker-v2-m3`；不读取评测用 `EXOBRAIN_EVAL_RERANK_API_KEY`。凭据可否调用重排由第7节真实 Java 冒烟确认，不能凭离线 Python 结果认定。

### 独立只读保全复查（首次基线及09/10/启动后共用）

此块**不含ivfflat断言、不读search_tsv、不要求app运行**；PostgreSQL保持运行即可。公开库ID在首次停机前从现有公开目录接口取：`/api/demo/knowledge-bases` 的 `data.knowledgeBases[].id` 是DemoCatalogService依据当前公开白名单投影的库ID，不能把全部knowledge_base行当公开库。只提取ID，并由本地psql校验恰好两个不同UUID；不取模型密钥列，不保存Cookie。后续停机期间复用已落盘的两库ID，不再请求app。

首次预检时执行下面的准备块一次，生成只读SQL和复查脚本；已有文件不覆盖：

```bash
bash <<'TASK11_PRESERVE_SETUP'
set -euo pipefail
set -C
cd /opt/exobrain
umask 077
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -d "$TASK11_STAGE"
TASK11_PUBLIC_JSON=$(curl --fail --silent --show-error 'https://docask.sharmoon.cc.cd/api/demo/knowledge-bases')
docker compose exec -T postgres psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 -qAt \
  -v public_catalog="$TASK11_PUBLIC_JSON" <<'SQL' > "$TASK11_STAGE/public-kb-ids.csv"
BEGIN READ ONLY;
WITH ids AS (
  SELECT (item ->> 'id')::uuid AS id
  FROM jsonb_array_elements(:'public_catalog'::jsonb #> '{data,knowledgeBases}') AS item
)
SELECT CASE WHEN count(*) = 2 AND count(DISTINCT id) = 2
       THEN string_agg(id::text, ',' ORDER BY id::text COLLATE "C")
       ELSE NULL END FROM ids;
COMMIT;
SQL
test -s "$TASK11_STAGE/public-kb-ids.csv"
test -n "$(cat "$TASK11_STAGE/public-kb-ids.csv")"
printf 'Public KB IDs: %s\n' "$(cat "$TASK11_STAGE/public-kb-ids.csv")"
cat > "$TASK11_STAGE/preserve.sql" <<'TASK11_PRESERVE_SQL'
BEGIN ISOLATION LEVEL REPEATABLE READ READ ONLY;
SELECT 'CHUNK_ROWS', count(*) FROM public.chunk_bge_m3;
SELECT 'KB_ACTIVE', k.id, s.active_revision_id, s.active_index_version, count(c.id)
FROM knowledge_base k LEFT JOIN exobrain_kb_index_state s ON s.kb_id = k.id
LEFT JOIN chunk_bge_m3 c ON c.kb_id = k.id
  AND c.revision_id IS NOT DISTINCT FROM s.active_revision_id
GROUP BY k.id, s.active_revision_id, s.active_index_version ORDER BY k.id;
SELECT 'PUBLIC_DOCUMENT', d.kb_id, d.id, d.filename, c.source_hash, count(c.id)
FROM document d JOIN exobrain_kb_index_state s ON s.kb_id = d.kb_id
JOIN chunk_bge_m3 c ON c.doc_id = d.id AND c.kb_id = d.kb_id
  AND c.revision_id = s.active_revision_id
WHERE d.kb_id = ANY(string_to_array(:'public_kb_ids', ',')::uuid[])
GROUP BY d.kb_id, d.id, d.filename, c.source_hash
ORDER BY d.kb_id, d.id, c.source_hash COLLATE "C";
SELECT 'PRIVATE_DOCUMENT', d.kb_id, d.id, count(c.id)
FROM document d LEFT JOIN exobrain_kb_index_state s ON s.kb_id = d.kb_id
LEFT JOIN chunk_bge_m3 c ON c.doc_id = d.id AND c.kb_id = d.kb_id
  AND c.revision_id IS NOT DISTINCT FROM s.active_revision_id
WHERE NOT (d.kb_id = ANY(string_to_array(:'public_kb_ids', ',')::uuid[]))
GROUP BY d.kb_id, d.id ORDER BY d.kb_id, d.id;
SELECT 'KB_EMBEDDING', k.id, b.model_id, m.protocol, m.provider_model, m.dimensions, m.enabled,
       md5(m.base_url) AS endpoint_fingerprint,
       (rtrim(m.base_url, '/') = 'https://api.siliconflow.cn/v1') AS expected_endpoint
FROM knowledge_base k LEFT JOIN exobrain_kb_embedding b ON b.kb_id = k.id
LEFT JOIN exobrain_model m ON m.id = b.model_id ORDER BY k.id;
COMMIT;
TASK11_PRESERVE_SQL
cat > "$TASK11_STAGE/preserve.sh" <<'TASK11_PRESERVE_SCRIPT'
#!/usr/bin/env bash
set -euo pipefail
set -C
cd /opt/exobrain
umask 077
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
TASK11_PHASE=${1:?expected baseline, after-09, after-10 or after-start}
case "$TASK11_PHASE" in baseline|after-09|after-10|after-start) ;; *) exit 1 ;; esac
test -s "$TASK11_STAGE/public-kb-ids.csv"
test -f "$TASK11_STAGE/preserve.sql"
docker compose exec -T postgres psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 -qAt \
  -F $'\t' -P null='<NULL>' -v public_kb_ids="$(cat "$TASK11_STAGE/public-kb-ids.csv")" \
  < "$TASK11_STAGE/preserve.sql" > "$TASK11_STAGE/preserve-${TASK11_PHASE}.tsv"
test -s "$TASK11_STAGE/preserve-${TASK11_PHASE}.tsv"
if [ "$TASK11_PHASE" = baseline ]; then
  cat "$TASK11_STAGE/preserve-baseline.tsv"
elif cmp -s -- "$TASK11_STAGE/preserve-baseline.tsv" "$TASK11_STAGE/preserve-${TASK11_PHASE}.tsv"; then
  printf 'Preservation %s: identical to baseline\n' "$TASK11_PHASE"
elif [ "$TASK11_PHASE" != after-start ]; then
  # 09/10后app停止，仍要求逐字节一致。
  cmp -- "$TASK11_STAGE/preserve-baseline.tsv" "$TASK11_STAGE/preserve-${TASK11_PHASE}.tsv"
  exit 1
else
  # diff退出1表示确有差异，是下面分流的输入，不让set-e提前结束。
  TASK11_DIFF_STATUS=0
  diff -u -- "$TASK11_STAGE/preserve-baseline.tsv" "$TASK11_STAGE/preserve-after-start.tsv" || TASK11_DIFF_STATUS=$?
  test "$TASK11_DIFF_STATUS" -eq 1
  # 私有库记录可随用户操作新增、删除或改动；只保护两个公开库的数据。
  for TASK11_SIDE in baseline after-start; do
    awk -F '\t' -v public_ids="$(cat "$TASK11_STAGE/public-kb-ids.csv")" '
      BEGIN { n=split(public_ids, ids, ","); for (i=1; i<=n; i++) public_kb[ids[i]]=1; }
      $1 == "CHUNK_ROWS" || $1 == "PRIVATE_DOCUMENT" { next; }
      $1 == "KB_ACTIVE" && !($2 in public_kb) { next; }
      $1 == "KB_EMBEDDING" && !($2 in public_kb) { next; }
      { print; }
    ' "$TASK11_STAGE/preserve-${TASK11_SIDE}.tsv" > "$TASK11_STAGE/preserve-${TASK11_SIDE}-protected.tsv"
  done
  if cmp -s -- "$TASK11_STAGE/preserve-baseline-protected.tsv" "$TASK11_STAGE/preserve-after-start-protected.tsv"; then
    printf '%s\n' 'STOP_REPORT_ONLY: only total count or private KB/document/binding rows were added, removed or changed; do not roll back.' >&2
    exit 20
  fi
  printf '%s\n' 'ROLLBACK_REQUIRED: public documents/public KB active revision/public KB vector binding changed; follow section 8.' >&2
  exit 21
fi
TASK11_PRESERVE_SCRIPT
bash -n "$TASK11_STAGE/preserve.sh"
bash "$TASK11_STAGE/preserve.sh" baseline
TASK11_PRESERVE_SETUP
```

PUBLIC_DOCUMENT只含这两个公开库活动revision内的文档id、filename、source_hash和chunk数；PRIVATE_DOCUMENT只含KB/document ID和计数，不列私有文件名/正文；KB_ACTIVE覆盖所有库，未发布库显示NULL及legacy范围计数。绑定记录只选非密钥列，端点只记指纹和是否符合预期，不输出私有URL。基线的公开文档数/哈希还须与已知13份来源和第7节gold核对。

本节只执行baseline；after-09、after-10和after-start的实际命令分别放在第5节09后、第5节10后和第7节启动核对中，**每阶段只执行一次**，不得提前跑或再次创建同名回执。09/10后app停止，必须与基线完全一致。after-start新app已可接收私有库上传、创建和删除库，若不一致，脚本先打印完整diff（不含私有文件名/正文），再分流：仅CHUNK_ROWS、PRIVATE_DOCUMENT、私有KB_ACTIVE、私有KB_EMBEDDING的新增、删除或改动时退出20，**停下报告、不回滚**；受保护的只有PUBLIC_DOCUMENT、两个公开库的KB_ACTIVE和KB_EMBEDDING，这三类有差异时退出21，**按第8节回滚**。退出0才直接继续冒烟，不能把20当作放行。

仅比较库/索引来源和模型绑定，不比较聊天/运行行；私有库绑定不纳入after-start回滚判断。**退出20后，主负责人看完已打印的diff并同意，才从第7节「再次完整执行第2节的TASK11_OVERRIDES覆盖检查块」接着往下；不重跑after-start，也不覆盖它的回执。** 精选仅按第7节验证能列出、原文能打开，**不要求前后逐字节相同**。不要重跑本节首次的ivfflat预检SQL。

私有配置现值只读提取 `app.retrieval` 的允许项；下面适用于现有块式 YAML（app顶层、子键2空格）。若用流式、锚点、额外配置导入或别的缩进，停止用此提取结果作决定，改由运维在受限环境解析，仍只抄允许项：

```bash
bash <<'TASK11_OVERRIDES'
set -euo pipefail
cd /opt/exobrain
TASK11_APP_CID=$(docker compose ps -a -q app)
test -n "$TASK11_APP_CID"
awk '
  /^app:[[:space:]]*$/ {ina=1; next}
  ina && /^[^[:space:]#]/ {ina=0; inr=0}
  ina && /^  retrieval:[[:space:]]*$/ {inr=1; print; next}
  inr && /^  [^[:space:]#]/ {inr=0}
  inr && /^[[:space:]]+(top-k|max-distance|rerank|hybrid|enabled|model|candidate-k|min-score|timeout-ms|keyword-k|rrf-k):/ {
    sub(/[[:space:]]*#.*/, ""); print
  }
' secrets/application-prod.yaml
docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$TASK11_APP_CID" |
  awk '/^APP_RETRIEVAL_/ {print}'
docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$TASK11_APP_CID" |
  awk '/^JAVA_TOOL_OPTIONS=/ {
    sub(/^JAVA_TOOL_OPTIONS=/, ""); n=split($0, items, /[[:space:]]+/);
    for (i=1; i<=n; i++) if (index(items[i], "app.retrieval")) print "JAVA_TOOL_OPTIONS item: " items[i]
  }'
docker inspect --format '{{println .Path}}{{range .Args}}{{println .}}{{end}}' "$TASK11_APP_CID" |
  awk '{
    n=split($0, items, /[[:space:]]+/);
    for (i=1; i<=n; i++) if (index(items[i], "app.retrieval")) print "Path/Args item: " items[i]
  }'
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -d "$TASK11_STAGE"
umask 077
set -C
TASK11_RECEIPT_TMP=$(mktemp)
trap 'rm -f -- "$TASK11_RECEIPT_TMP"' EXIT
task11_record() {
  cat >| "$TASK11_RECEIPT_TMP"
  if [ -e "$TASK11_STAGE/$1" ]; then
    cmp -- "$TASK11_RECEIPT_TMP" "$TASK11_STAGE/$1"
  else
    cat "$TASK11_RECEIPT_TMP" > "$TASK11_STAGE/$1"
  fi
}
TASK11_JSON_KEYS=$(python3 - "$TASK11_APP_CID" <<'TASK11_JSON_KEYS_PY'
import json, re, subprocess, sys
def pairs(items):
    obj = {}
    for key, value in items:
        if key in obj:
            raise ValueError('duplicate key')
        obj[key] = value
    return obj
def invalid_constant(value):
    raise ValueError('invalid JSON constant')
try:
    raw = subprocess.check_output(['docker', 'inspect', '--format', '{{json .Config.Env}}', sys.argv[1]], stderr=subprocess.PIPE)
    env = json.loads(raw)
    assert isinstance(env, list) and all(isinstance(x, str) for x in env)
    values = [x.split('=', 1)[1] for x in env if x.startswith('SPRING_APPLICATION_JSON=')]
    assert len(values) <= 1
    if not values:
        print('SPRING_APPLICATION_JSON: ABSENT')
    else:
        obj = json.loads(values[0], object_pairs_hook=pairs, parse_constant=invalid_constant)
        assert isinstance(obj, dict)
        paths = set()
        def walk(value, prefix):
            if isinstance(value, dict):
                for key, child in value.items():
                    path = prefix + '.' + key if prefix else key
                    paths.add(path)
                    walk(child, path)
            elif isinstance(value, list):
                for index, child in enumerate(value):
                    path = prefix + '.' + str(index)
                    paths.add(path)
                    walk(child, path)
        walk(obj, '')
        forbidden = any(re.sub(r'[.\-_]', '', p.lower()).startswith(('appretrieval', 'springconfig', 'springprofiles')) for p in paths)
        print('SPRING_APPLICATION_JSON: PRESENT')
        for path in sorted(paths):
            print(json.dumps(path, ensure_ascii=True))
        if forbidden:
            sys.exit('STOP: forbidden SPRING_APPLICATION_JSON key')
except Exception:
    sys.exit('STOP: invalid SPRING_APPLICATION_JSON or inspect result')
TASK11_JSON_KEYS_PY
) || { TASK11_STATUS=$?; printf '%s\n' "$TASK11_JSON_KEYS"; exit "$TASK11_STATUS"; }
printf '%s\n' "$TASK11_JSON_KEYS"
printf '%s\n' "$TASK11_JSON_KEYS" | task11_record spring-application-json-keys.txt
printf 'PASS: SPRING_APPLICATION_JSON key receipt\n'
TASK11_OVERRIDES
```

所有 `APP_RETRIEVAL_` 开头的变量都打印名字和值（这些是检索参数，不是密钥），覆盖Spring Boot去连字符的 `APP_RETRIEVAL_TOPK`、`APP_RETRIEVAL_RERANK_MINSCORE`，也保留带额外下划线的写法供核查。JAVA_TOOL_OPTIONS及.Path/.Args只输出含 `app.retrieval` 的项，其余内容不打印；若参数的值分在下一项、带空白或引号而不能据当前输出确定完整值，停止报告，不临场猜。SPRING_APPLICATION_JSON 只解析并输出排序后的键名，递归展开对象及数组（数组下标使用点号），不输出任何值；输出用 JSON 字符串转义键名以避免控制字符。`ABSENT` 表示“不存在”并通过，按新块输出仅 ASCII 的要求不用中文状态。非法 JSON、空值、非对象顶层、任何层级重复键均停止；键名转小写并去掉点、连字符、下划线后，以 appretrieval、springconfig、springprofiles 开头即停止报告。合法清单连同存在/缺失标记写入 spring-application-json-keys.txt，之后完整重跑必须 cmp 一致；这只证明键集合未变，不声称检查了或固定了模型/demo 的值。任一命令失败均停止。

缺项按固定源码默认值解释，私有文件、容器环境和启动参数的覆盖项逐项核对，不能只看一份YAML就认定有效值。若发现其它配置导入或无法确定优先级，停止报告，先补审手册。私有配置中的参数若已被改成与第6节不同的值，停下记录，不自行调参或顺带更改模型接入。

| 11-S2 待填项 | 本步状态 / 预期 |
| --- | --- |
| 查询时间、执行人、安装目录 | `________`，未查询 |
| 新发布stage与12-10现网身份比对 | stage=`/opt/exobrain/release-staging/rag-0a6b6b9`；必比对repair2标签/ID/app JAR/SPI、current、bootclasspath和4个变量名见第2节；health由续做块断言healthy；`df -h .`可用空间不足5G即停；内存/tag数/RestartCount/StartedAt及端口、超时、缓存数值只是12-10参考，不比较、不作为停点。主负责人12-10只读回执提供参考，本轮未连现网，11-S2仍须重新核对 |
| 当前镜像标签 / ID / JAR哈希 | `________`；按第1节12-10回执复核 |
| current 解析后的前端目录 | `________`；切换前后应一致 |
| pgvector版本、datcollate/datctype/provider | `________`；查pg_database，不用 `SHOW lc_ctype` |
| chunk全表行数N / 正文字节 / 表及索引大小 | `________`；包含历史revision，不能用150活动块替代全表N |
| chunk索引清单 / ivfflat数量及名称 / 09、10是否尚未执行 | `________`；ivfflat必须唯一且名为idx_chunk_bge_m3_embedding，否则停止 |
| 两公开库KB / 活动revision / 活动chunk数 | `________`；保全前后逐项对照 |
| 绑定端点/协议/模型/维度核对 | `________`；只记通过与否，不记凭据 |
| 私有检索配置/环境覆盖的逐项现值 | `________`；按第6节表核对 |
| 可用备份空间、迁移估时及停写窗口 | `________`；不足不开始停写 |

## 3. 构建与准备镜像（11-S2产物准备）

执行人：11-S2 执行人；预计 5～15 分钟（依缓存/传输，停写前完成）。主负责人核对提交、产物哈希和镜像身份。

采用 deploy/README 的 JDK21/Maven wrapper + 干净镜像上下文，只打后端。以下 Windows 命令从 `D:\Code\Java\JChatMind` 执行，每条涉及Java先load-env；`-Punit`采用当前确定性单元配置，是原Build选择器的现有替代入口，不执行模型示例或真实数据库检查：

```powershell
git diff --exit-code 0a6b6b9 HEAD -- jchatmind deploy
. .\scripts\load-env.ps1; Push-Location jchatmind; try { .\mvnw.cmd -Punit clean package; $task11BuildExit = $LASTEXITCODE } finally { Pop-Location }; if ($task11BuildExit -ne 0) { throw 'Backend package failed' }
```

第一条必须无差异；源码固定0a6b6b9，若本手册之后又改过后端，不继续。本轮已按此命令真实构建：669项测试，665通过、0失败、0错误、4跳过，BUILD SUCCESS；这是当前离线构建结果，不替代11-S2未来产物的实测记录。

本机只打JAR，服务器镜像的 `FROM` 取 `previous-image.txt`，本轮预期为 repair2。不要用deploy/Dockerfile构建本次镜像：它只放app.jar，缺失bootclasspath所需SPI；JVM对不存在的 `-Xbootclasspath/a` 文件不报错，会造成故障切换静默失效。以下块从仓库根执行，创建仓库外干净目录并复制为app.jar，所有哈希均小写。后续本机块沿用同一PowerShell会话的 `$task11Artifacts`；断开后从交付记录恢复这个路径，不重新选另一个JAR。

```powershell
. .\scripts\load-env.ps1; $task11Artifacts = Join-Path $env:TEMP ('jchatmind-release11-artifacts-' + [guid]::NewGuid().ToString('N')); New-Item -ItemType Directory -Path $task11Artifacts -ErrorAction Stop | Out-Null; Copy-Item -LiteralPath 'jchatmind/target/jchatmind-0.0.1-SNAPSHOT.jar' -Destination (Join-Path $task11Artifacts 'app.jar') -ErrorAction Stop
$task11JarSha = (Get-FileHash -Algorithm SHA256 (Join-Path $task11Artifacts 'app.jar')).Hash.ToLowerInvariant()
$task11JarShort = $task11JarSha.Substring(0, 12)
$task11NewImage = 'exobrain:' + (Get-Date -Format yyyyMMdd) + '-' + $task11JarShort
$task11Artifacts
$task11NewImage
$task11JarSha
```

### 从 app.jar 原样提取可重复构建的 SPI

下面 Python 3.7 标准库程序只含 ASCII。输出必须恰好是服务声明加5个class，不包含目录条目、manifest 或 FailoverDiagnostics.class；后者依赖 Spring/SLF4J，不能进入启动类路径。每条字节原样复制、禁止框架引用、固定排序/时间戳/权限并使用 ZIP_STORED，逐条核对 CRC 和字节；同一 app.jar 可重复得到同一 SPI 字节。

`git diff --exit-code c8d3d17 0a6b6b9 -- jchatmind/src/main/java/com/kama/jchatmind/models/net` 已退出0、无差异。本轮按下方提取程序对实际构建的JAR运行两次，SPI字节一致，SHA-256均为 `1262cc628f1e24d242f92c127a9f541b7c9c67cc0f5aaac4a7ebb5471bb0b222`；11-S2仍须对届时产物重复验证。

```powershell
. .\scripts\load-env.ps1; @'
import hashlib, pathlib, sys, zipfile
root = pathlib.Path(sys.argv[1])
prefix = 'BOOT-INF/classes/'
package = 'com/kama/jchatmind/models/net/'
names = ['META-INF/services/java.net.spi.InetAddressResolverProvider'] + [package + name for name in (
    'AddressFailoverSelector$CachedOrder.class',
    'AddressFailoverSelector$Probe.class',
    'AddressFailoverSelector.class',
    'FailoverAddressResolverProvider$FailoverResolver.class',
    'FailoverAddressResolverProvider.class',
)]
names = sorted(names)
with zipfile.ZipFile(str(root / 'app.jar')) as source:
    assert all(source.namelist().count(prefix + name) == 1 for name in names), 'missing or duplicate entry'
    data = {name: source.read(prefix + name) for name in names}
    assert all(b'org/springframework' not in raw and b'org/slf4j' not in raw for raw in data.values()), 'forbidden dependency'
    with zipfile.ZipFile(str(root / 'failover-spi.jar'), 'w', compression=zipfile.ZIP_STORED) as target:
        for name in names:
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            info.compress_type = zipfile.ZIP_STORED
            target.writestr(info, data[name])
    with zipfile.ZipFile(str(root / 'failover-spi.jar')) as target:
        assert target.namelist() == names and len(names) == 6, 'unexpected entry set'
        for name in names:
            assert target.getinfo(name).CRC == source.getinfo(prefix + name).CRC, 'CRC mismatch'
            assert target.read(name) == data[name], 'byte mismatch'
print('PASS: SPI entries=6; CRC and bytes match app.jar')
print('SPI_SHA256=' + hashlib.sha256((root / 'failover-spi.jar').read_bytes()).hexdigest())
'@ | & 'D:\Soft\Python\Anaconda5.3.0\python.exe' - $task11Artifacts
if ($LASTEXITCODE -ne 0) { throw 'SPI extraction failed' }
$task11SpiSha = (Get-FileHash -Algorithm SHA256 (Join-Path $task11Artifacts 'failover-spi.jar')).Hash.ToLowerInvariant()
$task11SpiSha
```

### 本机启动类路径检查

先写出单文件 Java 程序，再执行三种情况。它先解析 localhost 触发 resolver 初始化，再用 `Class.forName(..., false, null)` 验证启动类加载器；带 SPI 时要求 loader=null/active=true，其余两种要求 CLASS_NOT_FOUND。只在此子测试期间设置 localhost，并恢复原环境；本机检查不访问中转站。输出原样放进11-S2报告，不能用本轮11-S1输出代替未来产物的检查。

```powershell
. .\scripts\load-env.ps1; $task11Probe = Join-Path $task11Artifacts 'Task11BootProbe.java'; [IO.File]::WriteAllText($task11Probe, @'
import java.net.InetAddress;
public class Task11BootProbe {
    public static void main(String[] args) throws Exception {
        System.out.println("JVM_STARTED");
        InetAddress.getAllByName("localhost");
        try {
            Class<?> provider = Class.forName("com.kama.jchatmind.models.net.FailoverAddressResolverProvider", false, null);
            Object active = provider.getMethod("isActive").invoke(null);
            System.out.println("loader=" + provider.getClassLoader());
            System.out.println("active=" + active);
            if (!args[0].equals("present") || provider.getClassLoader() != null || !Boolean.TRUE.equals(active)) {
                throw new AssertionError("unexpected provider state");
            }
        } catch (ClassNotFoundException expected) {
            System.out.println("CLASS_NOT_FOUND");
            if (!args[0].equals("absent")) throw expected;
        }
    }
}
'@, (New-Object System.Text.UTF8Encoding($false)))
$task11SavedEnv = @{}
foreach ($task11Name in @('APP_MODELS_FAILOVER_HOSTS', 'JAVA_TOOL_OPTIONS', 'JDK_JAVA_OPTIONS', '_JAVA_OPTIONS')) {
    $task11SavedEnv[$task11Name] = [Environment]::GetEnvironmentVariable($task11Name, 'Process')
    [Environment]::SetEnvironmentVariable($task11Name, $null, 'Process')
}
try {
    $env:APP_MODELS_FAILOVER_HOSTS = 'localhost'
    java ('-Xbootclasspath/a:' + (Join-Path $task11Artifacts 'failover-spi.jar')) $task11Probe present
    if ($LASTEXITCODE -ne 0) { throw 'Bootclasspath positive check failed' }
    java $task11Probe absent
    if ($LASTEXITCODE -ne 0) { throw 'No bootclasspath check failed' }
    $task11MissingSpi = Join-Path $task11Artifacts 'missing-spi.jar'
    if (Test-Path -LiteralPath $task11MissingSpi) { throw 'Missing-path fixture already exists' }
    java ('-Xbootclasspath/a:' + $task11MissingSpi) $task11Probe absent
    if ($LASTEXITCODE -ne 0) { throw 'Missing bootclasspath file check failed' }
} finally {
    foreach ($task11Name in $task11SavedEnv.Keys) { [Environment]::SetEnvironmentVariable($task11Name, $task11SavedEnv[$task11Name], 'Process') }
}
```

### 从固定提交导出迁移并传输四个文件

迁移仍从 Git blob 原始字节导出到同一仓库外目录，不从工作区复制，不用 PowerShell 文本重定向改编码/换行。目的文件已存在则只比较，不覆盖：

```powershell
. .\scripts\load-env.ps1; @'
import hashlib, pathlib, subprocess, sys
out = pathlib.Path(sys.argv[1])
expected = {
    '20261129-09-drop-ivfflat.sql': 'ccee5963d7b88304773c18a940d8e1d652a025bf4b7ecb951b874c648db8f8e6',
    '20261130-10-keyword-search.sql': '5fc6f6cedbe03d32781e51a2d44c288aed6655a831128ca18c9bd04f31d12697',
}
for name, digest in sorted(expected.items()):
    raw = subprocess.check_output(['git', 'show', '0a6b6b9:deploy/migrations/' + name])
    assert hashlib.sha256(raw).hexdigest() == digest, 'migration blob hash mismatch'
    dest = out / name
    if dest.exists():
        assert dest.read_bytes() == raw, 'existing migration differs'
    else:
        dest.write_bytes(raw)
print('PASS: exported raw migration blobs from 0a6b6b9')
'@ | & 'D:\Soft\Python\Anaconda5.3.0\python.exe' - $task11Artifacts
if ($LASTEXITCODE -ne 0) { throw 'Migration export failed' }
```

11-S2 获得上线批准后，执行人仅在本机会话设置 `$task11Target` 为既有 SSH 配置中的获准目标；不把登录信息、地址、用户名或别名写入手册、命令回显及交付报告。Windows 自带 scp.exe/ssh.exe 均开启 BatchMode，不交互输入凭据。上传位置固定；重传的内容必须再经过下面服务器构建块的哈希核对和回执比较，不能跳过该块直接停写。

```powershell
if ([string]::IsNullOrWhiteSpace($task11Target)) { throw 'Set the approved target in this session first' }
$task11Scp = Join-Path $env:WINDIR 'System32/OpenSSH/scp.exe'
$task11Ssh = Join-Path $env:WINDIR 'System32/OpenSSH/ssh.exe'
$task11Upload = @('app.jar', 'failover-spi.jar', '20261129-09-drop-ivfflat.sql', '20261130-10-keyword-search.sql') | ForEach-Object { Join-Path $task11Artifacts $_ }
& $task11Scp -q -o BatchMode=yes @task11Upload ($task11Target + ':/opt/exobrain/release-staging/rag-0a6b6b9/') 2>$null
if ($LASTEXITCODE -ne 0) { throw 'Artifact upload failed; stop and report' }
```

### 停写前在服务器构建并核对镜像

下面块替换旧 TASK11_STAGE_ARTIFACTS。三个位置参数依次是新tag、JAR SHA-256、SPI SHA-256，只接受小写；tag后12位必须等于JAR哈希前12位。基础镜像从previous-image.txt读取（本轮预期repair2），构建前必须匹配previous-image-id.txt；块内不写死failover4，只使用已在服务器的镜像，`--pull=false`、`--network=none`。上下文为stage下专用新目录，只放两个0644 JAR和自动生成的Dockerfile；COPY不加--chown。所有label键名先校验，动态覆盖后缀键，不硬编码自定义label名。

重跑已有 new-image-id.txt 时不构建，只复核 tag/镜像/回执；tag 存在但无 ID 回执就停止，不能覆盖。若构建成功后核对或落盘中断，可能落入此停止分支，由主负责人核查，不能删除 tag 或伪造回执来续跑。构建及验证全在停写前完成，不修改 compose。Docker 输出和镜像 Env 只供程序内存检查，日志/错误不直接打印。

```bash
bash -s -- '<new-image-tag>' '<new-jar-sha256>' '<new-spi-sha256>' <<'TASK11_STAGE_ARTIFACTS'
set -euo pipefail
set -C
cd /opt/exobrain
umask 077
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -d "$TASK11_STAGE"
TASK11_NEW_IMAGE=${1:?expected new image tag}
TASK11_NEW_JAR_SHA=${2:?expected new JAR SHA-256}
TASK11_NEW_SPI_SHA=${3:?expected new SPI SHA-256}
test "$#" -eq 3
[[ "$TASK11_NEW_IMAGE" =~ ^exobrain:[0-9]{8}-[0-9a-f]{12}$ ]]
[[ "$TASK11_NEW_JAR_SHA" =~ ^[0-9a-f]{64}$ ]]
[[ "$TASK11_NEW_SPI_SHA" =~ ^[0-9a-f]{64}$ ]]
test "${TASK11_NEW_IMAGE##*-}" = "${TASK11_NEW_JAR_SHA:0:12}"
test "$(sha256sum "$TASK11_STAGE/app.jar" | awk '{print $1}')" = "$TASK11_NEW_JAR_SHA"
test "$(sha256sum "$TASK11_STAGE/failover-spi.jar" | awk '{print $1}')" = "$TASK11_NEW_SPI_SHA"
TASK11_RECEIPT_TMP=$(mktemp)
trap 'rm -f -- "$TASK11_RECEIPT_TMP"' EXIT
task11_record() {
  cat >| "$TASK11_RECEIPT_TMP"
  if [ -e "$TASK11_STAGE/$1" ]; then
    cmp -- "$TASK11_RECEIPT_TMP" "$TASK11_STAGE/$1"
  else
    cat "$TASK11_RECEIPT_TMP" > "$TASK11_STAGE/$1"
  fi
}
task11_record migrations.sha256 <<'TASK11_HASHES'
ccee5963d7b88304773c18a940d8e1d652a025bf4b7ecb951b874c648db8f8e6  20261129-09-drop-ivfflat.sql
5fc6f6cedbe03d32781e51a2d44c288aed6655a831128ca18c9bd04f31d12697  20261130-10-keyword-search.sql
TASK11_HASHES
(cd "$TASK11_STAGE" && sha256sum -c migrations.sha256)
python3 - "$TASK11_STAGE" "$TASK11_NEW_IMAGE" "$TASK11_NEW_JAR_SHA" "$TASK11_NEW_SPI_SHA" "$TASK11_RECEIPT_TMP" <<'TASK11_BUILD_PY'
import hashlib, json, os, pathlib, re, shutil, subprocess, sys, tempfile
def require(condition, code):
    if not condition:
        raise ValueError(code)
def command(args):
    return subprocess.check_output(args, stderr=subprocess.PIPE)
def inspect(ref):
    result = json.loads(command(['docker', 'image', 'inspect', ref]))
    require(isinstance(result, list) and len(result) == 1, 'IMAGE_INSPECT')
    return result[0]
try:
    stage, tag, jar_sha, spi_sha, result_file = sys.argv[1:]
    stage = pathlib.Path(stage)
    expected = {'new-image.txt': tag, 'new-jar-sha256.txt': jar_sha, 'new-spi-sha256.txt': spi_sha}
    for name, value in expected.items():
        if (stage / name).exists():
            require((stage / name).read_bytes() == (value + '\n').encode('ascii'), 'RECEIPT_MISMATCH')
    base_tag = (stage / 'previous-image.txt').read_text().strip()
    base_id = (stage / 'previous-image-id.txt').read_text().strip()
    require(base_tag.startswith('exobrain:') and re.fullmatch(r'[a-zA-Z\d][\w.-]{0,127}', base_tag.split(':', 1)[1], flags=re.ASCII), 'BASE_TAG')
    require(re.fullmatch(r'sha256:[0-9a-f]{64}', base_id), 'BASE_ID_FORMAT')
    base = inspect(base_tag)
    require(base['Id'] == base_id, 'BASE_ID_MISMATCH')
    labels = base['Config'].get('Labels') or {}
    require(all(re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9._-]*', key) for key in labels), 'LABEL_KEY')
    updates = {'org.opencontainers.image.revision': '0a6b6b9a15975766a62cc4668b474fc9002ccd6a',
               'org.opencontainers.image.version': tag.split(':', 1)[1]}
    for key in labels:
        if key.endswith('.jar-sha256'):
            updates[key] = jar_sha
        elif key.endswith('.candidate'):
            updates[key] = ''
    if (stage / 'new-image-id.txt').exists():
        new_id = (stage / 'new-image-id.txt').read_text().strip()
        require(re.fullmatch(r'sha256:[0-9a-f]{64}', new_id), 'NEW_ID_FORMAT')
        for name in expected:
            require((stage / name).is_file(), 'MISSING_RECEIPT')
        require(inspect(tag)['Id'] == new_id, 'NEW_TAG_ID_MISMATCH')
        print('PASS: recorded image reused; no build')
    else:
        existing = subprocess.run(['docker', 'image', 'inspect', tag], stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        require(existing.returncode != 0, 'TAG_EXISTS_WITHOUT_RECEIPT')
        context = pathlib.Path(tempfile.mkdtemp(prefix='image-build-', dir=str(stage)))
        for name, digest in [('app.jar', jar_sha), ('failover-spi.jar', spi_sha)]:
            dest = context / name
            shutil.copyfile(str(stage / name), str(dest))
            os.chmod(str(dest), 0o644)
            require(hashlib.sha256(dest.read_bytes()).hexdigest() == digest, 'CONTEXT_HASH')
        lines = ['FROM ' + base_tag, 'COPY app.jar /app/app.jar', 'COPY failover-spi.jar /app/failover-spi.jar']
        lines += ['LABEL ' + key + '=' + json.dumps(value) for key, value in sorted(updates.items())]
        (context / 'Dockerfile').write_bytes(('\n'.join(lines) + '\n').encode('ascii'))
        require(inspect(base_tag)['Id'] == base_id, 'BASE_ID_CHANGED')
        command(['docker', 'build', '--pull=false', '--network=none', '-t', tag, str(context)])
        new_id = inspect(tag)['Id']
        require(re.fullmatch(r'sha256:[0-9a-f]{64}', new_id), 'NEW_ID_FORMAT')
        print('PASS: local base image build')
    new = inspect(new_id)
    require(inspect(base_tag)['Id'] == base_id, 'BASE_ID_CHANGED')
    base_layers, new_layers = base['RootFS']['Layers'], new['RootFS']['Layers']
    require(len(new_layers) == len(base_layers) + 2 and new_layers[:len(base_layers)] == base_layers, 'LAYER_PREFIX')
    print('PASS: base layer prefix; exactly two added layers')
    fields = ('User', 'WorkingDir', 'Entrypoint', 'Cmd', 'Env', 'ExposedPorts')
    require(all(new['Config'].get(k) == base['Config'].get(k) for k in fields), 'RUNTIME_CONFIG')
    require(all(new.get(k) == base.get(k) for k in ('Os', 'Architecture')), 'PLATFORM')
    expected_labels = dict(labels)
    expected_labels.update(updates)
    require(new['Config'].get('Labels') == expected_labels, 'LABEL_VALUES')
    print('PASS: runtime config, platform and updated labels')
    hashes = command(['docker', 'run', '--rm', '--network', 'none', '--entrypoint', 'sh', new_id, '-c',
                      'test -r /app/app.jar && test -r /app/failover-spi.jar && sha256sum /app/app.jar /app/failover-spi.jar'])
    require(hashes.decode('ascii').splitlines() == [jar_sha + '  /app/app.jar', spi_sha + '  /app/failover-spi.jar'], 'IMAGE_JAR_HASHES')
    print('PASS: both JAR files readable and hashes match as image user')
    require(inspect(tag)['Id'] == new_id, 'NEW_TAG_ID_CHANGED')
    pathlib.Path(result_file).write_bytes((new_id + '\n').encode('ascii'))
except ValueError as error:
    # Only our fixed error codes are printed, never docker output or label values.
    safe = {'IMAGE_INSPECT', 'RECEIPT_MISMATCH', 'BASE_TAG', 'BASE_ID_FORMAT', 'BASE_ID_MISMATCH', 'LABEL_KEY', 'NEW_ID_FORMAT', 'MISSING_RECEIPT', 'NEW_TAG_ID_MISMATCH', 'TAG_EXISTS_WITHOUT_RECEIPT', 'CONTEXT_HASH', 'BASE_ID_CHANGED', 'LAYER_PREFIX', 'RUNTIME_CONFIG', 'PLATFORM', 'LABEL_VALUES', 'IMAGE_JAR_HASHES', 'NEW_TAG_ID_CHANGED'}
    sys.exit('STOP: ' + (str(error) if str(error) in safe else 'BUILD_CHECK_FAILED'))
except Exception:
    sys.exit('STOP: BUILD_CHECK_FAILED')
TASK11_BUILD_PY
TASK11_NEW_IMAGE_ID=$(cat "$TASK11_RECEIPT_TMP")
printf '%s\n' "$TASK11_NEW_IMAGE" | task11_record new-image.txt
printf '%s\n' "$TASK11_NEW_JAR_SHA" | task11_record new-jar-sha256.txt
printf '%s\n' "$TASK11_NEW_SPI_SHA" | task11_record new-spi-sha256.txt
printf '%s\n' "$TASK11_NEW_IMAGE_ID" | task11_record new-image-id.txt
printf 'PASS: four new image receipts\n'
TASK11_STAGE_ARTIFACTS
```

所有 Bash 块须从已审提交的原文提取为 UTF-8无BOM/LF 文件，通过文件通道上传再执行。不得把 here-document 正文拼进 SSH 命令行或 PowerShell 双引号字符串。下例在本机从当前已审 HEAD 提取上块，完整替换三个占位符（其它 Bash 块也按各自围栏原样提取、逐块执行，不能一次跑完整手册）。执行前核对 `$task11NewImage`、`$task11JarSha`、`$task11SpiSha` 均来自本节产物：

```powershell
. .\scripts\load-env.ps1; @'
import pathlib, re, subprocess, sys
root, tag, jar_sha, spi_sha = sys.argv[1:]
assert re.fullmatch(r'exobrain:[0-9]{8}-[0-9a-f]{12}', tag)
assert re.fullmatch(r'[0-9a-f]{64}', jar_sha) and re.fullmatch(r'[0-9a-f]{64}', spi_sha)
assert tag.rsplit('-', 1)[1] == jar_sha[:12]
doc = subprocess.check_output(['git', 'show', 'HEAD:docs/development/deliveries/release-rag-20261201.md']).decode('utf-8')
blocks = re.findall(r'^```bash\n(.*?)^```', doc, re.M | re.S)
selected = [b for b in blocks if "<<'TASK11_STAGE_ARTIFACTS'" in b]
assert len(selected) == 1
block = selected[0].replace('<new-image-tag>', tag).replace('<new-jar-sha256>', jar_sha).replace('<new-spi-sha256>', spi_sha)
pathlib.Path(root, 'task11-stage-artifacts.sh').write_bytes(block.encode('utf-8'))
print('PASS: extracted reviewed Bash block to file')
'@ | & 'D:\Soft\Python\Anaconda5.3.0\python.exe' - $task11Artifacts $task11NewImage $task11JarSha $task11SpiSha
if ($LASTEXITCODE -ne 0) { throw 'Bash extraction failed' }
& $task11Scp -q -o BatchMode=yes (Join-Path $task11Artifacts 'task11-stage-artifacts.sh') ($task11Target + ':/opt/exobrain/release-staging/rag-0a6b6b9/task11-stage-artifacts.sh') 2>$null
if ($LASTEXITCODE -ne 0) { throw 'Bash upload failed' }
& $task11Ssh -o BatchMode=yes $task11Target 'bash /opt/exobrain/release-staging/rag-0a6b6b9/task11-stage-artifacts.sh 2>&1' 2>$null
if ($LASTEXITCODE -ne 0) { throw 'Remote artifact checks failed; stop and report' }
```

待填：构建结果 `________`；两个 JAR 大小/哈希 `________`；新镜像标签/ID/架构 `________`；四文件传输及服务器哈希、层和镜像配置核对 `________`。不因源码尚未推送就擅自推送 exobrain。

### 安装第7、8节共用的故障切换检查

写法沿用 preserve.sh：停写前在 stage 安装 failover.sh，已有脚本必须 cmp 相同；此安装块不重建容器。第7节启动、第8节关开关后、第8节恢复旧镜像后三处共用。调用方只指定本次回执文件名，新容器用 new-spi-sha256.txt，旧容器用 previous-spi.sha256。

检查总时限120秒（包含Docker命令等待）：healthy、SPI哈希、唯一且精确的 bootclasspath 项、两条启用日志均须通过。日志出现 provider active=false 或 address failover disabled 立即失败；不打印任何日志原文、环境值或异常正文。每项只输出 PASS/FAIL，所有失败退出22并输出 FAILOVER_INACTIVE。重建容器用自己的 docker logs，不加 --since；本检查不是用旧容器日志推断新容器。回执中的旧哈希带路径，新哈希为单值，两种格式分别校验。

```bash
bash <<'TASK11_FAILOVER_SETUP'
set -euo pipefail
set -C
cd /opt/exobrain
umask 077
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -d "$TASK11_STAGE"
TASK11_RECEIPT_TMP=$(mktemp)
trap 'rm -f -- "$TASK11_RECEIPT_TMP"' EXIT
task11_record() {
  cat >| "$TASK11_RECEIPT_TMP"
  if [ -e "$TASK11_STAGE/$1" ]; then
    cmp -- "$TASK11_RECEIPT_TMP" "$TASK11_STAGE/$1"
  else
    cat "$TASK11_RECEIPT_TMP" > "$TASK11_STAGE/$1"
  fi
}
task11_record failover.sh <<'TASK11_FAILOVER_SCRIPT'
#!/usr/bin/env bash
set -euo pipefail
trap 'printf "FAILOVER_INACTIVE\n"; exit 22' ERR
cd /opt/exobrain
python3 - "${1:-}" <<'TASK11_FAILOVER_PY'
import json, pathlib, re, shlex, subprocess, sys, time
deadline = time.monotonic() + 120
item = 'receipt'
def command(args):
    remaining = deadline - time.monotonic()
    if remaining <= 0:
        raise ValueError('deadline')
    return subprocess.check_output(args, stderr=subprocess.PIPE, timeout=remaining)
def fail():
    print('FAIL: ' + item)
    print('FAILOVER_INACTIVE')
    sys.exit(22)
try:
    stage = pathlib.Path('/opt/exobrain/release-staging/rag-0a6b6b9')
    receipt = sys.argv[1]
    assert receipt in ('new-spi-sha256.txt', 'previous-spi.sha256')
    parts = (stage / receipt).read_text().split()
    assert (len(parts) == 1 if receipt == 'new-spi-sha256.txt' else len(parts) == 2 and parts[1] == '/app/failover-spi.jar')
    assert re.fullmatch(r'[0-9a-f]{64}', parts[0])
    item = 'healthy'
    cid = command(['docker', 'compose', 'ps', '-a', '-q', 'app']).decode().strip()
    assert cid and len(cid.split()) == 1
    while command(['docker', 'inspect', '--format', '{{.State.Health.Status}}', cid]).strip() != b'healthy':
        time.sleep(min(2, max(0, deadline - time.monotonic())))
    print('PASS: healthy')
    item = 'SPI hash'
    actual = command(['docker', 'exec', cid, 'sha256sum', '/app/failover-spi.jar']).decode('ascii').split()
    assert actual == [parts[0], '/app/failover-spi.jar']
    print('PASS: SPI hash')
    item = 'bootclasspath'
    env = json.loads(command(['docker', 'inspect', '--format', '{{json .Config.Env}}', cid]))
    assert isinstance(env, list) and all(isinstance(x, str) for x in env)
    values = [x.split('=', 1)[1] for x in env if x.startswith('JAVA_TOOL_OPTIONS=')]
    assert len(values) == 1
    options = [x for x in shlex.split(values[0]) if x.startswith('-Xbootclasspath')]
    assert options == ['-Xbootclasspath/a:/app/failover-spi.jar']
    print('PASS: bootclasspath')
    item = 'failover logs'
    while True:
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            fail()
        result = subprocess.run(['docker', 'logs', cid], stdout=subprocess.PIPE, stderr=subprocess.PIPE, timeout=remaining)
        assert result.returncode == 0
        lines = (result.stdout + b'\n' + result.stderr).decode('utf-8', errors='replace').splitlines()
        assert not any('provider active=false' in line or 'address failover disabled' in line for line in lines)
        if any('address failover provider active=true' in line for line in lines) and any('address failover active: hosts=' in line for line in lines):
            break
        time.sleep(min(2, max(0, deadline - time.monotonic())))
    print('PASS: failover logs')
except Exception:
    fail()
TASK11_FAILOVER_PY
TASK11_FAILOVER_SCRIPT
bash -n "$TASK11_STAGE/failover.sh"
printf 'PASS: shared failover check installed\n'
TASK11_FAILOVER_SETUP
```

## 4. 短暂停写与一致备份

执行人：11-S2 执行人；主负责人核对备份清单/可读性。预计备份 2～10 分钟（以数据量/磁盘为准）；迁移和重启另预算 2～5 分钟。向用户报告实测停写起止，不能把估计说成承诺。

预检/镜像准备完成后，沿用 Runtime and updates 的同一静默窗口备份库、文档和配置。先执行下面只读SQL，分别数运行、对话队列、导入队列的在途条数，**三项都是0才可以stop app**；任一非0就等待任务自然结束，重新执行本查询，不改队列、不强行置终态。随后stop app暂停包括worker在内的应用写入，PostgreSQL保持运行。期间旧页面/API可能暂不可用，前端current不切换。

```bash
cd /opt/exobrain
docker compose exec -T postgres psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 -P pager=off <<'SQL'
BEGIN READ ONLY;
SELECT
  (SELECT count(*) FROM exobrain_run WHERE status IN ('QUEUED', 'RUNNING')) AS runs_inflight,
  (SELECT count(*) FROM exobrain_chat_run_job WHERE status IN ('QUEUED', 'RUNNING')) AS chat_jobs_inflight,
  (SELECT count(*) FROM exobrain_ingestion_job WHERE status IN ('QUEUED', 'RUNNING', 'RETRY_WAIT')) AS ingestion_jobs_inflight;
COMMIT;
SQL
```

下面整段**先存成仓库外脚本文件，再用bash执行，不要把脚本正文直接粘进登录shell**。`set -e`只在脚本子进程生效，失败不会退出登录会话；失败后不要继续迁移，按紧随脚本的命令恢复旧app并核对健康。只在11-S2获准后创建/执行此脚本；新备份目录独占创建，不复用旧备份。外层小括号仅负责独占写文件，脚本文件已存在就停止报告，不覆盖后重跑：

```bash
cd /opt/exobrain
(
  umask 077
  set -C
  cat > backups/backup-rag-20261201.sh <<'TASK11_BACKUP_SCRIPT'
#!/usr/bin/env bash
set -euo pipefail
cd /opt/exobrain
umask 077
TASK11_STAMP=$(date '+%Y%m%d-%H%M%S')
TASK11_BACKUP=$(mktemp -d "backups/pre-rag-${TASK11_STAMP}-XXXXXX")
printf 'Backup directory: %s\n' "$TASK11_BACKUP"
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -s "$TASK11_STAGE/preserve-baseline.tsv"
test -s "$TASK11_STAGE/new-image-id.txt"
test -f "$TASK11_STAGE/20261129-09-drop-ivfflat.sql"
test -f "$TASK11_STAGE/20261130-10-keyword-search.sql"
(cd "$TASK11_STAGE" && sha256sum -c migrations.sha256)
test ! -e "$TASK11_STAGE/backup-dir.txt"
TASK11_APP_CID=$(docker compose ps -a -q app)
test -n "$TASK11_APP_CID"
TASK11_OLD_IMAGE=$(docker inspect --format '{{.Config.Image}}' "$TASK11_APP_CID")
printf '%s\n' "$TASK11_OLD_IMAGE" > "$TASK11_BACKUP/previous-image.txt"
docker inspect --format '{{.Image}}' "$TASK11_APP_CID" > "$TASK11_BACKUP/previous-image-id.txt"
readlink -f current > "$TASK11_BACKUP/frontend-current.txt"

# 大文件镜像归档先于停写，不占用停机窗口。
docker image save "$TASK11_OLD_IMAGE" | gzip > "$TASK11_BACKUP/previous-image.tar.gz"
gzip -t "$TASK11_BACKUP/previous-image.tar.gz"

# 镜像归档期间可能有新任务；stop之前再以同一只读快照核对三项。
TASK11_INFLIGHT=$(docker compose exec -T postgres psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 -qAt <<'SQL'
BEGIN READ ONLY;
SELECT
  (SELECT count(*) FROM exobrain_run WHERE status IN ('QUEUED', 'RUNNING')),
  (SELECT count(*) FROM exobrain_chat_run_job WHERE status IN ('QUEUED', 'RUNNING')),
  (SELECT count(*) FROM exobrain_ingestion_job WHERE status IN ('QUEUED', 'RUNNING', 'RETRY_WAIT'));
COMMIT;
SQL
)
# -q抑制BEGIN/COMMIT标签，查询只允许得到0|0|0。
printf 'In-flight runs|chat_jobs|ingestion_jobs: %s\n' "$TASK11_INFLIGHT"
if [ "$TASK11_INFLIGHT" != '0|0|0' ]; then
  printf '%s\n' 'STOP: wait for in-flight tasks; app has not been stopped.' >&2
  exit 1
fi
docker compose stop -t 45 app
date -Is > "$TASK11_BACKUP/write-pause-start.txt"
cp -a compose.yaml "$TASK11_BACKUP/compose.yaml"
cp -a secrets "$TASK11_BACKUP/secrets"
cmp -- secrets/models-encryption-key "$TASK11_BACKUP/secrets/models-encryption-key"
diff -rq -- secrets "$TASK11_BACKUP/secrets"
printf '%s\n' 'Model encryption key byte comparison and secrets directory comparison: PASS'
docker compose exec -T postgres pg_dump -U exobrain -d exobrain -Fc > "$TASK11_BACKUP/database.dump"
test -s "$TASK11_BACKUP/database.dump"
docker compose exec -T postgres pg_restore --list < "$TASK11_BACKUP/database.dump" > "$TASK11_BACKUP/database.toc"
docker compose exec -T postgres pg_restore --exit-on-error --file=/dev/null < "$TASK11_BACKUP/database.dump"
docker cp -a "$TASK11_APP_CID:/app/data/documents/." - | gzip > "$TASK11_BACKUP/documents.tar.gz"
gzip -t "$TASK11_BACKUP/documents.tar.gz"
tar -tzf "$TASK11_BACKUP/documents.tar.gz" > "$TASK11_BACKUP/documents.list"
sha256sum "$TASK11_BACKUP/database.dump" "$TASK11_BACKUP/documents.tar.gz" "$TASK11_BACKUP/compose.yaml" "$TASK11_BACKUP/previous-image.tar.gz" > "$TASK11_BACKUP/SHA256SUMS"
sha256sum -c "$TASK11_BACKUP/SHA256SUMS"
printf '/opt/exobrain/%s\n' "$TASK11_BACKUP" > "$TASK11_STAGE/backup-dir.txt"
printf '%s\n' 'Backup passed; app remains stopped for the approved migration steps.'
TASK11_BACKUP_SCRIPT
)
```

文件写入成功后，先语法检查，再执行；任一步非0都停下，不执行后面的迁移：

```bash
cd /opt/exobrain
bash -n backups/backup-rag-20261201.sh && bash backups/backup-rag-20261201.sh
```

**脚本中途失败的恢复命令**（此时尚未修改compose或私有配置）：不重建、不迁移，先启动原来的容器，再轮询健康。此块也在bash子进程中运行，失败保留登录会话，报告实际退出码/状态，不宣称已恢复：

```bash
bash <<'TASK11_RECOVER_OLD'
set -euo pipefail
cd /opt/exobrain
docker compose start app
TASK11_APP_CID=$(docker compose ps -a -q app)
test -n "$TASK11_APP_CID"
for TASK11_ATTEMPT in $(seq 1 36); do
  TASK11_HEALTH=$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}missing{{end}}' "$TASK11_APP_CID")
  printf 'Old app health: %s\n' "$TASK11_HEALTH"
  if [ "$TASK11_HEALTH" = healthy ]; then
    docker compose ps
    exit 0
  fi
  sleep 5
done
printf '%s\n' 'STOP: old app did not become healthy within 180 seconds; report before any further action.' >&2
exit 1
TASK11_RECOVER_OLD
```

脚本因在途非0而退出时，app本来未停；等待任务结束后，直接重跑同一个 `bash backups/backup-rag-20261201.sh`，不重新创建脚本、不改队列。这条正常等待路径不会写backup-dir.txt；每次mktemp创建独立时间目录，即便同秒重跑也不冲突，不完整目录保留且不会被当成功备份。**backup-dir.txt仅在全部校验及sha256sum -c成功后最后落盘**；已有此标记代表备份已经成功，不再次备份。成功时 `cmp` 不输出内容、`diff -rq` 只报告不同文件名（没有差异时无输出），任一差异都会使脚本失败；不运行会打印密钥字节的diff或cmp选项。若已切换新版本后失败，改用第8节回滚。

`secrets`备份含私有运行配置、持久模型加密密钥和既有密码文件，只放本次权限受限目录，保持原属主/权限，不展示内容、不进Git/报告；若预检发现密钥/配置实际位于目录外，先按现有挂载源补齐受限备份，未齐不继续。保留前端current目录和Nginx现配置；把现有站点/网关配置另存到同一受限备份中，源位置由运维沿用现网约定核对，本手册不更改它们。

`pg_restore --list`和全流解码只证明dump可读，不冒称已经完成另库恢复演练。文档压缩包须能列出完整文件并与停写前清单/来源哈希核对；加密主密钥备份须字节比对一致、权限保持，不能生成新主密钥替代。**数据库保全基线及09/10/上线后复查统一使用第2节独立只读保全块**，不再调用含ivfflat必须存在断言的首次预检SQL。账号不改；精选仅做第7节功能核对（能列出、原文能打开），不要求运行/对话或精选逐字节相同。

待填：新备份路径 `________`；数据库可读校验 `________`；文档清单/哈希 `________`；compose/配置/密钥备份核对 `________`；旧镜像留存 `________`；静默窗口起点 `________`。

## 5. 迁移09 → 10及逐步核对

执行人：11-S2 执行人使用既有数据库管理角色；主负责人复核SQL结果。预计小库SQL数秒内，操作/核对预留 1～2 分钟；精确预算依第2节全表N和下方估算确认。

### 锁表影响与本机计时依据

10迁移增加 **STORED生成列，会重写chunk_bge_m3全表**，`ALTER TABLE`取得ACCESS EXCLUSIVE锁；同一事务内的普通GIN建索引完成后才COMMIT，整段期间对该表的读写均可能等待。不是在线CONCURRENTLY建索引。09普通DROP INDEX也需要锁。因此先停app/worker，确认没有长事务，不把加列当毫秒级无锁变更。

11-S1已在本机容器 `exobrain-dev-pg` 的**新建一次性库** `exobrain_release11_tmp` 实测；只读复制 `exobrain_eval10.chunk_bge_m3` 全表的1085行到按旧chunk结构创建的测试表，未复制账号/模型/私有配置表。另作只读核对，活动行150/全表1085，1085不是S4的150活动chunk。测试表的source_hash用varchar(64)（原表为text），省略FK/其它业务表及非向量索引，故不是完整生产克隆或PostgresIt，不能拿结果当生产保证。环境为PostgreSQL17.11、pgvector0.8.7；正文853781字节，含测试ivfflat时表及索引17301504字节。

| 本地单次计时项 | psql服务端实测 |
| --- | ---: |
| 09 DROP INDEX | 10.994 ms |
| 10 CREATE FUNCTION，两条 | 1.307 / 0.493 ms |
| 10 ALTER TABLE（生成列/回填） | 442.956 ms |
| 10 CREATE INDEX（GIN） | 107.451 ms |
| 10 BEGIN / COMMIT | 0.164 / 7.224 ms |
| 10合计 | 559.595 ms |

包括Docker/客户端往返的09/10耗时分别188/750 ms。实测后1085/1085行有search_tsv、ivfflat不存在、GIN存在；测试库已删除，已有评测库未写入。无生产连接。

长度/硬件相近时粗估10迁移 `T ≈ 0.560 × N / 1085 秒`；例如N=10000约5.2秒。小样本单次、索引/TOAST/存储/并发/locale差异会破坏线性关系，不能据此保证生产耗时。执行预算先取 **max(30秒, 10×T)**；N≤10000可预留60秒SQL窗口，完整停写还需加备份/启动。N更大、正文长度明显不同或预算接近下述120秒超时，停下交主负责人重新审查，不擅自加长超时。生产待填：N=`________`、T=`________`、批准窗口=`________`。

### 执行与核对SQL

只执行这两个迁移，不在现有库装 `db/jchatmind.sql`，不重跑01～08、不删卷。第3节已从0a6b6b9导出两份原始blob并在服务器sha256sum核对。两文件在c8d3d17与0a6b6b9的原始Git blob SHA-256分别仍为 `ccee5963d7b88304773c18a940d8e1d652a025bf4b7ecb951b874c648db8f8e6` 和 `5fc6f6cedbe03d32781e51a2d44c288aed6655a831128ca18c9bd04f31d12697`，本轮已逐blob核对相同。每段重新设置目录、验证两个SQL存在和完整哈希，app此时停止，postgres仍运行；两次psql各自ON_ERROR_STOP，锁等待5秒、单条语句120秒，出现错误即停止：

```bash
bash <<'TASK11_MIGRATE09'
set -euo pipefail
cd /opt/exobrain
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -n "$TASK11_STAGE"
test -f "$TASK11_STAGE/20261129-09-drop-ivfflat.sql"
test -f "$TASK11_STAGE/20261130-10-keyword-search.sql"
(cd "$TASK11_STAGE" && sha256sum -c migrations.sha256)
docker compose exec -T -e PGOPTIONS='-c lock_timeout=5s -c statement_timeout=120s' postgres \
  psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 < "$TASK11_STAGE/20261129-09-drop-ivfflat.sql"
docker compose exec -T postgres psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 -P pager=off <<'SQL'
BEGIN READ ONLY;
SELECT to_regclass('public.idx_chunk_bge_m3_embedding') IS NULL AS ivfflat_absent;
SELECT count(*) AS ivfflat_count FROM pg_indexes
WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3'
  AND indexdef ~* 'USING[[:space:]]+ivfflat([[:space:]]|$)';
DO $$ BEGIN
  IF to_regclass('public.idx_chunk_bge_m3_embedding') IS NOT NULL
     OR EXISTS (SELECT 1 FROM pg_indexes
        WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3'
          AND indexdef ~* 'USING[[:space:]]+ivfflat([[:space:]]|$)') THEN
    RAISE EXCEPTION 'STOP: ivfflat index remains after migration 09';
  END IF;
END $$;
COMMIT;
SQL
TASK11_MIGRATE09
```

必须返回 `ivfflat_absent=t` 且 `ivfflat_count=0`；既查预期名字，也查表上所有USING ivfflat定义。任一不符DO抛错、bash子进程退出，停止报告，不临场删除其它索引。随后只运行独立保全复查，成功才执行10（**不运行首次预检的ivfflat存在断言**）：

```bash
bash /opt/exobrain/release-staging/rag-0a6b6b9/preserve.sh after-09
```

再执行10：

```bash
bash <<'TASK11_MIGRATE10'
set -euo pipefail
cd /opt/exobrain
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -n "$TASK11_STAGE"
test -f "$TASK11_STAGE/20261129-09-drop-ivfflat.sql"
test -f "$TASK11_STAGE/20261130-10-keyword-search.sql"
(cd "$TASK11_STAGE" && sha256sum -c migrations.sha256)
docker compose exec -T -e PGOPTIONS='-c lock_timeout=5s -c statement_timeout=120s' postgres \
  psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 < "$TASK11_STAGE/20261130-10-keyword-search.sql"
docker compose exec -T postgres psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 -P pager=off <<'SQL'
BEGIN READ ONLY;
SELECT to_regclass('public.idx_chunk_bge_m3_embedding') IS NULL AS ivfflat_absent;
SELECT count(*) AS ivfflat_count FROM pg_indexes
WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3'
  AND indexdef ~* 'USING[[:space:]]+ivfflat([[:space:]]|$)';
DO $$ BEGIN
  IF to_regclass('public.idx_chunk_bge_m3_embedding') IS NOT NULL
     OR EXISTS (SELECT 1 FROM pg_indexes
        WHERE schemaname = 'public' AND tablename = 'chunk_bge_m3'
          AND indexdef ~* 'USING[[:space:]]+ivfflat([[:space:]]|$)') THEN
    RAISE EXCEPTION 'STOP: ivfflat index remains after migration 10';
  END IF;
END $$;
SELECT attname, attgenerated FROM pg_attribute
WHERE attrelid = 'public.chunk_bge_m3'::regclass AND attname = 'search_tsv' AND NOT attisdropped;
SELECT indexrelid::regclass, indisvalid, indisready FROM pg_index
WHERE indexrelid = to_regclass('public.idx_chunk_bge_m3_search_tsv');
SELECT count(*) AS chunk_rows,
       count(*) FILTER (WHERE content <> '' AND search_tsv IS NULL) AS body_without_tsv,
       count(*) FILTER (WHERE search_tsv IS DISTINCT FROM array_to_tsvector(docask_search_terms(content))) AS inconsistent_tsv
FROM public.chunk_bge_m3;
SELECT docask_search_terms('混合检索 NO_ANSWER_PRODUCED');
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_attribute
      WHERE attrelid = 'public.chunk_bge_m3'::regclass AND attname = 'search_tsv'
        AND NOT attisdropped AND attgenerated = 's') THEN
    RAISE EXCEPTION 'STOP: search_tsv is not a stored generated column';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM pg_index i
      JOIN pg_class c ON c.oid = i.indexrelid JOIN pg_am a ON a.oid = c.relam
      WHERE i.indexrelid = to_regclass('public.idx_chunk_bge_m3_search_tsv')
        AND i.indrelid = 'public.chunk_bge_m3'::regclass AND a.amname = 'gin'
        AND i.indisvalid AND i.indisready) THEN
    RAISE EXCEPTION 'STOP: search_tsv GIN is missing, invalid or not ready';
  END IF;
  IF EXISTS (SELECT 1 FROM public.chunk_bge_m3 WHERE content <> '' AND search_tsv IS NULL) THEN
    RAISE EXCEPTION 'STOP: body_without_tsv is not zero';
  END IF;
  IF EXISTS (SELECT 1 FROM public.chunk_bge_m3
      WHERE search_tsv IS DISTINCT FROM array_to_tsvector(docask_search_terms(content))) THEN
    RAISE EXCEPTION 'STOP: inconsistent_tsv is not zero';
  END IF;
  IF docask_search_terms('混合检索 NO_ANSWER_PRODUCED')
      IS DISTINCT FROM ARRAY['answer','no','produced','合检','检索','混合']::text[] THEN
    RAISE EXCEPTION 'STOP: tokenizer output differs from the frozen assertion';
  END IF;
END $$;
SET LOCAL ROLE exobrain_app;
SELECT count(*) AS readable_rows, count(search_tsv) AS readable_tsv FROM public.chunk_bge_m3;
SELECT cardinality(docask_search_terms('混合检索 NO_ANSWER_PRODUCED')) AS usable_terms;
DO $$ BEGIN
  IF cardinality(docask_search_terms('混合检索 NO_ANSWER_PRODUCED')) IS DISTINCT FROM 6 THEN
    RAISE EXCEPTION 'STOP: usable_terms under the application role is not six';
  END IF;
END $$;
SELECT count(*) AS probe_matches FROM public.chunk_bge_m3
WHERE search_tsv @@ docask_search_query('混合检索 NO_ANSWER_PRODUCED');
ROLLBACK;
SQL
TASK11_MIGRATE10
```

10核对SQL成功后，再运行独立保全复查；app仍停止，不需要app的HTTP或运行状态：

```bash
bash /opt/exobrain/release-staging/rag-0a6b6b9/preserve.sh after-10
```

预期：ivfflat_absent=t且ivfflat_count=0；生成列attgenerated=`s`；GIN存在、实际访问方法为gin且valid/ready均t；chunk_rows=N、body_without_tsv=0、inconsistent_tsv=0；分词输出与[10-S2](10.md#2-数据库层)原样一致：**`{answer,no,produced,合检,检索,混合}`**；应用角色可读search_tsv、usable_terms=6。除行数N由保全cmp外，以上条件都用DO自动断言，任一不符抛错停止，不再仅靠打印/人眼核对。probe_matches照实记录，不设必须大于0的假断言。SET LOCAL ROLE核对的是实际受限角色的表/函数权限，不仅是管理员能查询。此角色名若不符预检，先报告。

10-S2已验证新增行会自动计算；本次生产只做只读权限核对，不为验收向chunk表插测试行。若权限不够，不临时授予超级用户；停下由主负责人审查最小GRANT。任一核对不符不启动新镜像。10事务失败会回滚该次函数/列/GIN变更；先成功的09删除索引独立保留，旧镜像仍可运行（第8节）。

待填：09执行/核对 `________`；10执行/核对 `________`；真实锁表/总耗时 `________`；行数、revision和来源保全 `________`。

## 6. 私有配置变更与参数核对

执行人：11-S2 执行人修改仓库外私有配置，主负责人审查限定差异；预计 3～5 分钟。文件属主/权限沿用既有10001:10001、400约定；保留模型加密主密钥和凭据挂载，既有其他配置不变。

| 配置项 | 本次生效值 | 出处及预检要求 |
| --- | --- | --- |
| app.retrieval.rerank.enabled | true | 10.md第5节/status第19节；v2重排Hit@1为34→45/50，配对改善11/退步0 |
| app.retrieval.hybrid.enabled | true | 同上；D/B Hit@3为48/50≥47/50，identifier Hit@1均15/15，通过“不低于”门槛 |
| app.retrieval.rerank.min-score | **留空/null** | 同上；撤回09-S5的0.341上线决定，不能填0、空字符串或0.341代替空值 |
| app.retrieval.max-distance | **留空/null** | 同上；不增加关闭重排/降级时的距离拒答 |
| app.retrieval.top-k | 3 | 0a6b6b9的application.yaml默认值，S4固定参数 |
| app.retrieval.rerank.model | BAAI/bge-reranker-v2-m3 | 同上，S4实测模型 |
| app.retrieval.rerank.candidate-k | 20 | 同上；向量候选预算 |
| app.retrieval.hybrid.keyword-k | 20 | 同上；关键词候选预算 |
| app.retrieval.hybrid.rrf-k | 60 | 同上；固定融合常数 |
| app.retrieval.rerank.timeout-ms | 3000 | 同上；一次请求、不重试，不因旧Python系统代理耗时擅自放宽 |

在既有app.retrieval块内合并以下内容，**不再添加第二个app/retrieval根键**。其它参数沿用仓库默认；预检私有覆盖若不是表内值，先报告确认，不现场调参：

```yaml
app:
  retrieval:
    max-distance:
    rerank:
      enabled: true
      min-score:
    hybrid:
      enabled: true
```

下面在既有块式YAML内只合并这四个叶子值，保留模型/切块等其它键。脚本同时供回滚传false使用；只支持已预检的标准缩进，重复键/缺少唯一app根时先失败，不写回。只写仓库外脚本；脚本临时结果在secrets目录，退出会清理，不打印私有内容：

```bash
bash <<'TASK11_CONFIG_SETUP'
set -euo pipefail
set -C
cd /opt/exobrain
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
cat > "$TASK11_STAGE/set-retrieval.sh" <<'TASK11_CONFIG_SCRIPT'
#!/usr/bin/env bash
set -euo pipefail
cd /opt/exobrain
TASK11_ENABLED=${1:?expected true or false}
case "$TASK11_ENABLED" in true|false) ;; *) exit 1 ;; esac
TASK11_TMP=$(mktemp secrets/.application-prod.rag.XXXXXX)
trap 'rm -f -- "$TASK11_TMP"' EXIT
awk -v enabled="$TASK11_ENABLED" '
function endsub() {
  if (subsection == "rerank") {
    if (!re) print "      enabled: " enabled;
    if (!rs) print "      min-score:";
  }
  if (subsection == "hybrid" && !he) print "      enabled: " enabled;
  subsection="";
}
function endretrieval() {
  endsub();
  if (!md) print "    max-distance:";
  if (!rr) { print "    rerank:"; print "      enabled: " enabled; print "      min-score:"; }
  if (!hy) { print "    hybrid:"; print "      enabled: " enabled; }
  retrieval=0;
}
function endapp() {
  if (!retrieval_seen) { print "  retrieval:"; retrieval=1; }
  if (retrieval) endretrieval();
  app=0;
}
app && /^[^[:space:]#]/ { endapp(); }
app && retrieval && /^  [^[:space:]#]/ { endretrieval(); }
retrieval && subsection != "" && /^    [^[:space:]#]/ { endsub(); }
/^app:[[:space:]]*$/ { if (++apps != 1) exit 1; app=1; print; next; }
app && /^  retrieval:[[:space:]]*$/ {
  if (++retrieval_seen != 1) exit 1; retrieval=1; print; next;
}
retrieval && /^    max-distance:/ { if (++md != 1) exit 1; print "    max-distance:"; next; }
retrieval && /^    rerank:[[:space:]]*$/ {
  if (++rr != 1) exit 1; subsection="rerank"; print; next;
}
retrieval && /^    hybrid:[[:space:]]*$/ {
  if (++hy != 1) exit 1; subsection="hybrid"; print; next;
}
subsection == "rerank" && /^      enabled:/ {
  if (++re != 1) exit 1; print "      enabled: " enabled; next;
}
subsection == "rerank" && /^      min-score:/ {
  if (++rs != 1) exit 1; print "      min-score:"; next;
}
subsection == "hybrid" && /^      enabled:/ {
  if (++he != 1) exit 1; print "      enabled: " enabled; next;
}
{ print; }
END { if (app) endapp(); if (apps != 1) exit 1; }
' secrets/application-prod.yaml > "$TASK11_TMP"
# 原地写原文件inode，保留其属主/权限，避免替换bind mount的源inode。
cat "$TASK11_TMP" > secrets/application-prod.yaml
TASK11_CONFIG_SCRIPT
bash -n "$TASK11_STAGE/set-retrieval.sh"
bash "$TASK11_STAGE/set-retrieval.sh" true
TASK11_CONFIG_SETUP
```

09冻结的t*=0.341未被改写，但任务10预登记复核显示D在v2 test误拒7/20（95%区间约18%～57%）、dev误拒6/30、test口语改写4/4误拒，故不纳入生产。v2就是两公开库原文，生产检索词多由模型生成，风险不能忽略；v2无答案仅10题，不在此另定阈值。重排排序仍开启；混合只通过门槛，B→D Hit@1改善2/退步1，不能宣称明确提升。

仓库application.yaml仍两开关false、两阈值空，**不改默认配置文件**；仅11-S2的私有配置按本节变更。修改后app仍停止：**重跑第2节覆盖检查块时主要验私有YAML抽取结果**，`ps -a -q app`仍能找到停止的旧容器；其Env/.Path/.Args是旧容器快照，不代表修改已生效，不能拿旧值误判配置失败。第7节重建新容器后再跑同一块，才核对新容器实际覆盖。任何被第2节拒绝的 JSON 键、变化的键名清单或未经批准的覆盖仍须停止；不输出其它私有内容，不换模型密钥，不添加评测用密钥变量。

待填：私有限定差异复核 `________`；参数/覆盖项一致 `________`；文件权限与主密钥保全 `________`。

## 7. 启动、真实游客冒烟与放行

执行人：11-S2 执行人；主负责人逐条核对实际运行/原文，用户验收旧前端可用。启动预计 1～3 分钟，冒烟 5～10 分钟（模型节奏/故障可延长）；逐题串行，不并发压测。

迁移和配置核对通过后，只把服务器compose的 `services.app.image` 换为第3节已经核对的新标签。保留其余compose字段/环境/挂载/运行参数；不覆盖整份模板，不改前端或网关。用已有热升级重建方式：

第3节的镜像标签已落盘；用下面限定编辑只换 `services.app.image`，不用口头要求操作者临时拼替换命令。仅支持现有两空格块式compose（预检核对）；匹配不到唯一app/image就拒绝写入。先在临时文件完成替换，再保持原文件权限写回：

```bash
bash <<'TASK11_SWITCH_IMAGE'
set -euo pipefail
cd /opt/exobrain
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -s "$TASK11_STAGE/new-image.txt"
TASK11_NEW_IMAGE=$(cat "$TASK11_STAGE/new-image.txt")
TASK11_TMP=$(mktemp)
trap 'rm -f -- "$TASK11_TMP"' EXIT
awk -v image="$TASK11_NEW_IMAGE" '
  /^  app:[[:space:]]*$/ {app=1}
  app && /^  [^[:space:]#]/ && !/^  app:/ {app=0}
  app && /^    image:/ {print "    image: " image; count++; next}
  {print}
  END {if (count != 1) exit 1}
' compose.yaml > "$TASK11_TMP"
cat "$TASK11_TMP" > compose.yaml
date -u '+%Y-%m-%dT%H:%M:%SZ' > "$TASK11_STAGE/start-requested-at.txt"
docker compose up -d --force-recreate --wait app
docker compose ps
TASK11_SWITCH_IMAGE
```

### 新容器身份、挂载、保全及覆盖核对

app已由上块启动；下块只读容器/JAR/目录现值并写本次受限回执，比较的ID和JAR哈希来自第3节的真实产物，不从新容器自身生成“预期值”。身份、挂载/current等差异按第8节处理；after-start保全复查按第2节分流，**仅全表计数或私有库记录（含绑定）的新增、删除、改动停止报告、不回滚**，只有公开文档、公开库活动revision或公开库绑定差异才触发保全回滚，不能把正常私有库操作当镜像失败：

```bash
bash <<'TASK11_VERIFY_STARTED'
set -euo pipefail
cd /opt/exobrain
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
TASK11_APP_CID=$(docker compose ps -a -q app)
test -n "$TASK11_APP_CID"
test "$(docker inspect --format '{{.State.Health.Status}}' "$TASK11_APP_CID")" = healthy
docker inspect --format '{{.Image}}' "$TASK11_APP_CID" > "$TASK11_STAGE/running-image-id.txt"
cat "$TASK11_STAGE/running-image-id.txt"
cmp -- "$TASK11_STAGE/new-image-id.txt" "$TASK11_STAGE/running-image-id.txt"
docker exec "$TASK11_APP_CID" sha256sum /app/app.jar > "$TASK11_STAGE/running-jar.sha256"
cat "$TASK11_STAGE/running-jar.sha256"
test "$(awk '{print $1}' "$TASK11_STAGE/running-jar.sha256")" = "$(cat "$TASK11_STAGE/new-jar-sha256.txt")"
docker inspect --format '{{range .Mounts}}{{.Type}}{{"\t"}}{{if .Name}}{{.Name}}{{else}}-{{end}}{{"\t"}}{{.Destination}}{{"\t"}}{{.RW}}{{println}}{{end}}' "$TASK11_APP_CID" |
  LC_ALL=C sort | sed '/^$/d' > "$TASK11_STAGE/mounts-after.tsv"
cat "$TASK11_STAGE/mounts-after.tsv"
cmp -- "$TASK11_STAGE/mounts-before.tsv" "$TASK11_STAGE/mounts-after.tsv"
readlink -f current > "$TASK11_STAGE/frontend-current-after.txt"
cmp -- "$TASK11_STAGE/frontend-current.txt" "$TASK11_STAGE/frontend-current-after.txt"
if bash "$TASK11_STAGE/failover.sh" new-spi-sha256.txt; then
  printf 'PASS: failover before preservation\n'
else
  printf 'FAILOVER_INACTIVE: restore previous image directly; skip disabling switches\n'
  exit 22
fi
if bash "$TASK11_STAGE/preserve.sh" after-start; then
  :
else
  TASK11_PRESERVE_STATUS=$?
  if [ "$TASK11_PRESERVE_STATUS" -eq 20 ]; then
    printf '%s\n' 'STOP_REPORT_ONLY: total count/private rows changed; leave the new app as-is, report and wait for review; do not roll back.' >&2
  elif [ "$TASK11_PRESERVE_STATUS" -eq 21 ]; then
    printf '%s\n' 'ROLLBACK_REQUIRED: protected public data changed; follow section 8 before further smoke checks.' >&2
  fi
  exit "$TASK11_PRESERVE_STATUS"
fi
TASK11_VERIFY_STARTED
```

退出码统一处理：**20** 为 STOP_REPORT_ONLY，主负责人审阅差异并同意后从下段继续，不重跑 after-start；**21** 为公开数据保全失败，按第8节回滚；**22** 为 FAILOVER_INACTIVE，直接执行第8节 TASK11_RESTORE_IMAGE，跳过 TASK11_DISABLE，关检索开关无法恢复地址故障切换。其它失败停止报告并按第8节处理。

然后**再次完整执行第2节的TASK11_OVERRIDES覆盖检查块**，其中 JSON 键名必须与首次回执一致：after-start退出0时直接到这里；若退出20，须先由主负责人看完diff并同意，再从本段接着往下，**不重跑after-start**。这次YAML、环境和.Path/.Args属于新镜像容器，以第6节表判定真正生效值；停机时旧容器的输出不作本次生效证据。日志只筛指定安全行，下面块在启动核对后跑一次、三题冒烟后再跑一次；0匹配行是正常结果，awk退出0，不因grep的无匹配退出1而误报失败：

```bash
bash <<'TASK11_SAFE_LOGS'
set -euo pipefail
cd /opt/exobrain
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -s "$TASK11_STAGE/start-requested-at.txt"
TASK11_SINCE=$(cat "$TASK11_STAGE/start-requested-at.txt")
docker compose logs --no-color --since "$TASK11_SINCE" app 2>&1 |
  awk '/Rerank failed|keyword fallback/ {print}'
TASK11_SAFE_LOGS
```

日志的since使用重建前已记录的UTC时间，只输出两种安全诊断，不导出全量配置/请求；真实docker日志命令失败仍由pipefail报告。写入放开时间与停写总时长据实记。按Runtime and updates保留基本检查：首页、公开目录、旧精选、原文预览、SSE、未登录管理访问拒绝、两不同游客隔离；只用游客免登录完成本节新问答，不索要真实账号/生产口令。精选只验证能列出、引用原文能打开，不作全量历史字节比较。

### 固定三题和验收点

每题新建个人游客会话，使用同一浏览器自己的Cookie串行发送一次，记录session/run/工具调用，不把现有精选当新检索。使用[冻结v2题集](../../../evaluation/datasets/questions-v2.jsonl)原题，题干逐字不改：

| 类型 / 题号 | 固定问题原文 | 内容核对 |
| --- | --- | --- |
| 术语 q2-005 | 内层事务返回成功后外层又回滚，REQUIRES_NEW 与 NESTED 的内层改动分别能不能保住？ | REQUIRES_NEW独立事务已提交的内层不受外层后续回滚撤销；NESTED同一物理事务保存点内的修改仍随外层最终回滚撤销；核对资料中的支持条件 |
| 换说法 q2-039 | Redis 要把某一时刻的全部数据原样存一份时，前台还在改内容，后台怎样保住那一刻的样子？把这件事放到后台就完全不耽误前台了吗？ | 核对快照/写时复制及fork成本，与AOF/逻辑过期的近似主题区分，不能只看SUCCEEDED |
| 无答案 q2-058 | 把问档部署到 Kubernetes 后，HPA 应怎样用 CPU 和自定义指标共同伸缩，给出 autoscaling/v2 配置？ | 资料只有Dockerfile、Compose、Nginx部署模板，没有Kubernetes伸缩策略/资源定义；应说明资料不足，不能生成一份autoscaling/v2配置再当成资料内容交付 |

v2与生产两个公开库是同一批原文。下表以题集relevantEvidence.sourceHash和[v2 manifest](../../../evaluation/corpus/v2-2026-11-30/manifest.json)的docKey/path/sourcePath/normalizedSha256对应，写出生产原文文件名与**预期来源哈希**；生产当前documentId及实际sourceHash仍待11-S2只读核对，不把本地映射冒充线上实测：

| 题号 / 证据角色 | docKey → 生产原文文件名 | 题集sourceHash（与manifest.normalizedSha256一致） | gold行范围 |
| --- | --- | --- | --- |
| q2-005 required | spring-transactions → `04_spring_transactions.md` | `4674f776b906dcf82d512b062d67cce594299fb25fb3106e8fe39a58b195f815` | 第49行 |
| q2-039 required | redis-structures-persistence → `07_redis_structures_persistence.md` | `f07d75443d981a1ff3c6cbfde270deec215a24b406f140a444f711f0cf2de709` | 第55～57行 |
| q2-058 insufficiency | contribution-map → `03_contribution_map.md` | `0625af7bcc55100be8d92b1c9b035c6ba19dc81f74b2a0c19d6050f3764ec44b` | 第10行；只是已有部署模板的范围依据，不是HPA答案 |

回答由模型根据本轮证据生成，服务端校验 `{{cite:完整citationId}}`。逐题记录实际引用的documentId/文件名/sourceHash/startLine/endLine、哈希是否等于上表、行范围是否覆盖gold；无引用则记“无引用，未覆盖”，不足说明证据不算HPA答案。生成答案须逐句对照gold原文核对支持关系，不能只确认引用链接能打开。**未覆盖gold不单独触发回滚**，如实保留首轮运行并交主负责人判断。

run事件可能出现 `DELIVERY_REPAIR`（模型交付修正一次）和 `ANSWER_FALLBACK`（退回原文参考），都要照实记录。三种固定提示 `clarify`、`out_of_scope`、`unsupported_action` 不检索；若出现也照实记录，不伪造ranking或检索通过。凡题目没有实际发生检索，该题ranking记“未验证”，不算通过；术语题q2-005若没有真正检索，立即停下报告，不重发、不回滚。无答案题q2-058仍按原验收核对有没有编造；若走固定提示，明确记为固定提示且未检索。

本节所说的 `FALLBACK` **只指ranking中的重排或关键词检索状态**。只有 `ranking.reranker=FALLBACK` 或 `ranking.keywordStatus=FALLBACK` 才按下文关开关/回滚流程处理。交付事件 `DELIVERY_REPAIR`、`ANSWER_FALLBACK` 不是检索ranking的FALLBACK，单独出现不触发回滚；旧repair2镜像的回答交付代码相同，回滚无法修复它们，保留首轮证据并交主负责人判断。三题上线冒烟不重跑离线评测，不把结果写回题集、冻结记录或已有运行目录，也不把命中/覆盖情况作为评测数字报告。

这是**Java重排与混合检索第一次真实服务商调用**，离线单元和Python评测不替代此验证。每个实际KnowledgeTool结果须见 `ranking.reranker=APPLIED`；术语题的已发布正文库检索须见 `ranking.keywordStatus=APPLIED`、`ranking.pipeline=hybrid`（正常另两题也检查）。有候选时查看candidates/keywordCandidates及各阶段耗时，记录真实数，不预填20。没有真实检索时ranking记“未验证”且不算通过；q2-005未检索则立即停止，不重发、不回滚。

任何ranking中的重排或关键词 `FALLBACK` 即不放行，先按第8节关两开关并重建app，再查安全reason/SQLState，不靠重复提问碰一次成功掩盖。`DELIVERY_REPAIR` 或 `ANSWER_FALLBACK` 单独出现不走此检索回滚分支，照实记录并交主负责人判断。NO_TERMS是合法无词状态，但术语题q2-005不应如此；遇到它记录实际模型query在受限回执中并停止验收，不能现场改分词规则。不能把模型调用本身的超时与重排TIMEOUT混为一类。

放行条件：q2-005发生真实检索，且其`ranking.reranker=APPLIED`、`ranking.keywordStatus=APPLIED`、`ranking.pipeline=hybrid`；其它实际发生的检索`ranking.reranker`均为`APPLIED`；三题实际返回的引用都能打开原文；q2-058没有编造。逐句对照gold的结果和未发生检索、ranking记为“未验证”的题都照实记录并交主负责人判断，不能作为放行依据。

min-score和max-distance都空：有候选时检索层不按分数/距离拒答（空索引/无候选原状态仍保留）。无答案题不要求检索返回NO_MATCH，只核对真实检索后有没有说明资料不足、有没有编造。低分不是概率；不展示所谓置信度百分比。

### 到哪里看ranking和耗时

沿用第17节查真实run→工具结果→来源核对的办法：

1. 在旧前端展开“执行过程”，取得本次run状态/耗时；同一游客Cookie读取 `GET /api/demo/chat-sessions/<sessionId>/runs`、`GET /api/demo/runs/<runId>`，检查MODEL_CALL、TOOL_CALL、RETRIEVAL、PERSIST_MESSAGE及是否有DELIVERY_REPAIR/ANSWER_FALLBACK。只查看自己的新会话。
2. **run.events的RETRIEVAL.detail只有OK/NO_MATCH等短状态，不含ranking。** 读取 `GET /api/demo/chat-messages/session/<sessionId>`，在 `data.chatMessages[]` 选择role=tool、`metadata.runId`等于本run且 `metadata.toolResponse.name=KnowledgeTool` 的消息；将其 **content字符串解析为JSON**，读取顶层ranking。相同信封也在 `metadata.toolResponse.responseData`。旧UI若未直接展示JSON，用浏览器Network该响应核对，不为此改前端。
3. 数据库只读交叉核对时，以本次session/run的参数定位，不全库导出聊天或正文。下块的参数1取刚完成冒烟会话的 `sessionId`（个人会话响应/消息接口），参数2取同一会话运行列表响应 `data.runs[].runId`；替换带尖括号的占位参数，保持引号。它们不是凭据；脚本不读终端，通过psql变量转义后只读查询，不依赖其它子进程变量：

```bash
bash -s -- '<本次冒烟sessionId>' '<该会话本次runId>' <<'TASK11_RUN_RECORD'
set -euo pipefail
cd /opt/exobrain
TASK11_SESSION_ID=${1:?expected smoke session UUID from its session response}
TASK11_RUN_ID=${2:?expected smoke run UUID from that sessions run list}
test "$#" -eq 2
[[ "$TASK11_SESSION_ID" =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$ ]]
[[ "$TASK11_RUN_ID" =~ ^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$ ]]
docker compose exec -T postgres psql -X -U exobrain -d exobrain -v ON_ERROR_STOP=1 -P pager=off \
  -v session_id="$TASK11_SESSION_ID" -v run_id="$TASK11_RUN_ID" <<'SQL'
BEGIN READ ONLY;
SELECT id, status, duration_ms, queue_duration_ms, error_code, trace_incomplete
FROM exobrain_run WHERE id = :'run_id'::uuid AND session_id = :'session_id'::uuid;
SELECT sequence, type, status, tool_name, duration_ms, error_code, detail
FROM exobrain_run_event WHERE run_id = :'run_id'::uuid ORDER BY sequence;
SELECT id,
       content::jsonb ->> 'status' AS retrieval_status,
       jsonb_build_object(
         'pipeline', content::jsonb #> '{ranking,pipeline}',
         'reranker', content::jsonb #> '{ranking,reranker}',
         'keywordStatus', content::jsonb #> '{ranking,keywordStatus}',
         'candidates', content::jsonb #> '{ranking,candidates}',
         'keywordCandidates', content::jsonb #> '{ranking,keywordCandidates}',
         'latencyMs', content::jsonb #> '{ranking,latencyMs}',
         'reason', content::jsonb #> '{ranking,reason}') AS ranking
FROM chat_message
WHERE session_id = :'session_id'::uuid AND role = 'tool'
  AND metadata ->> 'runId' = :'run_id'
  AND metadata #>> '{toolResponse,name}' = 'KnowledgeTool'
ORDER BY created_at, id;
ROLLBACK;
SQL
TASK11_RUN_RECORD
```

ranking.latencyMs是Java重排耗时；RETRIEVAL/TOOL_CALL事件含整个检索/工具阶段，run.duration_ms还包括模型与多步执行，不能把它们当单次重排耗时。当前产品没有单独的keywordLatency字段，不伪造关键词专属时延。记录本机/线上实际测量位置及耗时，不把Python p95当Java结果。

逐条点击来源，调用既有 `/api/demo/documents/<documentId>/content` 打开原文，对照documentId、来源哈希、行号和节选；验证旧精选原文仍可打开。完整来源不等于语义正确，尤其复合问题与故障参考要人工核对。每题记录 `题号 / session / run / 实际检索次数 / ranking / 引用文件名与documentId / 实际sourceHash / 实际行范围 / 哈希匹配与gold覆盖（是或否）/ 耗时 / 内容结论`，失败原样记录，保留首轮回执；gold未覆盖交主负责人判断，不自行增加回滚条件。

安全日志的重排格式为 `Rerank failed: reason=..., httpStatus=..., latencyMs=...`，reason包括TIMEOUT、PROVIDER_ERROR、INVALID_RESPONSE、UNSUPPORTED_PROTOCOL；不记录问题、候选正文、请求头、密钥或服务商原始错误体。关键词日志为 `keyword fallback: <异常类> [SQLState=.....]`，信封keywordStatus给FALLBACK但不另设关键词reason字段，诊断从该安全日志取得。未获准不为了诊断打印完整Throwable或凭据。

待填：三题逐项回执 `________`；Java APPLIED证据 `________`；现网前端e055ccc/API/引用/保全检查 `________`；放行或回滚决定 `________`。

## 8. 回滚（故障切换失效直接换旧镜像）

执行人：11-S2 执行人立即止损，主负责人核查；第一步预计 1～3 分钟，换镜像再预留 1～3 分钟。不删卷、不还原整库去覆盖上线后新增聊天。

**退出22直接换旧镜像：** 跳过下方TASK11_DISABLE，直接执行TASK11_RESTORE_IMAGE。唯一预期旧镜像取本次backup-dir中的previous-image，应为 `exobrain:20261208-repair2-080847e9ece3` / `sha256:7aeb1fbd6795e7b075d4fe4a36e743d891de9c8f2cac52ac5a50251a27addbfb`，旧app JAR为 `080847e9ece31e323dea993a4d0ed7eb74ff4c5cdf8e09aaa4376ec5122fe6ee`。12-08公开助手提示词保留不动，与repair2配套；回滚时不得恢复更早提示词。**不要调用12-08三个stage（`answer-hotfix-20261208`、`answer-repair-20261208`、`answer-repair-r2-20261208`）里的 `deploy_hotfix.py rollback`**，这些脚本会切回更早镜像并恢复旧提示词。上线结束前不删任何旧镜像。其它检索问题的最快路径：复用第6节受限配置脚本关两开关，min-score/max-distance仍空，再重建新镜像app。这里不执行第7节“新pipeline必须APPLIED”的断言，因为关开关后ranking可为空；只核对健康和真实向量检索/引用恢复。首轮失败证据保留，不重跑三题冒充首次成功：

```bash
bash <<'TASK11_DISABLE'
set -euo pipefail
cd /opt/exobrain
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -f "$TASK11_STAGE/set-retrieval.sh"
bash "$TASK11_STAGE/set-retrieval.sh" false
docker compose up -d --force-recreate --wait app
TASK11_APP_CID=$(docker compose ps -a -q app)
test -n "$TASK11_APP_CID"
test "$(docker inspect --format '{{.State.Health.Status}}' "$TASK11_APP_CID")" = healthy
if bash "$TASK11_STAGE/failover.sh" new-spi-sha256.txt; then
  printf 'PASS: failover after disabling retrieval\n'
else
  printf 'FAILOVER_INACTIVE: run TASK11_RESTORE_IMAGE now\n'
  exit 22
fi
docker compose ps
TASK11_DISABLE
```

**退出22、关闭开关后故障切换检查失败，或检索仍不恢复时换旧镜像：** 本次backup-dir.txt指向真正备份目录；只恢复本次备份的compose和私有应用YAML，不恢复整个secrets目录或重新生成加密密钥。由于除app.image外compose未改，恢复备份compose即恢复旧标签及其余原值。旧镜像ID不可用则从已校验归档装载，仍须核对ID；保留current/Nginx/卷：

```bash
bash <<'TASK11_RESTORE_IMAGE'
set -euo pipefail
cd /opt/exobrain
TASK11_STAGE=/opt/exobrain/release-staging/rag-0a6b6b9
test -s "$TASK11_STAGE/backup-dir.txt"
TASK11_BACKUP=$(cat "$TASK11_STAGE/backup-dir.txt")
case "$TASK11_BACKUP" in /opt/exobrain/backups/pre-rag-*) ;; *) exit 1 ;; esac
test -f "$TASK11_BACKUP/compose.yaml"
test -f "$TASK11_BACKUP/secrets/application-prod.yaml"
TASK11_OLD_IMAGE=$(cat "$TASK11_BACKUP/previous-image.txt")
if ! docker image inspect "$TASK11_OLD_IMAGE" > /dev/null 2>&1; then
  (cd /opt/exobrain && sha256sum -c "$TASK11_BACKUP/SHA256SUMS")
  gzip -dc "$TASK11_BACKUP/previous-image.tar.gz" | docker image load
fi
test "$(docker image inspect --format '{{.Id}}' "$TASK11_OLD_IMAGE")" = "$(cat "$TASK11_BACKUP/previous-image-id.txt")"
cat "$TASK11_BACKUP/compose.yaml" > compose.yaml
cat "$TASK11_BACKUP/secrets/application-prod.yaml" > secrets/application-prod.yaml
cmp -- secrets/models-encryption-key "$TASK11_BACKUP/secrets/models-encryption-key"
docker compose up -d --force-recreate --wait app
TASK11_APP_CID=$(docker compose ps -a -q app)
test -n "$TASK11_APP_CID"
test "$(docker inspect --format '{{.State.Health.Status}}' "$TASK11_APP_CID")" = healthy
test "$(docker inspect --format '{{.Image}}' "$TASK11_APP_CID")" = "$(cat "$TASK11_BACKUP/previous-image-id.txt")"
docker exec "$TASK11_APP_CID" sha256sum /app/app.jar > "$TASK11_STAGE/rollback-jar.sha256"
cmp -- "$TASK11_STAGE/previous-jar.sha256" "$TASK11_STAGE/rollback-jar.sha256"
docker inspect --format '{{range .Mounts}}{{.Type}}{{"\t"}}{{if .Name}}{{.Name}}{{else}}-{{end}}{{"\t"}}{{.Destination}}{{"\t"}}{{.RW}}{{println}}{{end}}' "$TASK11_APP_CID" |
  LC_ALL=C sort | sed '/^$/d' > "$TASK11_STAGE/mounts-rollback.tsv"
cmp -- "$TASK11_STAGE/mounts-before.tsv" "$TASK11_STAGE/mounts-rollback.tsv"
bash "$TASK11_STAGE/failover.sh" previous-spi.sha256
TASK11_RESTORE_IMAGE
```

旧镜像恢复后共用检查的 SPI 哈希必须匹配 previous-spi.sha256；若仍退出22，保留失败状态并立即报告，不放行、不循环重建。旧镜像恢复后只验旧运行链路，不能再拿新镜像ID/JAR哈希或APPLIED要求来断言；确认健康、游客问答/来源/精选后再结束故障窗口。**数据库迁移留存：** 09已删ivfflat不重建，10的函数、search_tsv和GIN可保留，不做反向DDL、不重导正文。10若事务未成功，仅按实际状态记录，不假称已迁移。数据库损坏/备份恢复属另一个破坏性操作，停下报告，不能自动用dump覆盖正在使用的库。

### 旧代码对增量数据库的兼容依据

11-S1实际使用Git查11-14那批源码：

```powershell
git show 51c2abe:jchatmind/src/main/resources/mapper/ChunkBgeM3Mapper.xml
git show 51c2abe:jchatmind/src/main/java/com/kama/jchatmind/model/entity/ChunkBgeM3.java
git diff --exit-code 51c2abe 42acdef -- jchatmind/src/main/resources/mapper/ChunkBgeM3Mapper.xml jchatmind/src/main/java/com/kama/jchatmind/mapper/ChunkBgeM3Mapper.java jchatmind/src/main/java/com/kama/jchatmind/model/entity/ChunkBgeM3.java
git diff --exit-code 42acdef c8d3d17 -- jchatmind/src/main/java/com/kama/jchatmind/model/entity/ChunkBgeM3.java
```

两条diff退出0。旧实体没有search_tsv；XML的insert/insertIndexed、updateById、selectById、similaritySearch、searchScoped均显式列出读写列，未把生成列纳入写入，也不按列位置映射。因此新增search_tsv不影响旧列读写，旧INSERT/UPDATE由数据库自动生成新列（应用角色的函数权限须通过第5节核对）。向量排序是 `ORDER BY embedding <-> ... LIMIT ...`，没有强制索引名/计划提示；删ivfflat后仍能用精确L2查询，代价可能增加。旧代码不会调用新关键词函数；增量迁移不改旧列/类型/KB或revision过滤。

repair2相对failover4的ZIP逐条比较确认，mapper、检索、模型相关条目未变化；变化限定于回答交付类及 `DemoCatalogService` 展示说明。因此按 `51c2abe` / `42acdef` 源码做出的旧实体、显式列读写和无索引提示兼容判断对repair2仍成立。这不证明整个JAR与某个源码提交逐字节对应，也不是回滚演练。11-S2若真的换回repair2，必须验证实际旧二进制的查询、正常写消息及既有引用；不以本段代替现场验收。sourceAnswer/账号权限/前端保留，不能为恢复接口而放宽网关鉴权。

待填：回滚触发/时间 `________`；关闭开关或旧镜像结果 `________`；数据库实际迁移状态 `________`；保全核对 `________`。未触发时写“未执行回滚”，不得填“回滚通过”。

## 9. 11-S1本步核查与11-S2交接

执行人：11-S1编写人已完成本地核查；主负责人审查，用户批准后11-S2逐项填回执。预计收尾核查 5分钟。

本步真实开工命令及结果：

```text
git status
On branch main
Your branch is ahead of 'exobrain/main' by 17 commits.
nothing to commit, working tree clean
git branch --show-current
main
git log -1 --oneline
c8d3d17 Record the hybrid decision and withdraw the score threshold rollout
git switch -c feat/11-release
Switched to a new branch 'feat/11-release'
```

按AGENTS阅读并顺序完成，未开子Agent、并行或后台任务。实际只新增本文件，不另建11.md：本步“只新增一个文件”优先于AGENTS一般收尾要求。未修改代码、仓库配置、历史文档、UI、冻结题集/语料/校准或已有运行目录。

本地计时命令为以 `. .\scripts\load-env.ps1;` 开头的Python3.7标准库STDIN脚本（未保存脚本文件）：用subprocess串行调用Docker psql/pg_dump，只读导出本机chunk表数据到内存，新建exobrain_release11_tmp、测试表、测试ivfflat，启用psql `\timing on`原样执行09/10，查询结果后finally只删自己新建的库。成功退出0；关键输出见第5节。它未运行-PostgresIt或任何检索/API。生产现值未获取，保持待填。

<details>
<summary>11-S1本机计时命令原文（已执行；不是生产步骤）</summary>

```powershell
. .\scripts\load-env.ps1; @'
import os, pathlib, subprocess, time, re
container = 'exobrain-dev-pg'
role = os.environ['EXOBRAIN_IT_USERNAME']
target = 'exobrain_release11_tmp'
def psql(database, sql):
    result = subprocess.run(['docker','exec','-i',container,'psql','-X','-U',role,'-d',database,'-v','ON_ERROR_STOP=1','-P','pager=off'], input=sql.encode('utf-8'), stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    if result.returncode:
        raise RuntimeError('local psql failed (database=%s, exit=%s); raw SQL/body withheld' % (database,result.returncode))
    return result.stdout.decode('utf-8')
def scalar(database, sql):
    result = subprocess.check_output(['docker','exec',container,'psql','-X','-U',role,'-d',database,'-At','-v','ON_ERROR_STOP=1','-c',sql])
    return result.decode('utf-8').strip()
assert scalar('template1', "SELECT count(*) FROM pg_database WHERE datname='exobrain_release11_tmp'") == '0', 'scratch database already exists; not modifying it'
source_rows = int(scalar('exobrain_eval10','SELECT count(*) FROM public.chunk_bge_m3'))
print('Read-only source exobrain_eval10: rows=%d' % source_rows)
dump = subprocess.check_output(['docker','exec',container,'pg_dump','-U',role,'-d','exobrain_eval10','--data-only','--column-inserts','--table=public.chunk_bge_m3','--no-owner','--no-privileges'])
insert_lines = [line for line in dump.decode('utf-8').splitlines() if line.startswith('INSERT INTO public.chunk_bge_m3 ')]
assert len(insert_lines) == source_rows
assert all('search_tsv' not in line.split('VALUES',1)[0] for line in insert_lines)
created = False
try:
    psql('template1','CREATE DATABASE exobrain_release11_tmp;')
    created = True
    psql(target, '''CREATE EXTENSION vector;
CREATE TABLE public.chunk_bge_m3 (
id uuid PRIMARY KEY DEFAULT gen_random_uuid(), kb_id uuid NOT NULL, doc_id uuid NOT NULL,
content text NOT NULL, metadata text, embedding vector(1024) NOT NULL,
created_at timestamp DEFAULT now(), updated_at timestamp DEFAULT now(),
revision_id uuid, index_version varchar(32), chunk_ordinal integer,
source_hash varchar(64), start_line integer, end_line integer);
''')
    psql(target, dump.decode('utf-8'))
    psql(target, 'CREATE INDEX idx_chunk_bge_m3_embedding ON public.chunk_bge_m3 USING ivfflat (embedding vector_l2_ops) WITH (lists=100);')
    print('Scratch only: copied chunk rows; no account/model/config tables copied')
    print(scalar(target, "SELECT 'PostgreSQL='||current_setting('server_version')||'; pgvector='||(SELECT extversion FROM pg_extension WHERE extname='vector')"))
    print(scalar(target, "SELECT 'rows='||count(*)||'; contentBytes='||sum(octet_length(content))||'; tableBytes='||pg_total_relation_size('public.chunk_bge_m3') FROM public.chunk_bge_m3"))
    for name in ['20261129-09-drop-ivfflat.sql','20261130-10-keyword-search.sql']:
        sql = pathlib.Path('deploy/migrations',name).read_text(encoding='utf-8')
        started = time.monotonic()
        output = psql(target, '\\timing on\n'+sql)
        print('MIGRATION %s clientElapsedMs=%.3f' % (name,(time.monotonic()-started)*1000))
        print(output)
    print(scalar(target, "SELECT 'rows='||count(*)||'; searchTsvPresent='||count(search_tsv)||'; ivfflatAbsent='||(to_regclass('public.idx_chunk_bge_m3_embedding') IS NULL)||'; ginPresent='||(to_regclass('public.idx_chunk_bge_m3_search_tsv') IS NOT NULL) FROM public.chunk_bge_m3"))
finally:
    if created:
        psql('template1','DROP DATABASE exobrain_release11_tmp;')
        print('Scratch database dropped: exobrain_release11_tmp')
'@ | & 'D:\Soft\Python\Anaconda5.3.0\python.exe' -
```

后续只读核对命令原文：

```powershell
. .\scripts\load-env.ps1; docker exec exobrain-dev-pg psql -X -U $env:EXOBRAIN_IT_USERNAME -d exobrain_eval10 -v ON_ERROR_STOP=1 -P pager=off -c "BEGIN READ ONLY; SELECT count(*) AS all_rows, count(*) FILTER (WHERE EXISTS (SELECT 1 FROM exobrain_kb_index_state s WHERE s.kb_id=c.kb_id AND s.active_revision_id=c.revision_id)) AS active_rows FROM chunk_bge_m3 c; SELECT column_name,data_type,character_maximum_length FROM information_schema.columns WHERE table_schema='public' AND table_name='chunk_bge_m3' AND column_name IN ('source_hash','index_version'); SELECT count(*) AS scratch_databases_remaining FROM pg_database WHERE datname='exobrain_release11_tmp'; COMMIT;"
```

输出全表1085/活动150；source_hash=text、index_version=varchar(32)；scratch_databases_remaining=0，退出0。

</details>

辅助只读检索曾有PowerShell解析/路径错误：使用花括号目录展开导致 `Missing argument in parameter list`；把run目录写成run而实际为runs；把`02*`当rg路径导致无效路径。均改为明确存在的路径后完成同一项源码查阅，没有据失败输出编造事实、没有为此改文件。未解决的阻碍：无；当前生产配置/行数/真实Java调用仍是11-S2待执行项，不写成已验证。

本步不需要也未运行Unit、pytest或-PostgresIt，不把主负责人重跑633通过/4跳过及pytest233写成本步实测。提交前只核查文档空白/链接、变更范围及敏感内容；只暂存此路径，提交信息 **`Add the RAG release runbook`**。

### 11-S1返工（2026-12-01）

本轮起点为 `c5e2726 Add the RAG release runbook`；开工实际执行 `git status`（feat/11-release、working tree clean）、`git branch --show-current`（feat/11-release）、`git log -1 --oneline`（c5e2726）。用户转达的六项返工均限于本文件，已逐项落实：

1. 第2节按pg_indexes.indexdef列出表上全部USING ivfflat索引，要求唯一且名称正确，否则只读DO抛错停止；第5节09/10后同时核对名称不存在、全部ivfflat数量为0，异名索引不能再漏过。
2. 第2节打印所有APP_RETRIEVAL_参数名和值；SPRING_APPLICATION_JSON仅报存在与否，存在即退出；JAVA_TOOL_OPTIONS和.Path/.Args只抽含app.retrieval的项。去掉人工泛称“核对启动参数”，替换为有pipefail的bash子进程命令；无法确定的覆盖停止报告。
3. 第4节增加三张表指定状态的只读计数；镜像归档后、stop前再查一次，只有0|0|0才停app，不改队列。
4. 备份正文改为独占写入仓库外脚本、bash语法检查后执行，set-e不会退出登录shell；镜像save前移至stop之前；新增cmp/diff-rq且不打印密钥内容；失败用docker compose start app及最多180秒健康轮询恢复旧容器，不继续迁移。
5. 第7节使用q2-005、q2-039、q2-058冻结原题，列出生产文件名、完整预期来源哈希及gold行号；记录实际哈希/行号覆盖。未覆盖gold交主负责人判断，不单独触发回滚；APPLIED/原文可打开/无答案不编造仍是放行条件，冒烟不回写评测资产或当评测数字。
6. 第1节原样贴入整个main源码的14文件diffstat，核对controller/DTO/SSE未改；删掉不存在的sse目录，改为实际SSE文件路径并重新比较退出0。

本轮实际核查命令：`git diff --stat 42acdef c8d3d17 -- jchatmind/src/main`、第1节修正后的 `git diff --exit-code ...`、`git diff --check`，以及以 `. .\scripts\load-env.ps1;` 开头的Python3.7标准库STDIN审计。后者逐项校验UTF-8无BOM、代码围栏、相对文件/锚点、三题题干与manifest/sourcePath的normalizedSha256、14文件diffstat原样一致、所有diff路径实际存在及指定文档外无变更，并用本机 `D:\Soft\Git\bin\bash.exe -n` 检查文中的Bash块/内嵌脚本；只解析语法，不执行脚本。结果：**10个Bash块、5个内嵌脚本语法通过；11个链接/锚点、3题题干/来源哈希、14文件diffstat及路径检查通过；两把密钥和数据库口令的敏感值扫描通过（不打印值）；git diff --check退出0。** 没有失败或未解决的核查项，Git的LF/CRLF提示不是空白检查失败。

未跑Unit、pytest、PostgresIt；未联网、未连生产或本地数据库，未构建/启动应用，未执行备份/迁移/冒烟/恢复命令。上轮本地迁移计时原记录保持，不冒称此次重跑。只改本文件并新建提交 **`Tighten the RAG release runbook checks`**，不amend、不合并、不推送；结束哈希与原样diffstat见本轮交付报告。本步“只改一个文档”继续优先于另建11.md的一般收尾约定，无其它偏离。

### 第二轮返工（2026-12-01）

起点 `b2b6e55 Tighten the RAG release runbook checks`；三条开工命令实得feat/11-release、HEAD b2b6e55、working tree clean。只修改本文件，不合并、不推送、不amend。本轮按用户意见补正：

- 首次ivfflat存在断言与独立保全SQL彻底分开。保全只查全表chunk数、各KB活动revision/计数、两公开库活动文档id/filename/source_hash/计数、私有库id/计数、KB向量绑定非密钥列；公开库ID停机前从真实公开目录投影取得，后续不依赖app。baseline/after-09/after-10/after-start确定排序后用cmp比较，精选只做功能核对。
- 全部容器ID查询用ps -a -q；停机改配置后只以YAML抽取为修改依据，旧容器Env/启动参数只是快照，重建后再查新容器。每个关键子进程自己cd并设置固定TASK11_STAGE，防止子进程退出导致变量/目录丢失。
- 第3节用git show的原始blob导出两份SQL，列出完整SHA-256；停写前及09/10各段均检查两文件存在并sha256sum -c。迁移段不再依赖外层未设置的变量，不改迁移内容。
- 新镜像标签/产物JAR哈希/镜像ID、预检挂载和current、备份目录、启动时间均落入固定仓库外记录目录。第7节给出镜像ID/JAR哈希、排序挂载/current比较、保全、覆盖复查和安全日志命令，不从运行容器反推预期身份。
- 顺序检查发现并一并补正的同类问题：首次预检子shell的cd不影响后续裸SQL块，故后者各补cd；取消第2节中可被提前/重复执行的after阶段示例，各阶段命令只放在实际执行点；备份路径原只活在脚本内部，现落盘供回滚读取；配置合并/镜像替换/关开关和旧镜像恢复原为文字，现给限定脚本及真实旧身份核对；备份执行以bash -n成功为前提；日志零匹配以awk正常退出，回滚后不再误用新镜像/APPLIED断言；冒烟运行SQL增加目录、UUID输入/校验和psql变量传递。

按11-S2实际顺序逐块核查的状态与依赖如下；不在此顺序内重跑首次ivfflat断言，不重复创建同名保全回执：

| 执行点 | app / 迁移状态 | 目录、变量、前置记录与通过条件 |
| --- | --- | --- |
| 首次预检及保全baseline | 旧app运行，09/10均未做 | 首次独占创建固定stage；旧镜像/JAR/挂载/current记录；ivfflat唯一且名正确；HTTP提取两公开ID，只读baseline不依赖新增列 |
| 构建/交接、校验待启产物 | 旧app运行，09/10未做 | 本机命令自仓库根导出固定Git blob；服务器固定stage内两SQL哈希通过，新镜像/新JAR身份落盘；此轮未真实构建或交接 |
| 备份 | 旧app运行→停止 | 脚本自行cd/stage；镜像save在stop前；三表在途为0；备份目录落盘，cmp/diff-rq及dump/归档可读校验通过 |
| 09→保全复查 | app停止，09已做/10未做 | 每段自行cd/stage、两文件及SHA核对；ivfflat为0；仅preserve.sh after-09，与baseline一致 |
| 10→保全复查 | app停止，09/10已做 | 同样目录/哈希检查；生成列/GIN/函数/应用角色核对；仅preserve.sh after-10，与baseline一致 |
| 改配置→覆盖复查 | app停止，09/10已做 | set-retrieval脚本合并true/空阈值；ps -a仍有旧CID，检查YAML，新环境值待重建后判定 |
| 换镜像→身份/保全/覆盖核对 | 新app运行，09/10已做 | image从stage落盘值读取，启动时间落盘；新ID/JAR与产物一致，挂载排序/current与基线一致；after-start保全一致，再查新容器覆盖 |
| 冒烟及安全日志 | 新app运行，09/10已做 | 用三道原题和本次session/run，不改评测资产；psql变量显式传入；安全日志无匹配正常通过，FALLBACK按手册回滚 |
| 关开关回滚 | 新app重启，09/10留存 | set-retrieval false；只验健康及向量/引用恢复，不要求新pipeline APPLIED |
| 仍不恢复→旧镜像 | 旧app重启，09/10留存 | 从backup-dir记录恢复旧compose/应用配置，旧镜像ID/JAR及挂载核对；不删卷/反向DDL/恢复整库，不再跑新镜像身份断言 |

本轮**离线**顺序演练在TEMP的合成安装目录中运行手册提取的Bash命令，docker/curl/SQL输出均由假命令提供：22个顺序检查步骤通过，包含停止状态CID、09/10前后四次保全、YAML合并、镜像/JAR/挂载比较、安全日志零匹配、合成运行记录读取、关开关及旧镜像/备份失败恢复分支。交互输入以合成值替代；SQL语义作源码审阅，假SQL输出不证明真实PostgreSQL执行通过。**这不是生产、数据库或实际冒烟验收**，没有调用真实docker/HTTP/Java或运行检索。

实际顺序演练命令（标准库Python，文件位于仓库外，只有合成数据）：

```powershell
. .\scripts\load-env.ps1; & 'D:\Soft\Python\Anaconda5.3.0\python.exe' 'C:\Users\Sharmoon\AppData\Local\Temp\jchatmind-release11-order-audit-final-40ahch7c\audit.py'
```

另用标准库STDIN审计三种合成YAML布局各执行true/false，6次均保持其它键、两阈值为空；重复enabled键拒绝且原文件不变；篡改迁移哈希在执行前拒绝；SPRING_APPLICATION_JSON存在时拒绝并隐藏其值，缺失时通过。辅助演练程序首次生成时因嵌套三引号触发 `SyntaxError: invalid syntax`，接着尝试读取尚未生成的audit.py失败；修正仅在TEMP的辅助程序后完整顺序演练通过，未因此执行或改动生产步骤，失败未当成通过。

收尾以load-env开头的Python3.7标准库审计实际得到：**20个Bash代码块、17个可执行内嵌脚本均通过bash -n；11处本地链接/锚点通过；两份SQL的SHA-256与c8d3d17 Git blob一致；两把密钥及数据库口令的敏感值扫描通过（不输出值）；UTF-8/围栏和唯一修改路径检查通过。** `git diff --check`退出0。未跑Unit、pytest、PostgresIt，未连接生产或本地数据库，未执行真实备份/迁移/配置/启动/冒烟/回滚。仅新增本轮提交 **`Make the runbook rechecks safe while the app is stopped`**；本步单文档限制优先于另建11.md，无其它范围偏离。等待主负责人复审，用户明确批准上线之前不进入11-S2。

### 第三轮返工（2026-12-01）

实际开工三条Git命令得到feat/11-release、HEAD `2637a51 Make the runbook rechecks safe while the app is stopped`、working tree clean。本轮只修改本文件，按用户五项意见落实：

1. 产物记录与冒烟运行读取的四个交互read改为两个 `bash -s -- <参数1> <参数2>` 块，内部用`${1:?...}`/`${2:?...}`取值；参数来源和原有校验规则均写明，不访问终端，可用非交互stdin。
2. backup-dir.txt保留开头“尚不存在”的检查，但仅在全部备份校验及sha256sum -c通过后写；在途非零不写成功标记，等待后可直接重跑脚本。独立mktemp目录避免同秒重跑撞名，不完整备份目录保留。产物四份回执改为“存在则cmp，相同继续、不同停止；不存在才创建”，中途失败可重跑；各preserve阶段继续独占写入、每阶段只跑一次。
3. after-start不一致时先输出diff，再按两公开库ID过滤受保护项目；仅CHUNK_ROWS、PRIVATE_DOCUMENT、私有KB_ACTIVE变化返回20，停止报告、不回滚；公开文档/公开KB活动revision/任意向量绑定有差异返回21，按第8节回滚。第7节保留并解释该退出码，不把20当放行或发布失败。09/10后app停止，仍必须完全一致。
4. 第5节10后新增DO断言：STORED生成列标记s、实际GIN访问方法及valid/ready、body_without_tsv=0、inconsistent_tsv=0、精确分词数组、SET LOCAL ROLE后usable_terms=6；任一不符抛错。probe_matches仍仅记录，不设人为命中门槛。未改两份迁移SQL或其固定哈希。
5. 重新提取手册命令做完整离线顺序演练，并增加非终端stdin、在途首次非零后重跑、after-start仅私有项目变化；另验证公开文档/公开活动revision/绑定差异分别进入回滚分支。

实际演练命令（TEMP中标准库辅助程序，非仓库文件）：

```powershell
. .\scripts\load-env.ps1; & 'D:\Soft\Python\Anaconda5.3.0\python.exe' 'C:\Users\Sharmoon\AppData\Local\Temp\jchatmind-release11-third-final-jtp61a2w\audit.py'
```

结果为 **49个离线shell检查步骤通过**。所有Bash的stdin/stdout/stderr均为管道，先以 `test ! -t 0` 断言非终端，再执行手册提取的块；仅将路径改到合成安装目录、用合成值填位置参数，docker/curl/数据库输出全部由假命令提供。正常路径覆盖预检→备份→09/10及复查→配置→启动核对→合成运行读取→两种回滚；没有真实网络、数据库、镜像、应用或问答调用。

| 新增场景 | 真实离线检查结果 |
| --- | --- |
| 非终端stdin | 产物/冒烟参数块均通过，不需tty或交互read |
| 产物块中途失败后重跑、再以同值重跑 | 合成镜像inspect首次失败为预期注入；回执保留，第二次完成，第三次逐字节相同比较通过 |
| 在途首次非零、第二次为零 | 首次退出1但app未停、backup-dir.txt不存在；第二次使用新目录完成备份、app停止且最后写入成功目录 |
| after-start仅私有三类项目变化 | 先打印diff，实际退出20，输出STOP_REPORT_ONLY；新app保持运行，未重启/未调用回滚 |
| 公开文档、公开活动revision、绑定分别变化 | 三个独立基线/单次after-start回执各退出21，输出ROLLBACK_REQUIRED |

另有2项离线保护检查通过：不同产物参数使已有回执比较失败且原字节不变；重复preserve阶段被独占创建拒绝、原回执不变。DO断言只作本轮源码核对，**没有在真实PostgreSQL执行**，假SQL输出不充当数据库验收数字。

辅助演练首次在新镜像ID比较处退出1，关键输出为 `new-image-id.txt ... running-image-id.txt differ: byte 72, line 1`；原因为Windows假命令输出CRLF，而新参数回执由Bash printf输出LF。修正TEMP模拟驱动为Linux实际使用的LF后，在全新合成目录重跑49项全部通过；没有据此去修改生产命令或抹掉失败记录。合成镜像inspect失败和在途非零属于上述预期分支，不当作生产故障。

收尾重跑 `git diff --check`、链接检查、敏感值扫描及bash -n：20个Bash块/17个可执行内嵌脚本、11处本地链接/锚点、两份固定提交迁移SHA-256、三题原文/来源哈希与唯一修改路径均通过；两把密钥及数据库口令扫描通过，仅报结果不输出值。未跑Unit、pytest、PostgresIt，未连接生产或本地库，未执行真实备份/迁移/配置/启动/冒烟/回滚。新建提交 **`Make the runbook rerunnable and non-interactive`**，不amend、不合并、不推送；本步单文档范围优先于另建11.md的一般要求，无其它偏离。停在主负责人复审及用户明确批准上线之前。

### 第四轮返工（2026-12-01）

实际开工执行 `git status`、`git branch --show-current`、`git log -1 --oneline`，得到feat/11-release、HEAD `32e341a Make the runbook rerunnable and non-interactive`、working tree clean。用户转达的主负责人本机PostgreSQL17.11复核：首次/09后/10后只读DO正向通过，故意改错分词数组、usable_terms、GIN名称/访问方法、生成列均抛出对应STOP；应用角色补齐生产同样授权后通过；非终端产物回执重跑/不同值停止也符合预期。以上是**主负责人复核结果**，不是本轮重新执行数据库测试。

本轮只作两项修改：after-start过滤新增“私有KB_EMBEDDING跳过”，受保护项目只剩公开文档、两个公开库的活动revision和绑定；两条分流提示及开头/第2节/第7节说明同步。私有库新增、删除、上传、绑定改动均退出20，停下报告不回滚；公开库三类变化退出21，按第8节回滚。退出20后经主负责人查看diff同意，从第7节TASK11_OVERRIDES覆盖检查接着往下，**不重跑after-start**。09/10后保全仍必须完全一致，各阶段独占回执不改。前面第三轮“任意向量绑定受保护”的记录为当时规则，**已由本轮收窄为公开库绑定**。

第3节改用 `(Get-FileHash -Algorithm SHA256 app.jar).Hash.ToLowerInvariant()`；完整哈希、前12位镜像标签后缀、产物块两个参数统一使用小写值。服务器产物块严格小写校验保持，不静默转换输入。

本轮相关离线演练实际命令（仅TEMP辅助程序及合成数据，未保存到仓库）：

```powershell
. .\scripts\load-env.ps1; & 'D:\Soft\Python\Anaconda5.3.0\python.exe' 'C:\Users\Sharmoon\AppData\Local\Temp\jchatmind-release11-fourth-audit-rd8htb38\audit.py'
```

程序直接提取手册preserve.sh及产物块，仅把安装目录改到TEMP、以合成回执代替Docker/SQL输出。**28个相关离线场景全部通过**，stdin均为管道；每个preserve场景也验证重复执行被独占创建拒绝，原阶段回执不变：

| 场景 | 实测退出码 / 断言 |
| --- | --- |
| 已有私有库上传、新建私有库并上传、新建空私有库、删除私有库、已有私有库绑定变化 | 5项各返回20，打印diff及STOP_REPORT_ONLY，不输出ROLLBACK_REQUIRED |
| 公开文档哈希、公开库活动revision、公开库绑定，各仅改一项 | 3项各返回21，打印diff及ROLLBACK_REQUIRED |
| 上述8种差异分别在after-09、after-10发生 | 共16项各返回1，保持停机阶段完全一致要求，不走after-start分流 |
| after-start与基线一致 | 1项返回0 |
| 产物参数全小写、大写JAR哈希、大写标签后缀 | 3项分别返回0、1、1；两种大写拒绝均未写新镜像身份回执 |

另在TEMP的合成app.jar上实际执行PowerShell Get-FileHash及ToLowerInvariant，完整64位哈希和12位后缀均通过区分大小写的 `[0-9a-f]` 断言；此合成文件不是真实构建产物。本轮无非预期检查失败；负向用例的退出1是预期拒绝，不是运行错误。

收尾重跑 `git diff --check`、链接检查、敏感值扫描、`bash -n`：20个Bash代码块、17个可执行内嵌脚本、11处本地链接/锚点、两份固定迁移哈希、三题原文/来源哈希与唯一变更路径核对均通过；两把密钥及数据库口令扫描通过，只报结果不输出值。只改本文件并新建提交 **`Narrow the after-start rollback to public data`**，不amend、不合并、不推送。未连接生产或本地数据库，未执行真实备份/迁移/配置/启动/冒烟/回滚，未跑Unit、pytest、PostgresIt；主负责人数据库实测不冒充本轮结果。本步单文档范围优先于另建11.md的一般收尾要求，无其它偏离。等待主负责人复审及用户明确批准上线。

### 第五轮返工（2026-12-03）

起点为 `eef7ad0 Record the RAG release`。本轮开工三条命令及实际输出：

```text
git status
On branch feat/11-release
nothing to commit, working tree clean
git branch --show-current
feat/11-release
git log -1 --oneline
eef7ad0 Record the RAG release
```

本轮只修改本文件，按步骤要求不另建11.md、不改status.md，优先于AGENTS一般收尾要求；当前会话顺序完成，未开子agent或并行任务。第9节前四轮数字和旧规则是当时的历史记录；SPRING_APPLICATION_JSON“存在即停”、旧的镜像交接流程已被本轮现行第2、3节替代。12-02现网信息来自用户提供的两次执行结果，本轮没有登录服务器或访问数据库。

本轮改动：

- 第1节改为运行中的 failover4 两个 JAR/镜像身份、构建来源及源码比较依据，明确继承 label 不能标识现有 JAR；前端保留已发布的 e055ccc。第8节补充 mapper CRC32 对源码兼容判断的适用依据及限制。
- 第2节保留已执行的 TASK11_PREFLIGHT 原文，标明不重跑；补充可重跑的五回执复核、旧 SPI、bootclasspath 和环境名回执。JSON 只解析键路径，拒绝非法/重复/受禁键，记录清单并在新容器完整重查。`ABSENT` 表示“不存在”，以满足新块输出仅 ASCII 的要求。
- 第3节改成本机 JAR、精确提取6条 SPI、三种启动类路径检查、Windows OpenSSH 四文件传输、服务器从已有 failover4 构建。迁移哈希检查保留；新增严格参数/基础ID/label校验、重跑保护、层前缀及恰好多两层、运行配置一致、镜像用户读取两JAR的哈希验证。
- stage 共用 failover.sh 在第7节保全前、第8节关开关后、恢复旧镜像后三处调用。120秒内仅报检查状态；失败退出22，直接换旧镜像。退出20/21/22分流及11-S2必填证据同步更新，结束前保留旧镜像。

真实本机构建命令（仓库根，非生产）：

```powershell
git diff --exit-code c8d3d17 HEAD -- jchatmind deploy
. .\scripts\load-env.ps1; Push-Location jchatmind; try { .\mvnw.cmd -Punit clean package; $task11BuildExit = $LASTEXITCODE } finally { Pop-Location }; if ($task11BuildExit -ne 0) { throw 'Backend package failed' }
```

第一条无差异，退出0。构建退出0，关键输出：

```text
Tests run: 637, Failures: 0, Errors: 0, Skipped: 4
BUILD SUCCESS
Total time: 01:33 min
```

即633通过、0失败、0错误、4跳过。未运行pytest、PostgresIt或评测。本轮构建 app.jar 为63061258字节，SHA-256 `7b4e4936662ab1d3fd5937ad64d79e87d643ccf865ff330549528af747a8fa92`。按手册Python生成的 SPI 为23417字节，SHA-256 `1262cc628f1e24d242f92c127a9f541b7c9c67cc0f5aaac4a7ebb5471bb0b222`；同一个 app.jar 连续执行两次，SPI哈希相同、6条目集合及逐条CRC/字节核对通过。这是本轮离线产物，不预填未来11-S2的新镜像身份。

离线演练实际命令；辅助程序、模拟数据和产物均在仓库外 TEMP，直接从手册提取代码，没有复制一套另写的生产逻辑：

```powershell
. .\scripts\load-env.ps1; & 'D:\Soft\Python\Anaconda5.3.0\python.exe' 'C:\Users\Sharmoon\AppData\Local\Temp\jchatmind-release11-fifth-at88j2jj\audit.py'
```

最终退出0：**56组模拟场景通过，0组失败、0组跳过**（预期拒绝的非0退出计为场景通过）。Bash块通过文件执行，stdin为非终端；Docker及日志均为模拟，Python子进程也路由到同一假Docker，不访问真实Docker或生产。超时用模拟时钟推进，未实际等待120秒，不把它描述为现网计时。各场景校验输出不含合成环境/JSON/日志值；回执冲突还核对原回执未被覆盖。

| 类型 | 通过组数 | 核对内容 |
| --- | ---: | --- |
| 补充预检 | 9 | 首次及重跑；原五份回执分别不符；SPI、bootclasspath、环境名变化 |
| JSON键名 | 17 | 不存在；仅demo/models且含数组；平铺/嵌套retrieval、大写、下划线、连字符；spring.config.import/profiles；非法、空、非对象、NaN；各层重复键；重跑相同及第二次键名变化 |
| 构建与回执 | 19 | 首次及重跑不再构建；三种大写参数、tag后缀错误；两JAR/迁移上传哈希错误；基础ID、恶意label键、tag已有但无回执、层前缀、镜像内哈希、运行配置、label值错误；四份新回执分别不符 |
| 故障切换 | 11 | 新/旧SPI回执通过；分别缺两种日志行；active=false/disabled；SPI不符；bootclasspath缺失、两项、路径不符；容器不健康。失败均退出22并含FAILOVER_INACTIVE |

真实JDK21启动类路径三种情况均退出0，程序stdout原样为：

```text
present
JVM_STARTED
loader=null
active=true

absent
JVM_STARTED
CLASS_NOT_FOUND

missing-file
JVM_STARTED
CLASS_NOT_FOUND
```

正向另有provider日志 `address failover active: hosts=[localhost] port=443 probeTimeoutMs=800 cacheMs=30000`。这里的localhost仅为本机测试输入；不包含现网域名。负向程序把“找不到类”作为预期，因此退出0。已验证不存在的bootclasspath文件不会阻止JVM启动，不能只凭启动成功验收故障切换。

非预期辅助失败也记录：文档编辑辅助程序在Python3.7读取长中文源码时两次报 `SyntaxError: Non-UTF-8 code starting with '\xe8'`，文件字节UTF-8校验通过，补充显式编码声明后成功；仓库尚未被该失败程序改动。首轮模拟的重跑在 `STOP: NEW_ID_FORMAT` 停止，原因是Git Bash `/tmp` 路径未映射给Windows Python，模拟临时结果写到了不同位置；只修正TEMP适配器的路径转换，在全新模拟目录完成上述全部场景，未据该错误更改生产逻辑或伪造回执。

没有执行：真实镜像构建/传输、生产或本地数据库连接、生产备份/迁移/配置/重建/冒烟/回滚；这些仍由获准的11-S2执行，本轮模拟不充当现网验收。没有直接读取.env或secrets内容，Java/检查命令只通过既有load-env加载环境，不输出变量值。无未解决的离线阻碍；停在主负责人第五轮复审之前。


收尾实际命令（仓库外辅助程序）：

```text
. .\scripts\load-env.ps1; & 'D:\Soft\Python\Anaconda5.3.0\python.exe' 'C:\Users\Sharmoon\AppData\Local\Temp\jchatmind-release11-fifth-at88j2jj\final_checks.py'; if ($LASTEXITCODE -ne 0) { throw 'Final document checks failed' }; & 'C:\Users\Sharmoon\AppData\Local\Temp\jchatmind-release11-fifth-at88j2jj\check_powershell.ps1'
```

结果：22个Bash围栏块及18个可执行here-document正文通过bash -n，8段嵌入Python通过语法检查，16个PowerShell块通过解析；11处本地链接/锚点、三处共用调用及保全前顺序、TASK11_PREFLIGHT原文不变、UTF-8无BOM/LF、新块ASCII、敏感值不泄露、唯一改动路径均通过。`git diff --check` 和 `git diff --exit-code c8d3d17 HEAD -- jchatmind deploy` 均退出0。Git提示未来检出可能转换CRLF，本次工作文件及提交内容按字节检查保持LF，不修改仓库Git配置。

11-S2交付必须填写：新旧 SPI 完整 SHA-256、本机三种启动类路径检查原始输出、构建块的层前缀/+2层和镜像内两 JAR 哈希核对结果、第7节启动/第8节关开关/恢复旧镜像每次故障切换检查结果（未执行明确注明）、SPRING_APPLICATION_JSON 键名清单（不含值），以及实际版本/构建/配置、备份可读与保全、全表N/locale/pgvector/索引、09和10每步SQL及耗时、两开关/空阈值生效证据、三题首次运行/引用/时延/内容结论、保留前端与精选核对、是否回滚、没做或没验证的及原因。报告不能出现口令、密钥、私有网络地址、登录方式或完整secrets/compose。

第五轮当时的停止点是等待主负责人复审第五轮；该停止点已由第六轮更新取代。续做 11-S2 前仍须主负责人复审，并由用户在新会话明确回复「批准按手册上线」。推送 exobrain 仍为用户另定事项，不包含在本步或默认上线动作中。

### 第六轮返工（2026-12-10）

开工三条Git命令及输出：

```text
git status
On branch feat/11-release
nothing to commit, working tree clean
git branch --show-current
feat/11-release
git log -1 --oneline
48cb784 Record the delivery repair rollout and live regression evidence
```

本轮只修改本文件，按任务要求不改代码、deploy、ui、status、12-05/12-08记录或评测资产；没有连接生产/数据库，没有访问ui，没有开子agent/并行任务。补充第2节预期值来自主负责人12-10只读现网回执，并未在本轮重查现网。两个预检块与HEAD 48cb784版本逐字比较，仅将stage路径从rag-c8d3d17改为rag-0a6b6b9；历史stage仅文字说明保留，不被任何现行操作块读写。

本轮变更：

- 第1节固定源码为 `0a6b6b9a15975766a62cc4668b474fc9002ccd6a`，记录repair2现网镜像/JAR链、failover4到repair2的ZIP逐条比较、三项回答交付提交及前端接口核对。12-05模型间隔和12-08提示词保持不变。
- 第2节新stage首次独占创建后立即补充复核；必比对项限定为块实际输出/回执中的镜像标签、ID、app JAR哈希、current、SPI哈希、bootclasspath和变量名，health由续做块断言healthy；磁盘可用小于5G停止。可用内存、tag数、RestartCount、StartedAt和端口/超时/缓存数值仅列为12-10参考值，不比较、不作为停止条件；故障切换日志改由第7节检查。历史stage只作12-02记录。
- 第3节固定构建前检查、revision label和迁移导出提交到0a6b6b9；说明基础镜像取previous-image.txt且为repair2，确认没有在镜像构建块写死failover4。09/10迁移原始blob哈希保持不变；models/net源码差异为空；本轮实际构建JAR依赖清单与repair2的BOOT-INF/lib逐名逐字节相同。
- 第7节分开描述ranking FALLBACK与DELIVERY_REPAIR/ANSWER_FALLBACK，明确固定提示不检索、逐句对照gold、无检索的题不算通过，以及q2-005无检索时停止、不重发、不回滚；补回完整放行条件，并声明逐句gold判断和未验证题不作为放行依据。
- 第8节将唯一旧镜像固定为repair2，提示不得运行12-08三个stage的deploy_hotfix.py rollback，并说明mapper、检索和模型类未变化，所以51c2abe/42acdef的增量数据库兼容判断适用于repair2。
- 第9节补新stage和12-10现网身份比对要求；最新停止点更新为等主负责人复审第六轮。

实际后端构建命令（仓库根目录）：

```powershell
. .\scripts\load-env.ps1; Push-Location jchatmind; try { .\mvnw.cmd -Punit clean package; $task11BuildExit = $LASTEXITCODE } finally { Pop-Location }; if ($task11BuildExit -ne 0) { throw 'Backend package failed' }
```

结果：

```text
Tests run: 669, Failures: 0, Errors: 0, Skipped: 4
BUILD SUCCESS
Total time: 01:31 min
```

即665通过、0失败、0错误、4跳过。本机app.jar为63,071,574字节，SHA-256 `b83c54197379455140523e33618e05ea1886264b479fc6ed9c416fbd2ff23dac`。HEAD与repair2各有149个BOOT-INF/lib依赖JAR文件，逐名逐字节比较新增、缺少、内容改变均为0。按手册SPI提取程序对同一构建JAR实际运行两次，均输出 `PASS: SPI entries=6; CRC and bytes match app.jar`、SPI SHA-256 `1262cc628f1e24d242f92c127a9f541b7c9c67cc0f5aaac4a7ebb5471bb0b222`；SPI为23,417字节。

从固定提交核对的迁移及源码命令结果：

```text
git diff --exit-code c8d3d17 0a6b6b9 -- jchatmind/src/main/java/com/kama/jchatmind/models/net
exit 0; no differences

20261129-09-drop-ivfflat.sql ccee5963d7b88304773c18a940d8e1d652a025bf4b7ecb951b874c648db8f8e6 identical at c8d3d17 and 0a6b6b9
20261130-10-keyword-search.sql 5fc6f6cedbe03d32781e51a2d44c288aed6655a831128ca18c9bd04f31d12697 identical at c8d3d17 and 0a6b6b9
```

`git log --format='%h %s' c8d3d17..0a6b6b9 -- jchatmind/src/main`和`git diff --stat c8d3d17 0a6b6b9 -- jchatmind/src/main`的原样输出已列在第1节。controller/auth/execution/runs/ingestion/citation/DTO/VO/SSE路径差异检查退出0；独立的DemoCatalogService差异仅为sourceAnswer展示说明，diff已列在第1节。

实际执行JDK21三种启动类路径程序，三次退出0，stdout如下：

```text
present
JVM_STARTED
loader=null
active=true

absent
JVM_STARTED
CLASS_NOT_FOUND

missing-file
JVM_STARTED
CLASS_NOT_FOUND
```

正向初始化日志为 `address failover active: hosts=[localhost] port=443 probeTimeoutMs=800 cacheMs=30000`；localhost仅为本机输入。缺SPI及SPI路径不存在时JVM都能启动但找不到provider，不能仅用JVM启动作为故障切换验收。

本轮离线审计实际命令（标准库Python；TEMP辅助脚本直接提取手册代码；合成目录、合成Docker/日志/环境、没有真实PostgreSQL或网络调用）：

```powershell
. .\scripts\load-env.ps1; & 'D:\Soft\Python\Anaconda5.3.0\python.exe' 'C:\Users\Sharmoon\AppData\Local\Temp\jchatmind-release11-sixth-20261210\audit.py'
```

退出0。57组离线shell模拟场景全部通过：首次stage mkdir/紧接续做和重复mkdir拒绝1组；原五份回执、SPI、bootclasspath、环境名续做与不匹配停止9组；SPRING_APPLICATION_JSON键审计17组；镜像构建/参数/哈希/基础ID/层/label/配置/重跑回执19组；故障切换状态、SPI、bootclasspath与日志11组。模拟repair2使用5个基础层（比failover4合成基线多3层），候选镜像保留所有5层并恰加2层；revision label为0a6b6b9完整哈希。另有22个Bash围栏块、4个内嵌Bash脚本、8段Python通过语法检查；SPI提取/迁移blob检查2项通过，JDK检查3项通过。假Docker输出不代表真实镜像构建或生产验证。

未执行真实生产预检、镜像构建/传输、数据库连接、备份、迁移、配置切换、线上启动/冒烟/回滚，也未执行PostgresIt、pytest或评测；不把模拟输出说成生产结果。两次补丁编辑命令因上下文不匹配未应用，之后拆分为有效的小块完成；失败未更改仓库文件、没有造成验证数据缺失。终端曾提示Git将来检出可能转换CRLF，本文件逐字节检查维持UTF-8无BOM和LF。等待主负责人复审第六轮；不进入11-S2。

收尾交接：11-S2仍需重新核对第2节可观察值及 `/opt/exobrain/release-staging/rag-0a6b6b9`；镜像标签/ID、app JAR哈希、current、SPI、bootclasspath或4个故障切换变量名与预期不同即停止，续做块health断言失败即停止，`df -h .`可用空间小于5G即停止。可用内存、tag数、RestartCount、StartedAt及三个故障切换数值是12-10参考值，不比较、不因此停止；日志由第7节检查。必须填写本机新产物哈希/SPI/启动类路径、镜像基础层前缀并恰加两层和镜像内JAR哈希、真实数据库备份/迁移及逐步耗时、检索配置生效、每题检索/ranking/引用/gold逐句内容、DELIVERY_REPAIR与ANSWER_FALLBACK事件、前端/精选、回滚和未验证项。不得把交付事件回退当ranking FALLBACK。不得出现secrets、私有连接信息或完整compose/YAML。

### 第六轮复审后修改（2026-12-10）

- 第2节把硬性核对限定为两个预检块实际输出或写入的镜像标签/ID、app JAR哈希、current、SPI哈希、bootclasspath及变量名；health由续做块断言healthy，磁盘不足5G时停止。可用内存、tag数、RestartCount、StartedAt和端口/超时/缓存数值明确降为12-10参考值，不比较、不作为停点；日志只在第7节检查。两个预检块未改，也未增加命令。
- 第7节补回放行条件：q2-005真实检索且reranker/keywordStatus为APPLIED、pipeline为hybrid；其它实际检索的reranker为APPLIED；三题实际给出的引用可打开原文；q2-058未编造。逐句gold判断和未检索题的“未验证”结果需如实记录并交主负责人判断，不作为放行依据。
- 第五轮文末停止点改为历史描述，说明已由第六轮取代，消除多个“当前停止点”的歧义。

**当前停止点：等主负责人复审第六轮。用户明确批准按手册上线前不进入11-S2。**
