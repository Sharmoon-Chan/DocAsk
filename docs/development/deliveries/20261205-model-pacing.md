# 2026-12-05：取消线上模型请求的固定等待

## 交付报告 20261205-model-pacing

- 分支 / 起始提交：`feat/11-release` / `f5a87e2 Base the release runbook on the running failover image`。开工 `git status --short` 无输出；本次本地提交仅保存本报告，生产应用沿用原镜像。
- 用户授权：用户要求缩短间隔，说明已使用 DeepSeek 官方 API，并明确“如果不需要减速就不等”；随后提供 SSH 目标并询问是否由文件动态配置。本次只调整正常请求的固定间隔，不执行任务 11-S2 的 RAG 升级。
- 做了什么：核对配置覆盖关系，将三处 `10000` 统一改成 `0`；备份后重建 app；核对应用健康、原 JAR/SPI 和故障切换；在公开浏览器新建三个游客会话复测，并只读核对这六条前后对照运行。

## 配置事实与生效方式

| 位置 | 配置项 | 修改前 | 修改后 |
| --- | --- | ---: | ---: |
| `/opt/exobrain/secrets/application-prod.yaml` | `app.models.min-interval-ms` | 10000 | 0 |
| `/opt/exobrain/compose.yaml` 的 app 环境变量 | `APP_MODELS_MIN_INTERVAL_MS` | 10000 | 0 |
| 同一 compose 中 `SPRING_APPLICATION_JSON` | `app.models.min-interval-ms` | 10000 | 0 |

这三处都真实存在，不能只改私有 YAML。该场景下 JSON 配置优先于普通环境变量和文件。`ModelRequestPacer` 构造器通过 `@Value` 读取值并存到 `final minIntervalMs`，没有文件监听或热刷新：文件负责配置，应用启动时生效。修改容器环境变量需重建容器；本次已实际完成。

间隔为 0 时，`reserveDelayNanos()` 直接返回 0，不在正常模型请求前主动睡眠。已有的有界故障重试与 `Retry-After` 处理继续生效；这不表示服务商永远不会排队或限流。

## 操作与保全

1. 通过已配置 SSH 目标执行受限 Python 检查，只输出间隔值、必要配置键名、状态和哈希，不输出密钥、完整私有 YAML、环境变量全集或原始日志。
2. 核对 compose 与运行容器环境一致、镜像标签实际指向原镜像、挂载一致。生产实际 `app.runs.max-concurrent-runs` 为 1；本次未调整并发。连接/读取超时仍为 5/30 秒。
3. 两次只读查询确认 `QUEUED` / `RUNNING` 数量为 0，其中第二次在写配置和重建之前执行。
4. 创建 `/opt/exobrain/backups/pre-model-pacing-20261205T103409Z/`，目录权限 0700；两份原配置备份和回执权限 0600。备份留在服务器，不复制进 Git。
5. 按 YAML 节点位置替换三个数值，保留其他原始内容。用解析后的结构逐项比较，确认差异仅为这三个间隔值。原 compose 属主/权限为 `0:0 / 0644`，原应用配置为 `10001:10001 / 0400`，修改后保留。
6. compose 校验通过后，仅重建 app，沿用 `exobrain:20261114-failover4`，没有构建或拉取新镜像，没有重启数据库。

服务器回执：

- `receipt.json`：修改前后配置哈希、原/新容器 ID、相同镜像身份、三个变更项。
- `pacing-verification.json`：本次六条指定运行的真实摘要/事件、浏览器测量说明及健康结果。
- 验证回执 SHA-256：`d1a68d0f77eb313c1d26522590113b4cbca42b7802dbb5ec765d7ec2d113706b`。
- app.jar SHA-256：`a1f9aa40dc9e161b28f310860678b6ce6e97e621c2528b1fb72318189e83dcac`，与重建前一致。
- failover-spi.jar SHA-256：`8da544ffa38ca47c3d4b2269b4b4abee5f9b3dbc2e1235cbc0c737ce692a9432`，与重建前一致。

## 运行的命令和结果

以下为本次实际执行的命令或程序中的原始调用片段，动态容器 ID 由 `docker compose ps -q app` 取得。

```text
git status --short
git branch --show-current
git log -1 --oneline
```

开工输出：工作区干净；`feat/11-release`；`f5a87e2 Base the release runbook on the running failover image`。

```text
docker compose config --quiet
docker compose exec -T postgres psql -X -U exobrain -d exobrain -At -v ON_ERROR_STOP=1 -c "BEGIN READ ONLY; SELECT count(*) FROM exobrain_chat_run_job WHERE status IN ('QUEUED','RUNNING'); COMMIT;"
docker compose up -d --no-deps --force-recreate --pull never app
```

结果：配置校验通过；活动运行数两次均为 0；app 重建退出码 0。新容器环境变量、JSON、文件三处均核对为 0，镜像身份一致。

```python
cmd(['docker', 'exec', cid, 'sha256sum', '/app/app.jar', '/app/failover-spi.jar'])
cmd(['curl', '--silent', '--show-error', '--max-time', '10', '--output', '/dev/null', '--write-out', '%{http_code}', 'http://127.0.0.1:18082/health'])
```

