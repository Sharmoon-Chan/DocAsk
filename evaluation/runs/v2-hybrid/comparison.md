# 检索评测对比：v2-vector → v2-hybrid

- 基线: evaluation/runs/v2-vector（v2-vector-20261130T145441Z）
- 候选: evaluation/runs/v2-hybrid（v2-hybrid-20261130T145441Z）
- k = 3；可比性: 一致

| 范围 | 指标 | 基线 | 候选 | 差值 |
| --- | --- | --- | --- | --- |
| 全部 | Hit@3 | 0.840 | 0.940 | +0.100 |
| 全部 | Recall@3 | 0.820 | 0.910 | +0.090 |
| 全部 | MRR@3 | 0.757 | 0.867 | +0.110 |
| 全部 | 跨文档覆盖率@3 | 0.820 | 0.910 | +0.090 |
| 全部 | 微平均 Recall@3 | 0.818 | 0.891 | +0.073 |
| 开发集 | Hit@3 | 0.800 | 0.933 | +0.133 |
| 开发集 | Recall@3 | 0.783 | 0.917 | +0.133 |
| 开发集 | MRR@3 | 0.728 | 0.878 | +0.150 |
| 开发集 | 跨文档覆盖率@3 | 0.783 | 0.917 | +0.133 |
| 开发集 | 微平均 Recall@3 | 0.788 | 0.909 | +0.121 |
| 保留测试集 | Hit@3 | 0.900 | 0.950 | +0.050 |
| 保留测试集 | Recall@3 | 0.875 | 0.900 | +0.025 |
| 保留测试集 | MRR@3 | 0.800 | 0.850 | +0.050 |
| 保留测试集 | 跨文档覆盖率@3 | 0.875 | 0.900 | +0.025 |
| 保留测试集 | 微平均 Recall@3 | 0.864 | 0.864 | +0.000 |
| 全部 | 无答案检索拒绝率 | 0.000 | 0.000 | +0.000 |
| 全部 | 服务故障题数 | 0 | 0 | +0 |
| 全部 | 无答案题数 | 10 | 10 | +0 |
| 保留测试集 | 无答案检索拒绝率 | 0.000 | 0.000 | +0.000 |
| 保留测试集 | 服务故障题数 | 0 | 0 | +0 |
| 保留测试集 | 无答案题数 | 4 | 4 | +0 |
| 全部 | 检索延迟 p50 (ms) | 466.271 | 807.705 | +341.435 |
| 全部 | 检索延迟 p95 (ms) | 564.419 | 915.100 | +350.680 |
| 全部 | 延迟样本量 | 60 | 60 | +0 |

## 可比性检查

- 一致 题集 SHA-256: 基线=95dc44866b66bb4fcb952cd24b8a8a4c78f57469eff913dea3c1e60f0fe4b872 候选=95dc44866b66bb4fcb952cd24b8a8a4c78f57469eff913dea3c1e60f0fe4b872
- 一致 语料版本: 基线=v2-2026-11-30 候选=v2-2026-11-30
- 一致 题数: 基线=60 候选=60
- 一致 Embedding 模型: 基线=BAAI/bge-m3 候选=BAAI/bge-m3
- 一致 k 取值: 基线=[1, 3] 候选=[1, 3]
- 一致 topK: 基线=3 候选=3

## 逐题差异（前 12 条，按题目 ID 排序）

- q2-001 top1-document: redis-cache-concurrency → engineering-cases
- q2-020 top1-document: redis-cache-concurrency → mysql-indexes-sql
- q2-028 top1-document: product-guide → mysql-transactions-locks
- q2-030 top1-document: product-guide → contribution-map
- q2-031 top1-document: operating-systems → engineering-cases
- q2-034 top1-document: engineering-cases → jvm
- q2-035 top1-document: java-basics-collections → product-guide
- q2-036 top1-document: java-basics-collections → jvm
- q2-037 top1-document: engineering-cases → computer-networks
- q2-038 top1-document: spring-transactions → jvm
- q2-040 top1-document: engineering-cases → operating-systems
- q2-045 top1-document: product-guide → contribution-map

## 说明

- 两组结果必须来自同一语料、题集、模型版本与 k；任一项不同则不能声称单变量提升。
- 指标差异不等于回答质量差异：回答事实支持度需要单独的人工 rubric 复核。
