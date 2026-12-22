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
| 本次修改 | 678 | 674 | 0 | 0 | 4 | 27 |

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