结果：两份 JAR 哈希一致；HTTP 200；容器 `healthy`、`restartCount=0`。新容器日志中两项故障切换启用信号均存在，禁用信号未出现，启动 ERROR 行计数为 0；日志正文未输出。复测后再次确认 `healthy` 和 `restartCount=0`。

## 真实公网复测

站点：`https://docask.sharmoon.cc.cd/`。修改前为本会话 12 月 5 日 16:53–16:58 的三条测试；修改后为 18:35–18:37（北京时间）。每题从体验台推荐按钮新建游客会话，串行执行，不复用历史上下文，不删除或覆盖失败事件。

浏览器调用包括：

```javascript
await pacingTab.playwright.getByRole("button", {name:"直接发送推荐问题：了解这个项目", exact:true}).click();
await pacingTab.playwright.getByRole("button", {name:"直接发送推荐问题：试一道有依据的八股题", exact:true}).click();
await pacingTab.playwright.getByRole("button", {name:"直接发送推荐问题：作者新增了哪些能力", exact:true}).click();
```

各题操作分开执行；随后在同一浏览器身份下读取 `/api/demo/chat-sessions/<本次sessionId>/runs` 及 `/api/demo/runs/<返回的runId>`。表中后端耗时均来自真实 `summary.durationMs`。

| 问题 | 修改前后端耗时 | 修改后后端耗时 | 修改后排队 | 修改后模型调用 | 浏览器点击至正文被检测到 |
| --- | ---: | ---: | ---: | --- | ---: |
| 产品导览 | 12803 ms | 4312 ms | 56 ms | 2 次，合计 2838 ms | 7119 ms |
| volatile 自增原子性 | 11401 ms | 2573 ms | 14 ms | 2 次，合计 1865 ms | 5745 ms |
| 上游继承与新增能力 | 21051 ms | 4271 ms | 17 ms | 3 次，合计 3884 ms | 6725 ms |

结果：修改后运行成功 3/3，模型请求成功 7/7，模型请求失败 0，`MODEL_RETRY` 0，`ANSWER_FALLBACK` 0。第三题有 1 条 `DELIVERY_REPAIR / FAILED`，格式/来源交付校验不通过后多请求一次模型，最终正常原文交付；不能把本次写成“所有事件无失败”。三题页面可见的来源数分别为 3、1、3。

修改前相邻模型请求开始间隔为 9999、10003、10002、10000 ms；修改后为 2078、1323、794、893 ms。修改后各题首次检索批次最后一条 `RETRIEVAL` 登记至下一次模型请求的间隔分别约 67、36、19 ms，固定 10 秒等待已消失。第三题修正请求在前一次模型调用返回后约 20 ms 发出。

| 题号 | 修改前 runId | 修改后 runId | 修改后 sessionId |
| --- | --- | --- | --- |
| 1 | `978a1217-8b9e-403e-ab88-8d7dfba0ef98` | `583e9a8c-fa51-4775-9653-e9a09d50e9de` | `2d841d7f-c8e9-4494-acb0-e25364328ae7` |
| 2 | `c6c1981a-19eb-403a-b8a1-1239e8ef4f6c` | `69ed1ec0-ff61-4f27-9182-3090c90ec77a` | `53e09d79-4452-4f0a-8544-fb27f25dc942` |
| 3 | `d1eab2eb-09e2-42a8-9f43-cddf86a5bc70` | `04c27eb9-22e6-40d8-ae97-7ef845c7cd4e` | `e4f4cf98-ab65-440a-871e-ce52e8807012` |

## 没做或没验证的

- 未实施动态热更新；现有值在构造器内固定，改文件仍须重启应用，改 compose 环境须重建容器。
- 未执行 Java 单元测试、PostgresIt 或冻结集评测：没有源码/JAR/数据库结构变更，验证采用线上实际配置检查、健康检查及三题问答。
- 没有做并发压测，也没有测试服务商限流阈值；7 次成功请求不能证明所有流量下都不出现 429。原有故障退避保留。
- 浏览器计时包括创建会话、网络、自动化往返和检测误差，不等同于精确首 token 时延；前后模型选择的检索次数和输出量也存在差异，三题不是随机性能基准。
- 第三题一次交付校验失败已保留；未扩展本任务去修改交付协议或模型提示词。
- 一次定位使用了不存在的 `runs/JdbcRunQueueRepository.java`，`rg` 返回路径不存在；随后通过迁移文件确认真实表 `exobrain_chat_run_job` 并完成只读查询。
- 浏览器首次恢复绑定时提示空闲导致内核重置，代码未执行；重新初始化后复测正常完成。

## 和任务书或提示词不一致的地方

本次为用户新授权的生产配置修正，没有编号任务书，不执行既有 RAG 上线手册的升级范围。按仓库收尾要求新增本日期交付记录并本地提交。没有改源码、默认 YAML、`ui/`、冻结资产、密钥、模型绑定、检索参数和并发设置。

## 需要主负责人或用户决定的事 / 下一步

取消固定等待已上线并验证，无待批准操作。若以后需要在管理页修改后立即生效，应另做运行时配置刷新；当前无需为本次加速引入该功能。配置回退可使用服务器受限备份，但本次没有触发回退。
