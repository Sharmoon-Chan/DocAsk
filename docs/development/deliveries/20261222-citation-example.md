# 2026-12-22 原文引用示例校验修复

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
