# RAG 后端上线手册（2026-12-01，11-S1 待审）

## 0. 执行边界与分工

执行人：本步由当前会话编写，主负责人审查；预计审查 15～20 分钟。后续各节的生产命令均由**获得用户明确批准的 11-S2 执行人**操作，主负责人复核回执。

本文件是操作计划，不是发布记录。11-S1 没有登录服务器、连接生产库、读取服务器 compose/secrets、构建镜像或执行生产命令。主负责人审完手册后，仍须用户明确回复 **「批准按手册上线」**，才能进入 11-S2。没有此授权就停在文档交付；不合并、不推送。

沿用 [status 第17节](status.md) 的 `hot-upgrade-20261111-233414-6c3292da4de2`：在现有安装目录中备份、替换后端镜像、重建 app、检查真实游客运行。只增加本次必需的 09→10 增量迁移和私有检索配置。保留现有 PostgreSQL/文档卷、模型加密主密钥、账号、知识库绑定、活动 revision、助手提示词、公开白名单、精选、Nginx 和前端 current 指向；不重导语料、不重建向量。

操作依据：

- [deploy/README：Build](../../../deploy/README.md#build)、[Runtime and updates](../../../deploy/README.md#runtime-and-updates)、[Verification record](../../../deploy/README.md#verification-record)。Build 中全栈发布的前端构建步骤不用于本次仅换镜像的热升级。
- [status 第11、13、14、17～19节](status.md)，以及 [11-11 修复/验收记录](20261111-source-answer-fixes.md)。旧发布的镜像、备份位置和通过数只作历史依据。
- 本次配置决定以 [10.md 第5节](10.md#5-结论与收尾) 和 [status 第19节](status.md) 为准，第18节的旧阈值决定已失效。

下文 Bash 块只供 11-S2 在既有安装目录本地执行，不包含服务器登录方式。`/opt/exobrain` 是 deploy/README 的目录约定，执行时核对；若现值不同，先记录差异，不把模板覆盖到现网。凡有失败、现值不符或待填项未确认，停止后续变更并报告；已经切换后按第8节回滚。

## 1. 版本与本次一起交付的改动

执行人：11-S1 编写人已查本地 Git；11-S2 执行人复核源码/产物，用户决定是否另行推送。预计 5～10 分钟，不计构建。

### 代码与镜像身份

- 后端源码固定为 **`c8d3d17`**。本手册提交只增加文档，不改变该版后端。11-S2 若 HEAD 又有代码变化，停止并重新审查，不换一个提交继续构建。
- 用户提供及第17节记录的生产镜像是 **`exobrain:20261111-6c3292da4de2`**。历史 JAR SHA-256 是 `6c3292da4de2cb82a6d8e7e342878acac70c2e6be8d4fae90a364dd1805f4fce`。这是 11-11 打的产物，对应源码后来分批在 11-14 提交，**没有一个 Git 提交可与该镜像逐字节对应**。不能把下方比较锚点写成旧镜像的精确源码或宣称已做过旧二进制兼容实测。
- 新标签沿用 11-11 的 `exobrain:<构建日YYYYMMDD>-<JAR_SHA256前12位>` 规则；构建日和短哈希由实际产物产生，**不预填 JAR 哈希**。源码提交另记 `c8d3d17`。待填：新标签 `________`；完整 JAR SHA-256 `________`；镜像 ID/架构 `________`。
- 生产当前标签和 JAR 身份在 11-S2 按第2节复核；若不同于上面的历史记录，停下报告，不直接覆盖。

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

### 保留旧前端的接口核对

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

第二条显示工具信封 schemaVersion 仍为1，新增可空 `ranking`、`rerankScore`，原字段/旧构造器保留，null 不输出；不是新增或重命名 HTTP/SSE/引用接口。引用登记、公开精选投影、请求/响应 DTO、游客/账号路由和运行读取 API 均在第一条的无差异范围内。关闭两开关的历史字节测试来自 `472ac6b`；不声称本步又在历史生产 JAR 上执行。源码核对支持保留旧前端，真实旧前端兼容仍由11-S2冒烟验收。

11-17 的 `8730b02`、`e5602aa`、`e055ccc` 没有发布记录，本次**不构建/不发布前端，也不切 current**；是否另发由用户决定。历史前端目录 `source-answer-20261111-223318-c2eee0126e90` 仅作预期，现值在第2节待填。

现有 Build/热升级说明不要求先推送 Git 远端；status 第3节曾把推送 `exobrain` 和触发 CI 作为单独获准的动作。**用户决定项：是否另行授权上线前推送 exobrain/main（可能触发CI）**。本手册不包含推送命令，11-S1不推；若另有外部流程要求推送才能取源码，停下等用户决定，不自行推送。

## 2. 11-S2 只读预检与待填现值

执行人：11-S2 执行人查询，主负责人核对；预计 5～10 分钟。此节读完、填完并通过后才进入停写。这里只给查询，不代表11-S1已经读取服务器。

在安装目录执行，只输出指定字段，不运行完整 `docker inspect`、`docker compose config` 或 cat 私有配置：

```bash
cd /opt/exobrain
TASK11_APP_CID=$(docker compose ps -q app)
docker compose ps
docker inspect --format '{{.Config.Image}} {{.Image}}' "$TASK11_APP_CID"
readlink -f current
df -h .
```

核对现存卷映射时仅看挂载目标/卷名/只读状态；按完整对象排序比较，不能再次把 Mounts 数组的顺序变化判成数据变化（11-12教训）。勿把全量环境、密钥或私有 compose 内容写入公共报告。

下列 SQL 通过现有数据库服务的本地 psql 执行（角色名 `exobrain`、库名 `exobrain` 是 deploy 约定，11-S2先核对；现值不同停止确认）。不经任何远端数据库地址，不把口令放命令行：

```bash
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
SELECT s.kb_id, s.active_revision_id, s.active_index_version, count(c.id) AS active_chunks
FROM exobrain_kb_index_state s
LEFT JOIN chunk_bge_m3 c ON c.kb_id = s.kb_id AND c.revision_id = s.active_revision_id
GROUP BY s.kb_id, s.active_revision_id, s.active_index_version ORDER BY s.kb_id;
SELECT b.kb_id, m.id AS model_id, m.protocol, m.provider_model, m.dimensions, m.enabled,
       (rtrim(m.base_url, '/') = 'https://api.siliconflow.cn/v1') AS expected_endpoint
FROM exobrain_kb_embedding b JOIN exobrain_model m ON m.id = b.model_id
ORDER BY b.kb_id;
COMMIT;
SQL
```

ivfflat预检必须恰好1条，且名字为 `idx_chunk_bge_m3_embedding`；0条、多条或异名都停止报告，不临场改DROP对象。上方DO只读系统目录，不执行DDL；不满足即抛错，psql因ON_ERROR_STOP非0退出，不进入备份/迁移。

这里只查询允许上线的 KB 绑定、模型协议/名称与端点是否匹配，不取 `encrypted_api_key` 或解密值。两个公开库必须是已发布 `body-v1` revision，绑定的模型是可用的 OpenAI 协议、SiliconFlow `BAAI/bge-m3`、1024维。Java重排复用这一绑定的端点和已加密凭据，请求 `/rerank`、模型 `BAAI/bge-reranker-v2-m3`；不读取评测用 `EXOBRAIN_EVAL_RERANK_API_KEY`。凭据可否调用重排由第7节真实 Java 冒烟确认，不能凭离线 Python 结果认定。

私有配置现值只读提取 `app.retrieval` 的允许项；下面适用于现有块式 YAML（app顶层、子键2空格）。若用流式、锚点、额外配置导入或别的缩进，停止用此提取结果作决定，改由运维在受限环境解析，仍只抄允许项：

```bash
bash <<'TASK11_OVERRIDES'
set -euo pipefail
cd /opt/exobrain
TASK11_APP_CID=$(docker compose ps -q app)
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
docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' "$TASK11_APP_CID" |
  awk '/^SPRING_APPLICATION_JSON=/ {present=1}
    END {
      print "SPRING_APPLICATION_JSON: " (present ? "存在（停止并报告）" : "不存在");
      if (present) exit 1
    }'
TASK11_OVERRIDES
```

所有 `APP_RETRIEVAL_` 开头的变量都打印名字和值（这些是检索参数，不是密钥），覆盖Spring Boot去连字符的 `APP_RETRIEVAL_TOPK`、`APP_RETRIEVAL_RERANK_MINSCORE`，也保留带额外下划线的写法供核查。JAVA_TOOL_OPTIONS及.Path/.Args只输出含 `app.retrieval` 的项，其余内容不打印；若参数的值分在下一项、带空白或引号而不能据当前输出确定完整值，停止报告，不临场猜。SPRING_APPLICATION_JSON只报存在/不存在，变量即便空值也算存在，awk退出1，**存在就停止，不打印其值**。任一inspect/awk命令失败也停止，不以空输出代表无覆盖。

缺项按固定源码默认值解释，私有文件、容器环境和启动参数的覆盖项逐项核对，不能只看一份YAML就认定有效值。若发现其它配置导入或无法确定优先级，停止报告，先补审手册。私有配置中的参数若已被改成与第6节不同的值，停下记录，不自行调参或顺带更改模型接入。

| 11-S2 待填项 | 本步状态 / 预期 |
| --- | --- |
| 查询时间、执行人、安装目录 | `________`，未查询 |
| 当前镜像标签 / ID / JAR哈希 | `________`；预期标签见第1节，未实测 |
| current 解析后的前端目录 | `________`；切换前后应一致 |
| pgvector版本、datcollate/datctype/provider | `________`；查pg_database，不用 `SHOW lc_ctype` |
| chunk全表行数N / 正文字节 / 表及索引大小 | `________`；包含历史revision，不能用150活动块替代全表N |
| chunk索引清单 / ivfflat数量及名称 / 09、10是否尚未执行 | `________`；ivfflat必须唯一且名为idx_chunk_bge_m3_embedding，否则停止 |
| 两公开库KB / 活动revision / 活动chunk数 | `________`；保全前后逐项对照 |
| 绑定端点/协议/模型/维度核对 | `________`；只记通过与否，不记凭据 |
| 私有检索配置/环境覆盖的逐项现值 | `________`；按第6节表核对 |
| 可用备份空间、迁移估时及停写窗口 | `________`；不足不开始停写 |

## 3. 构建与准备镜像（尚未执行）

执行人：11-S2 执行人；预计 5～15 分钟（依缓存/传输，停写前完成）。主负责人核对提交、产物哈希和镜像身份。

采用 deploy/README 的 JDK21/Maven wrapper + 干净镜像上下文，只打后端。以下 Windows 命令从 `D:\Code\Java\JChatMind` 执行，每条涉及Java先load-env；`-Punit`采用当前确定性单元配置，是原Build选择器的现有替代入口，不执行模型示例或真实数据库检查：

```powershell
git diff --exit-code c8d3d17 HEAD -- jchatmind deploy
. .\scripts\load-env.ps1; Push-Location jchatmind; try { .\mvnw.cmd -Punit clean package; $task11BuildExit = $LASTEXITCODE } finally { Pop-Location }; if ($task11BuildExit -ne 0) { throw 'Backend package failed' }
```

第一条必须无差异；源码固定c8d3d17，若本手册之后又改过后端，不继续。真实执行时保留脱敏构建摘要和退出码。当前主负责人验收是 Unit637总数/633通过/4跳过、pytest233；它不是11-S1或未来构建的实跑结果，未来构建仍需通过。

在仓库外新建仅含 `app.jar` 和仓库 `deploy/Dockerfile` 的干净目录，将 `jchatmind/target/jchatmind-0.0.1-SNAPSHOT.jar` 复制为 `app.jar`；用 `Get-FileHash -Algorithm SHA256` 记全哈希，取前12位作第1节标签。按Build节执行 `docker build -t <新标签> -f Dockerfile .`，记录镜像ID/架构，确认与生产架构一致。打包/传递镜像沿用既有产物交接方式；在执行目录装载并核对后，先验证新旧标签都可用，再停写。构建上下文不含 `.env`、secrets、UI产物或任何生产配置。

待填：构建命令实际结果 `________`；JAR大小/哈希 `________`；新镜像标签/ID/架构 `________`；产物交接与装载核对 `________`。不因源码尚未推送就擅自推送 `exobrain`。

## 4. 短暂停写与一致备份

执行人：11-S2 执行人；主负责人核对备份清单/可读性。预计备份 2～10 分钟（以数据量/磁盘为准）；迁移和重启另预算 2～5 分钟。向用户报告实测停写起止，不能把估计说成承诺。

预检/镜像准备完成后，沿用 Runtime and updates 的同一静默窗口备份库、文档和配置。先执行下面只读SQL，分别数运行、对话队列、导入队列的在途条数，**三项都是0才可以stop app**；任一非0就等待任务自然结束，重新执行本查询，不改队列、不强行置终态。随后stop app暂停包括worker在内的应用写入，PostgreSQL保持运行。期间旧页面/API可能暂不可用，前端current不切换。

```bash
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
TASK11_BACKUP="backups/pre-rag-${TASK11_STAMP}"
mkdir "$TASK11_BACKUP"
printf 'Backup directory: %s\n' "$TASK11_BACKUP"
TASK11_APP_CID=$(docker compose ps -q app)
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
printf '%s\n' 'Backup passed; app remains stopped for the approved migration steps.'
TASK11_BACKUP_SCRIPT
)
```

文件写入成功后，先语法检查，再执行；任一步非0都停下，不执行后面的迁移：

```bash
bash -n backups/backup-rag-20261201.sh
bash backups/backup-rag-20261201.sh
```

**脚本中途失败的恢复命令**（此时尚未修改compose或私有配置）：不重建、不迁移，先启动原来的容器，再轮询健康。此块也在bash子进程中运行，失败保留登录会话，报告实际退出码/状态，不宣称已恢复：

```bash
bash <<'TASK11_RECOVER_OLD'
set -euo pipefail
cd /opt/exobrain
docker compose start app
TASK11_APP_CID=$(docker compose ps -q app)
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

脚本因在途非0而退出时，app本来未停；只等待后报告，不改队列。重新备份须在用户/主负责人知情后使用新的时间目录，不能把不完整目录当成功备份。成功时 `cmp` 不输出内容、`diff -rq` 只报告不同文件名（没有差异时无输出），任一差异都会使脚本失败；不运行会打印密钥字节的diff或cmp选项。若已切换新版本后失败，改用第8节回滚。

`secrets`备份含私有运行配置、持久模型加密密钥和既有密码文件，只放本次权限受限目录，保持原属主/权限，不展示内容、不进Git/报告；若预检发现密钥/配置实际位于目录外，先按现有挂载源补齐受限备份，未齐不继续。保留前端current目录和Nginx现配置；把现有站点/网关配置另存到同一受限备份中，源位置由运维沿用现网约定核对，本手册不更改它们。

`pg_restore --list`和全流解码只证明dump可读，不冒称已经完成另库恢复演练。文档压缩包须能列出完整文件并与停写前清单/来源哈希核对；加密主密钥备份须字节比对一致、权限保持，不能生成新主密钥替代。记录既有账号/模型绑定、13公开原文来源指纹、活动revision、10精选/19引用的保全基线，以现查为准，不拿历史数量替代查询。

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

只执行这两个迁移，不在现有库装 `db/jchatmind.sql`，不重跑01～08、不删卷。迁移文件从c8d3d17交接到仓库外发布暂存目录，执行人核对哈希后设置 `TASK11_STAGE` 指向该目录；路径待填 `________`。两次psql各自ON_ERROR_STOP，锁等待5秒、单条语句120秒，出现错误即停止：

```bash
bash -s -- "$TASK11_STAGE" <<'TASK11_MIGRATE09'
set -euo pipefail
TASK11_STAGE=$1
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

必须返回 `ivfflat_absent=t` 且 `ivfflat_count=0`；既查预期名字，也查表上所有USING ivfflat定义。任一不符DO抛错、bash子进程退出，停止报告，不临场删除其它索引。并重查第2节行数/活动revision无变化，再执行10：

```bash
bash -s -- "$TASK11_STAGE" <<'TASK11_MIGRATE10'
set -euo pipefail
TASK11_STAGE=$1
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
SET LOCAL ROLE exobrain_app;
SELECT count(*) AS readable_rows, count(search_tsv) AS readable_tsv FROM public.chunk_bge_m3;
SELECT cardinality(docask_search_terms('混合检索 NO_ANSWER_PRODUCED')) AS usable_terms;
SELECT count(*) AS probe_matches FROM public.chunk_bge_m3
WHERE search_tsv @@ docask_search_query('混合检索 NO_ANSWER_PRODUCED');
ROLLBACK;
SQL
TASK11_MIGRATE10
```

预期：ivfflat_absent=t且ivfflat_count=0（任一不符停止）；生成列attgenerated=`s`；GIN存在且valid/ready均t；chunk_rows=N、body_without_tsv=0、inconsistent_tsv=0；分词输出与[10-S2](10.md#2-数据库层)原样一致：**`{answer,no,produced,合检,检索,混合}`**；应用角色可读search_tsv、usable_terms=6，匹配数照实记录，不设必须大于0的假断言。SET LOCAL ROLE核对的是实际受限角色的表/函数权限，不仅是管理员能查询。此角色名若不符预检，先报告。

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
| app.retrieval.top-k | 3 | c8d3d17的application.yaml默认值，S4固定参数 |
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

09冻结的t*=0.341未被改写，但任务10预登记复核显示D在v2 test误拒7/20（95%区间约18%～57%）、dev误拒6/30、test口语改写4/4误拒，故不纳入生产。v2就是两公开库原文，生产检索词多由模型生成，风险不能忽略；v2无答案仅10题，不在此另定阈值。重排排序仍开启；混合只通过门槛，B→D Hit@1改善2/退步1，不能宣称明确提升。

仓库application.yaml仍两开关false、两阈值空，**不改默认配置文件**；仅11-S2的私有配置按本节变更。修改后再做第2节限定项查询和覆盖核对，不输出其它私有内容，不换模型密钥，不添加评测用密钥变量。

待填：私有限定差异复核 `________`；参数/覆盖项一致 `________`；文件权限与主密钥保全 `________`。

## 7. 启动、真实游客冒烟与放行

执行人：11-S2 执行人；主负责人逐条核对实际运行/原文，用户验收旧前端可用。启动预计 1～3 分钟，冒烟 5～10 分钟（模型节奏/故障可延长）；逐题串行，不并发压测。

迁移和配置核对通过后，只把服务器compose的 `services.app.image` 换为第3节已经核对的新标签。保留其余compose字段/环境/挂载/运行参数；不覆盖整份模板，不改前端或网关。用已有热升级重建方式：

```bash
docker compose up -d --force-recreate --wait app
docker compose ps
readlink -f current
```

核对app healthy、镜像ID和JAR哈希匹配交接产物、current与备份一致、数据库/文档卷和密钥挂载未改变；日志从本次启动时刻开始查看安全诊断，不导出全量配置/请求。写入放开时间与停写总时长据实记。按Runtime and updates保留基本检查：首页、公开目录、旧精选、原文预览、SSE、未登录管理访问拒绝、两不同游客隔离；只用游客免登录完成本节新问答，不索要真实账号/生产口令。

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

冒烟逐题记录实际引用的documentId/文件名/sourceHash/startLine/endLine、哈希是否等于上表、行范围是否覆盖gold；无引用则记“无引用，未覆盖”，不足说明证据不算HPA答案。**未覆盖gold不单独触发回滚**，如实保留首轮运行并交主负责人判断。放行条件仍是：重排和关键词路APPLIED（术语题pipeline=hybrid）、引用能打开原文、无答案题不编造；FALLBACK仍按下文回滚。这只是三题上线冒烟，不重跑离线评测，不把结果写回题集、冻结记录或已有运行目录，也不把命中/覆盖情况作为评测数字报告。

这是**Java重排与混合检索第一次真实服务商调用**，离线单元和Python评测不替代此验证。每个实际KnowledgeTool结果须见 `ranking.reranker=APPLIED`；术语题的已发布正文库检索须见 `ranking.keywordStatus=APPLIED`、`ranking.pipeline=hybrid`（正常另两题也检查）。有候选时查看candidates/keywordCandidates及各阶段耗时，记录真实数，不预填20。若没发生真正检索、ranking缺失或为OFF，这项未验证，不能用回答成功冒充通过。

任何重排或关键词 **FALLBACK即不放行，先按第8节关两开关并重建app，再查安全reason/SQLState**，不靠重复提问碰一次成功掩盖。NO_TERMS是合法无词状态，但本术语题不应如此；遇到它记录实际模型query在受限回执中并停止验收，不能现场改分词规则。不能把模型调用本身的超时与重排TIMEOUT混为一类。

min-score和max-distance都空：有候选时检索层不按分数/距离拒答（空索引/无候选原状态仍保留）。无答案题不要求检索返回NO_MATCH，只核对真实检索后有没有说明资料不足、有没有编造。低分不是概率；不展示所谓置信度百分比。

### 到哪里看ranking和耗时

沿用第17节查真实run→工具结果→来源核对的办法：

1. 在旧前端展开“执行过程”，取得本次run状态/耗时；同一游客Cookie读取 `GET /api/demo/chat-sessions/<sessionId>/runs`、`GET /api/demo/runs/<runId>`，检查MODEL_CALL、TOOL_CALL、RETRIEVAL、PERSIST_MESSAGE及是否有DELIVERY_REPAIR/ANSWER_FALLBACK。只查看自己的新会话。
2. **run.events的RETRIEVAL.detail只有OK/NO_MATCH等短状态，不含ranking。** 读取 `GET /api/demo/chat-messages/session/<sessionId>`，在 `data.chatMessages[]` 选择role=tool、`metadata.runId`等于本run且 `metadata.toolResponse.name=KnowledgeTool` 的消息；将其 **content字符串解析为JSON**，读取顶层ranking。相同信封也在 `metadata.toolResponse.responseData`。旧UI若未直接展示JSON，用浏览器Network该响应核对，不为此改前端。
3. 数据库只读交叉核对时，以本次session/run的参数定位，不全库导出聊天或正文。示例传入非敏感的session/run UUID（只在11-S2填写）：

```sql
-- psql用 -v session_id=<本会话UUID> -v run_id=<本次UUID> 传值。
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
```

ranking.latencyMs是Java重排耗时；RETRIEVAL/TOOL_CALL事件含整个检索/工具阶段，run.duration_ms还包括模型与多步执行，不能把它们当单次重排耗时。当前产品没有单独的keywordLatency字段，不伪造关键词专属时延。记录本机/线上实际测量位置及耗时，不把Python p95当Java结果。

逐条点击来源，调用既有 `/api/demo/documents/<documentId>/content` 打开原文，对照documentId、来源哈希、行号和节选；验证旧精选原文仍可打开。完整来源不等于语义正确，尤其复合问题与故障参考要人工核对。每题记录 `题号 / session / run / 实际检索次数 / ranking / 引用文件名与documentId / 实际sourceHash / 实际行范围 / 哈希匹配与gold覆盖（是或否）/ 耗时 / 内容结论`，失败原样记录，保留首轮回执；gold未覆盖交主负责人判断，不自行增加回滚条件。

安全日志的重排格式为 `Rerank failed: reason=..., httpStatus=..., latencyMs=...`，reason包括TIMEOUT、PROVIDER_ERROR、INVALID_RESPONSE、UNSUPPORTED_PROTOCOL；不记录问题、候选正文、请求头、密钥或服务商原始错误体。关键词日志为 `keyword fallback: <异常类> [SQLState=.....]`，信封keywordStatus给FALLBACK但不另设关键词reason字段，诊断从该安全日志取得。未获准不为了诊断打印完整Throwable或凭据。

待填：三题逐项回执 `________`；Java APPLIED证据 `________`；旧前端/API/引用/保全检查 `________`；放行或回滚决定 `________`。

## 8. 回滚（先关开关，仍有问题再换旧镜像）

执行人：11-S2 执行人立即止损，主负责人核查；第一步预计 1～3 分钟，换镜像再预留 1～3 分钟。不删卷、不还原整库去覆盖上线后新增聊天。

1. **最快路径：** 在第6节同一私有app.retrieval块中把 `rerank.enabled=false`、`hybrid.enabled=false`，min-score/max-distance仍空；保留其它配置/权限。执行 `docker compose up -d --force-recreate --wait app`，确认健康和游客向量检索恢复。不是只关hybrid而保留已失败的重排。首轮失败证据保留，随后查第7节安全reason。
2. **仍不恢复：** 从本次备份的previous-image.txt/ID取**实测旧标签**（预期 `exobrain:20261111-6c3292da4de2`），只把compose的app.image换回它，并恢复备份中的私有配置；核对其余compose字段无变化，重建app并等待健康。需要从归档装载旧镜像时先核对ID。保留current、Nginx、模型密钥与数据卷，本次无前端变化，不切到11-17新版。确认健康、游客问答/来源/精选后再结束故障窗口。
3. **数据库迁移留存：** 09已删ivfflat不重建，10的函数、search_tsv和GIN可保留，不做反向DDL、不重导正文。10若事务未成功，仅按实际状态记录，不假称已迁移。数据库损坏/备份恢复属另一个破坏性操作，停下报告，不能自动用dump覆盖正在使用的库。

### 旧代码对增量数据库的兼容依据

11-S1实际使用Git查11-14那批源码：

```powershell
git show 51c2abe:jchatmind/src/main/resources/mapper/ChunkBgeM3Mapper.xml
git show 51c2abe:jchatmind/src/main/java/com/kama/jchatmind/model/entity/ChunkBgeM3.java
git diff --exit-code 51c2abe 42acdef -- jchatmind/src/main/resources/mapper/ChunkBgeM3Mapper.xml jchatmind/src/main/java/com/kama/jchatmind/mapper/ChunkBgeM3Mapper.java jchatmind/src/main/java/com/kama/jchatmind/model/entity/ChunkBgeM3.java
git diff --exit-code 42acdef c8d3d17 -- jchatmind/src/main/java/com/kama/jchatmind/model/entity/ChunkBgeM3.java
```

两条diff退出0。旧实体没有search_tsv；XML的insert/insertIndexed、updateById、selectById、similaritySearch、searchScoped均显式列出读写列，未把生成列纳入写入，也不按列位置映射。因此新增search_tsv不影响旧列读写，旧INSERT/UPDATE由数据库自动生成新列（应用角色的函数权限须通过第5节核对）。向量排序是 `ORDER BY embedding <-> ... LIMIT ...`，没有强制索引名/计划提示；删ivfflat后仍能用精确L2查询，代价可能增加。旧代码不会调用新关键词函数；增量迁移不改旧列/类型/KB或revision过滤。

这是**查源码得出的读写兼容判断**，不是对无法精确映射的11-11旧JAR做过实际回滚演练的声明。11-S2若真的换回旧镜像，必须验证实际旧二进制的查询、正常写消息及既有引用；不以本段代替现场验收。sourceAnswer/账号权限/前端保留，不能为恢复接口而放宽网关鉴权。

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

11-S2交付必须填写：实际版本/构建/配置、备份可读与保全、全表N/locale/pgvector/索引、09和10每步SQL及耗时、两开关/空阈值生效证据、三题首次运行/引用/时延/内容结论、保留前端与精选核对、是否回滚、没做或没验证的及原因。报告不能出现口令、密钥、私有网络地址、登录方式或完整secrets/compose。

**当前停止点：等待主负责人审查本手册；之后仍等待用户明确说「批准按手册上线」。** 推送exobrain和11-17前端发布均为用户另定事项，不包含在本步或默认上线动作中。
