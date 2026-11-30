# 检索评测对比：body-v1-sf → body-v1-rerank

- 基线: evaluation/runs/body-v1-sf（body-v1-sf-20261130T033625Z）
- 候选: evaluation/runs/body-v1-rerank（body-v1-rerank-20261130T033625Z）
- k = 3；可比性: 一致

| 范围 | 指标 | 基线 | 候选 | 差值 |
| --- | --- | --- | --- | --- |
| 全部 | Hit@3 | 0.600 | 0.600 | +0.000 |
| 全部 | Recall@3 | 0.588 | 0.600 | +0.012 |
| 全部 | MRR@3 | 0.562 | 0.575 | +0.012 |
| 全部 | 跨文档覆盖率@3 | 0.588 | 0.600 | +0.012 |
| 全部 | 微平均 Recall@3 | 0.591 | 0.614 | +0.023 |
| 开发集 | Hit@3 | 0.783 | 0.783 | +0.000 |
| 开发集 | Recall@3 | 0.761 | 0.783 | +0.022 |
| 开发集 | MRR@3 | 0.717 | 0.739 | +0.022 |
| 开发集 | 跨文档覆盖率@3 | 0.761 | 0.783 | +0.022 |
| 开发集 | 微平均 Recall@3 | 0.760 | 0.800 | +0.040 |
| 保留测试集 | Hit@3 | 0.353 | 0.353 | +0.000 |
| 保留测试集 | Recall@3 | 0.353 | 0.353 | +0.000 |
| 保留测试集 | MRR@3 | 0.353 | 0.353 | +0.000 |
| 保留测试集 | 跨文档覆盖率@3 | 0.353 | 0.353 | +0.000 |
| 保留测试集 | 微平均 Recall@3 | 0.368 | 0.368 | +0.000 |
| 全部 | 无答案检索拒绝率 | 0.000 | 0.000 | +0.000 |
| 全部 | 服务故障题数 | 0 | 0 | +0 |
| 全部 | 无答案题数 | 10 | 10 | +0 |
| 保留测试集 | 无答案检索拒绝率 | 0.000 | 0.000 | +0.000 |
| 保留测试集 | 服务故障题数 | 0 | 0 | +0 |
| 保留测试集 | 无答案题数 | 3 | 3 | +0 |
| 全部 | 检索延迟 p50 (ms) | 532.675 | 1037.588 | +504.913 |
| 全部 | 检索延迟 p95 (ms) | 647.931 | 1150.085 | +502.154 |
| 全部 | 延迟样本量 | 50 | 50 | +0 |

## 可比性检查

- 一致 题集 SHA-256: 基线=c795c7f69d33fa56c8cafe8535300490057f3ec69bbdeb587958c535ae5df08f 候选=c795c7f69d33fa56c8cafe8535300490057f3ec69bbdeb587958c535ae5df08f
- 一致 语料版本: 基线=v1-2026-10-14 候选=v1-2026-10-14
- 一致 题数: 基线=50 候选=50
- 一致 Embedding 模型: 基线=BAAI/bge-m3 候选=BAAI/bge-m3
- 一致 k 取值: 基线=[1, 3] 候选=[1, 3]
- 一致 topK: 基线=3 候选=3

## 逐题差异（前 9 条，按题目 ID 排序）

- q004 top1-document: exobrain-overview → eval-synthetic-java-notes
- q022 top1-document: rag-principles → exobrain-overview
- q023 top1-document: rag-principles → exobrain-overview
- q025 top1-document: rag-principles → exobrain-overview
- q026 top1-document: rag-principles → exobrain-overview
- q027 top1-document: exobrain-overview → java-backend-faq
- q029 top1-document: java-backend-faq → exobrain-overview
- q030 top1-document: exobrain-overview → eval-synthetic-java-notes
- q049 top1-document: eval-synthetic-java-notes → rag-principles

## 说明

- 两组结果必须来自同一语料、题集、模型版本与 k；任一项不同则不能声称单变量提升。
- 指标差异不等于回答质量差异：回答事实支持度需要单独的人工 rubric 复核。
