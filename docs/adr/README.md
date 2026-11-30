# 架构决策记录（ADR）索引

本目录保存需要长期保留理由的设计决策：每个 ADR 写明**问题、考虑过的方案、最终选择、代价、验证方式与何时重新评估**。ADR 描述决策与边界，不代替代码、契约或交付记录。

编号与负责它的开发任务对应（例如 `0003` 由任务 03 提供），文件名使用 `NNNN-短标题.md`。

| 编号 | 决策 | 状态 | 文件 |
| --- | --- | --- | --- |
| 0001 | 后台工作线程中的权限传播 | **已实现** | [0001-background-authorization.md](0001-background-authorization.md) |
| 0003 | 正文切块与索引版本化（切块/Embedding 输入/距离配置的语义版本与原子发布） | **已实现**（任务 03） | [0003-body-chunking-and-index-versioning.md](0003-body-chunking-and-index-versioning.md) |
| 0004 | 可核验引用（服务端校验来源身份与位置、历史兼容） | **已实现**（任务 04） | [0004-verifiable-citations.md](0004-verifiable-citations.md) |
| 0005 | 真实执行追踪（运行摘要、事件顺序、幂等终态与测量边界） | **已实现**（任务 05） | [0005-run-tracing.md](0005-run-tracing.md) |
| 0006 | 持久化文档导入（任务化导入、失败重试、重启恢复、删除竞态） | **已实现**（任务 06） | [0006-durable-ingestion.md](0006-durable-ingestion.md) |
| 0007 | 持久化对话任务（提交与入队原子化、幂等键、领取与租约、中断语义） | **已实现**（任务 07；故障与重启场景缺少自动化测试，见交付记录） | [0007-durable-conversation-runs.md](0007-durable-conversation-runs.md) |
| 0008 | 交叉编码器重排与校准拒答 | **已采纳（S5 决定：上线时开启排序、min-score=0.341、max-distance 留空；待发布，仓库默认关闭）** | [0008-rerank-and-refusal.md](0008-rerank-and-refusal.md) |
| 0009 | 关键词召回与向量检索的RRF融合 | **已采纳（默认关闭，生产开关看 10-S4 的评测）** | [0009-keyword-and-hybrid-retrieval.md](0009-keyword-and-hybrid-retrieval.md) |

说明：

- 任务 02（检索评测）没有产生必须长期保留的架构取舍，目前不设 ADR；若将来更换评测框架或距离策略，应新增条目。
- 已落地决策的复核方式写在各自文件里；当一个 ADR 的前提不再成立（例如换成不同的执行模型或引入持久化队列）时应新增 ADR 而不是改写历史条目。
- 已落地决策的复核方式写在各自文件里；`0007` 的“未执行验证”在 `docs/development/deliveries/07.md` 第 6 节逐条列出，补齐前不要对外声称这些场景已验证。
