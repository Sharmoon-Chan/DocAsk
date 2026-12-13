# AGENTS.md

本文件写给在本仓库里工作的编码 Agent（Codex 启动时会自动读取）。按步骤提示词工作时先读完本文件；步骤提示词和本文件冲突时，以步骤提示词为准，并在交付报告里写明。

「用户」指仓库维护者，也就是和你对话的人。「主负责人」审查你每一步的交付，意见由用户转给你；合入 main 由主负责人在验收后做。

## 环境（Windows 本机）

- **先加载环境**：每条要跑 Java、检查脚本或评测脚本的命令，在同一条命令最前面加 `. .\scripts\load-env.ps1;`（每条命令都是新 shell，上一条设的变量带不过来）。它从仓库根目录 `.env`（已被 git 忽略）加载 JDK 21 的 `JAVA_HOME` 并放到 PATH 最前、`PYTHONIOENCODING=utf-8`、`EXOBRAIN_IT_*` 和两个密钥，只输出变量名，不输出值。不加的话 java 是全局的 JDK 1.8。不要读取、打印或修改 `.env`。
- 后端检查：`powershell -ExecutionPolicy Bypass -File scripts\check.ps1 -Unit`；真实数据库检查用 `-PostgresIt`（读 `EXOBRAIN_IT_JDBC_URL`、`EXOBRAIN_IT_USERNAME`、`EXOBRAIN_IT_PASSWORD`）。
- 评测：`D:\Soft\Python\Anaconda5.3.0\python.exe`（Python 3.7，pytest 3.8）。评测代码保持 Python 3.7 兼容，只用标准库。
- 本地数据库：Docker 容器 `exobrain-dev-pg`（127.0.0.1:15432）。连不上就停下来，请用户打开 Docker Desktop。
- 密钥只从环境变量读（向量 `EXOBRAIN_EVAL_EMBEDDING_API_KEY`，重排 `EXOBRAIN_EVAL_RERANK_API_KEY`）。不打印、不回显，不写进任何文件、命令行参数、日志、提交或报告。加载后仍缺就停下来请用户设置。
- 遇到任何阻碍（文件不存在、命令失败、工具不可用、变量缺失），都写进交付报告的「没做或没验证的」，不要略过不提。

## Git

- 只在步骤指定的分支和工作目录里工作。开工先执行 `git status`、`git branch --show-current`、`git log -1 --oneline`，结果写进报告。
- 只用 `git add <明确的文件路径>`。不用 `git add -A`、`git add .`、`git commit -a`。
- 不用 `git stash`、`git reset`、`git checkout -- <文件>`、`git restore`、`git clean`、`git rebase`、`git push`。
- `ui/` 下的任何文件都不看、不改、不暂存、不提交（任务 09、10 不涉及前端）。用户 11-17 上午没提交的前端改动存在 `wip/ui-20261117-morning` 分支，不要切过去，也不要合并它。
- 不合并分支。
- 提交信息用英文祈使句，例如 `Add cross-encoder reranking behind a switch`。不加 Co-authored-by 等署名。

## 边界

- 只改步骤列出的文件。要改别的文件先停下，在报告里写明理由，等确认。
- 一个步骤由当前这一个会话完成，不另开子 agent、并行任务或后台任务。`docs/development/orchestrator.md` 是任务 01～08 用过的多 Agent 分派方式，任务 09 起不用。
- 不连生产环境，不碰生产数据库和配置，除非步骤明确要求，并且用户在本次对话里批准。
- 冻结资产一个字节都不改：`evaluation/datasets/questions-v1.jsonl`、`freeze.json`、`criteria-v2.json`，`evaluation/corpus/v1-2026-10-14/` 整个目录，`evaluation/runs/legacy-title-v1/` 和 `evaluation/runs/body-v1/` 整个目录。以后新冻结的语料、题集和校准记录同样不改。
- 评测纪律：阈值只用 dev 题定；阈值写进冻结记录之前，不计算、不查看 test 题的拒答结果。
- 任务书（`docs/development/tasks/`）是需求来源。任务书和代码现状不一致时，以代码现状为准，在报告里指出，不要自己发挥。
- 检查失败、出现警告，或结果和步骤提示词写的预期不一致时，停下报告；不自己绕过，不换别的办法继续，不做步骤以外的事。

## 真实性

- 测试和评测数字只写真实运行的结果，贴命令原文和关键输出。失败就写失败；没跑就写「未执行」和原因。不写「应该能通过」。
- 拿不准就停下来问，不要猜。

## 收尾

每一步结束做三件事：更新 `docs/development/deliveries/<任务号>.md` 的对应小节；本地提交；按下面的格式输出交付报告。

```text
## 交付报告 <步骤编号>
- 分支 / 起始提交 / 结束提交：
- 做了什么（逐条）：
- 改动文件（贴 git diff --stat <起始提交>..HEAD 原样输出）：
- 运行的命令和结果（命令原文；通过 / 失败 / 跳过的数字；失败贴关键输出）：
- 没做或没验证的（写原因）：
- 和任务书或提示词不一致的地方：
- 需要主负责人或用户决定的事：
- 下一步：
```
