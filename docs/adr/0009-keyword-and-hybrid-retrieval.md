# ADR 0009：关键词召回与向量检索的RRF融合

- 状态：**已采纳（默认关闭，生产开关看 10-S4 的评测）**
- 日期：2026-11-30
- 任务：[10 — 关键词召回与混合检索](../development/tasks/10-hybrid-retrieval.md)
- 代码起点：`ac99e9b`，分支 `feat/10-hybrid`
- 契约：[contracts.md 第2节](../development/contracts.md#2-检索结果03-生产02--04--05-消费)
- 验证：[10交付记录第3节](../development/deliveries/10.md#3-融合实现)

## 背景

任务09解决排序与校准拒答，原50题小语料在body-window-v2的向量Hit@3已经到1.000，无法再衡量召回扩展。10-S1先冻结13篇语料和60题v2，包含15道identifier题；G3修订在检索前获批并重新冻结。本步只实现可关闭的混合候选路径，不宣称v2评测收益。

线上PostgreSQL没有中文分词扩展。10-S2已采用不可变SQL函数把英文/数字转小写、连续汉字切二元词，生成content的search_tsv并建立GIN索引；固定C小写/排序规则，只索引正文，避免问句标题把“什么”“为什么”等噪声带入每个块。关键词查询在SQL里限定KB和活动revision，同时保留真实向量L2距离。本步复用这套数据库规则，不在Java或Python复制分词。

## 决定

### 开关与执行顺序

增加 `app.retrieval.hybrid`：enabled=false，keyword-k=20（3～50），rrf-k=60（1～1000）。向量候选预算复用09的rerank.candidate-k，不增加另一套candidate配置。只在enabled且scope.hasPublishedRevision()时进入；legacy和关闭开关的路径保留09的SQL、LIMIT和信封字节。

保持授权 → 参数校验 → KB模型绑定 → 活动范围 → 查询向量顺序。实际混合路径的向量LIMIT为max(candidate-k,top-k)，重排关闭也使用此预算。无向量候选直接按原状态返回off(0)，不执行关键词SQL也不写关键词字段。

非空向量候选先保留向量top1距离，调用Mapper.countSearchTerms；0则NO_TERMS且不查关键词。有词才调用searchKeywordScoped，预算为keyword-k。计词/关键词查询异常、关键词距离为空/非有限/负数均整路FALLBACK到原向量候选，不重试，不把成功向量路变成UNAVAILABLE；向量错误仍沿用原状态。

### RRF与重排

纯函数RrfFusion.fuse接收每路显式一基名次，生产方按SQL顺序赋名次。固定先加向量项、后加关键词项，分为Σ1/(rrf-k+rank)。按分降序，同分依次按向量名次、关键词名次（缺失为无穷大）、chunk UUID字符串升序。两路同chunk只保留一条，使用向量路的原始行，因此distance及来源内容来自向量路；仅关键词路命中的行保留其真实向量距离。输入不变，不把融合分存入hit或解释为概率。

重排开启时融合前candidate-k条送09整批重排，分数同分按传入顺序，失败回到同一批融合顺序；重排关闭直接返回融合前top-k。关键词NO_TERMS/FALLBACK时仍可复用09重排向量候选。纯Python rrf_fuse实现相同算式、加法顺序及比较规则；Java/Python各读取同一rrf.json，包含两路独有/重合、交换名次同分、UUID决胜及rrf-k改变排序。UUID决胜用显式相同名次的合成输入覆盖最后比较器，生产SQL赋予的名次仍唯一。

### 状态、拒答与可观测性

RetrievalRanking末尾追加可空keywordCandidates/keywordStatus，保留6参数构造器和09三个工厂。读取只增加非负数值校验；生产方withKeyword负责组合：APPLIED要求非负关键词条数并设pipeline=hybrid；NO_TERMS/FALLBACK要求条数为空并设pipeline=vector，其余状态拒绝。新字段为null不输出。混合路径重排关也有off ranking，candidates为融合总数；重排开为实际送重排条数；空向量候选为off(0)且无关键词字段。引用、公开工具和hit字段不改。

min-score沿用09，只在重排APPLIED时看原始top1分。重排关闭或FALLBACK时，max-distance比较**原向量第1名**距离，而非融合第1名；严格大于才拒，相等不拒。不对RRF分设阈值，不使用v2题集重调09阈值。

关键词降级只记录一行固定标签、异常类名以及可用SQLState。没有SQLState则省略，SQLState仅接受5位大写字母/数字格式；不记录Throwable、异常消息、问题、正文、请求头、URL或密钥。既有模型运行时处理不改。

## 放弃的方案

- Java/Python另写中文分词：会与数据库索引漂移；统一调用数据库函数，Python本步只做离线融合。
- 按向量距离和关键词分加权求和：两种量纲不可直接比较，会引入调权；RRF只用各路名次和预登记参数。
- legacy也走关键词查询：缺少已发布正文revision；保持09语义，避免旧行和正文混用。
- 关键词异常使整体失败或记录完整异常：会牺牲成功向量检索且可能泄露查询/SQL/正文；整路降级并记录安全类别。
- 用融合首名的L2拒答或给RRF分设阈值：脱离09冻结校准口径；继续使用向量top1距离。

## 后果与验证

实际混合每次多一个计词SQL，有词时再多一个关键词SQL；无词和关键词失败会退回向量，空向量候选直接结束。候选合并增加重排前的覆盖，但是否有收益由10-S4同候选四组评测决定，当前没有v2效果数字。

单元测试覆盖开启/关闭、legacy、授权、空候选、关键词失败/非法距离、重排组合及拒答口径、配置夹取、ranking默认JSON往返、引用登记和安全日志；真实PostgreSQL补计词的有词/无词/NULL断言。保留原RetrievalEnvelopeByteCompatibilityTest不改，并核对其历史仍只有472ac6b。完整Unit、PostgresIt、pytest的实际数字及命令见交付记录，不以离线单元测试代替效果评测。

## 回滚与重新评估

关闭hybrid.enabled即恢复09路径；无需删除数据库列/函数或重建原向量。重排和其阈值配置独立，不改本步之外的生产取值。本步不部署，不改生产库或前端。

10-S4按预登记固定candidate-k=20、keyword-k=20、rrf-k=60、top-k=3比较A向量、B向量重排、C混合、D混合重排。D在v2全部有答案题的body-window-v2 Hit@3不低于B且identifier Hit@1不低于B，才建议生产开启，否则保持关闭；同时报告frozen-v1。只有这次评测之后才确定生产开关；发现题集问题另起v3，不回写冻结输入。
