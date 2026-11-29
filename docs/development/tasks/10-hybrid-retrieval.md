# 10 — 关键词召回与混合检索

**优先级：检索第二阶段。前置：09 验收通过（重排与 `ranking` 字段已存在）。消费者：同 09。**

## 可直接分发的提示词

> 请执行问档 DocAsk 开发任务 10。先阅读 docs/development/README.md、contracts.md §2、tasks/09-rerank-and-refusal.md、本任务书和 evaluation/README.md。先建立并冻结语料 v2 与题集 v2，冻结之后才写检索代码。在数据库里实现中文二元词 + 英文词的关键词召回，与向量召回用 RRF 融合后交给 09 的重排；关闭时行为不变。按本任务书预先登记的协议做四组对比。交付迁移、代码、测试、评测结果和 docs/development/deliveries/10.md。

## 现状（2026-11-28 核对）

- 线上 PostgreSQL 没有中文分词扩展。
- 50 题冻结集召回已到顶（Hit@3 = 1.000），测不出召回侧改动（evaluation/README §7.2 第 8 条）。冻结语料 v1 只有 4 份文档、118 行，几乎没有标识符和术语。
- 公开资料 `docs/public-demo/v10-2026-11-11/`（3 篇）和八股学习库 `docs/interview-kb/xiaolin-2026-11-11/`（10 篇）就是线上公开知识库的内容，术语多（HTTP、TCP、AOF、MVCC、REQUIRES_NEW、ThreadLocal、KnowledgeTool、NO_MATCH 等）。

## 范围

### 1. 语料 v2 与题集 v2（先做，冻结后才写检索代码）

- 语料 `evaluation/corpus/v2-<日期>/docs/`：上述 3 + 10 篇逐字节复制，不放 `agent-system-prompt.md`、README 与 manifest。`manifest.json` 沿用 v1 格式（来源路径、`sha256`、`normalizedSha256`）；离线测试校验与来源文件逐字节一致。
- 题集 `evaluation/datasets/questions-v2.jsonl`，60 题，按语义组分 dev 约 36 / test 约 24，各类别两边都有：

  | 类别 | 题数 | 要求 |
  | --- | --- | --- |
  | `identifier` | 15 | 题干含语料里原样出现的术语、标识符或缩写，答案在正文里 |
  | `body-fact` | 15 | 正文里的具体事实，换说法提问 |
  | `paraphrase-zh` | 10 | 口语改写，尽量不用原文关键词 |
  | `cross-chunk` | 5 | 需要两个证据单元 |
  | `near-topic` | 5 | 语料里有相近但不同的主题（如缓存问题与持久化），考排序 |
  | `insufficient-info` | 10 | 相近领域但语料没有；逐题 grep 语料确认，记录关键词与结果 |

- 写题规则：不照抄标题或文档里的问句；`facts` 必须是 gold 行范围内原样出现的短字符串（空白折叠后匹配）；同义改写与原题同组；字段与组规则沿用 v1（evaluation/README §3、§5），`validate.py` 通过。
- 冻结记录 `datasets/freeze-v2.json`；口径记录 `datasets/criteria-v2-q2.json`（判据定义与 `body-window-v2` 相同，只绑定 v2 题集与语料哈希）。主口径 `body-window-v2`，同时报 `frozen-v1`。需要给 `validate.py` / `rescore.py` 加路径参数时，默认值不变；v1 的冻结文件一个字节都不改。
- 冻结前不跑任何检索；冻结后题集与语料不再改，发现标注错误另起 v3。

### 2. 迁移 `deploy/migrations/<日期>-10-keyword-search.sql`

分词在数据库里做：产品查询与评测适配器调用同一组函数，不会出现两套实现。生成列加上时已有行自动计算，不需要回填任务。不使用文本解析器（`to_tsvector` / `to_tsquery`），结果不随 `lc_ctype` 变化。

~~~sql
BEGIN;

-- 英文与数字：小写后按非字母数字切开；汉字：每段连续汉字切成二元词，单字成段时保留单字。
-- 函数被生成列引用：以后改函数必须另写迁移，并重算 search_tsv。
CREATE OR REPLACE FUNCTION docask_search_terms(input text)
RETURNS text[]
LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$
    SELECT coalesce(array_agg(DISTINCT term ORDER BY term), ARRAY[]::text[])
    FROM (
        SELECT m.part[1] AS term
        FROM regexp_matches(lower(coalesce(input, '')), '([a-z0-9]+)', 'g') AS m(part)
        UNION ALL
        SELECT CASE WHEN char_length(r.part[1]) = 1 THEN r.part[1]
                    ELSE substr(r.part[1], s.pos, 2) END
        FROM regexp_matches(coalesce(input, ''), '([一-鿿]+)', 'g') AS r(part),
             LATERAL generate_series(1, greatest(char_length(r.part[1]) - 1, 1)) AS s(pos)
    ) AS t
    WHERE term <> '';
$$;

-- 查询词之间是 OR；没有可用词时返回 NULL。
CREATE OR REPLACE FUNCTION docask_search_query(input text)
RETURNS tsquery
LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$
    SELECT CASE WHEN cardinality(terms) = 0 THEN NULL
                ELSE array_to_string(ARRAY(SELECT quote_literal(t) FROM unnest(terms) AS t), ' | ')::tsquery
           END
    FROM (SELECT docask_search_terms(input) AS terms) AS s;
$$;

ALTER TABLE chunk_bge_m3
    ADD COLUMN IF NOT EXISTS search_tsv tsvector
    GENERATED ALWAYS AS (array_to_tsvector(docask_search_terms(content))) STORED;

CREATE INDEX IF NOT EXISTS idx_chunk_bge_m3_search_tsv ON chunk_bge_m3 USING gin (search_tsv);

COMMIT;
~~~

- 可以修正语法，不能改语义；改了什么写进交付记录。汉字范围用字面字符「一」（U+4E00）到「鿿」（U+9FFF），迁移文件必须以 UTF-8 保存。
- 必须断言：`docask_search_terms('混合检索 NO_ANSWER_PRODUCED')` = `{answer,no,produced,合检,检索,混合}`；单字、空串、NULL、纯标点的结果；`docask_search_query` 对无词输入返回 NULL。

### 3. 关键词查询（`ChunkBgeM3Mapper.searchKeywordScoped`）

- KB 与活动 revision 在 SQL 里过滤；`search_tsv @@ docask_search_query(#{query})`；按 `ts_rank(search_tsv, query)` 降序、`id` 升序；`LIMIT keyword-k`。
- 同时返回 `embedding <-> 查询向量` 作为 `distance`：每个 hit 的 `distance` 仍是真实向量距离。`ScoredChunk` 增加可空的 `keywordScore`。
- legacy 范围（`revision_id IS NULL`）不走关键词路。
- `array_to_tsvector` 没有位置信息，`ts_rank` 只按命中词粗排，够用于取前 20 交给融合。

### 4. 融合（`RetrievalServiceImpl` + 新类 `RrfFusion`）

- 配置 `app.retrieval.hybrid.enabled`（默认 `false`）、`keyword-k`（20）、`rrf-k`（60）。
- 开启且范围是已发布正文版本时：向量路 `LIMIT candidate-k`，关键词路 `LIMIT keyword-k`；RRF 分 = Σ 1 / (rrf-k + 名次)；按 RRF 分降序，同分依次按向量名次（缺失视为无穷大）、关键词名次、chunk id；取前 candidate-k 交给 09 的重排，重排关闭时直接取前 top-k。
- 降级：关键词查询失败 → 只用向量路，`keywordStatus = "FALLBACK"`；查询没有可用词 → `keywordStatus = "NO_TERMS"`。两种情况 `pipeline = "vector"`。
- `ranking` 增量字段（同步修订 contracts.md §2）：`pipeline` 增加 `"hybrid"`；新增 `keywordCandidates?: number`、`keywordStatus?: "APPLIED" | "NO_TERMS" | "FALLBACK"`。`keywordStatus = APPLIED` 时 `pipeline = "hybrid"`。
- 拒答沿用 09 的 `min-score`，不对 RRF 分设阈值。
- 共享夹具 `jchatmind/src/test/resources/retrieval-golden/hybrid/rrf.json`（两路名次 → 期望融合顺序），Java 与 `evaluation/tests` 各读一次。

## 评测协议（预先登记）

- 新的隔离评测库应用全部迁移（含 09、10），按 02 交付记录 §12.1 的产品上传路径给语料 v2 建 body-v1 索引。
- 同一题、同一批候选出四组结果：A 向量前 3；B 向量 20 → 重排 → 前 3；C 混合 RRF 前 3；D 混合 RRF 前 20 → 重排 → 前 3。
- 参数固定：candidate-k 20、keyword-k 20、rrf-k 60、top-k 3，不在 dev 或 test 上调。
- 报告：两种口径的 Hit@1 / Hit@3 / MRR@3（dev、test、全部、按类别）；候选池召回（gold 单元是否进了向量 20 条、融合 20 条）；用 09 冻结的 t* 计算 v2 test 的拒掉与误拒（不重新调）；关键词查询与重排耗时。
- 默认开关决定：D 在 v2 全部有答案题的 Hit@3 不低于 B，且 `identifier` 类 Hit@1 不低于 B，则生产开启 hybrid；否则关闭，照实写。

## 测试

- 单元：RRF 夹具；开启与关闭混合检索；关键词路失败降级；`NO_TERMS`；legacy 范围不走关键词路；授权仍在一切查询之前；关闭 hybrid 时 09 的测试与信封 JSON 不变。
- 真实 PostgreSQL：迁移在全新库和基线库上执行、可重复执行；第 2 条的函数断言；新插入行与迁移前已有的行都有 `search_tsv`；关键词查询按 KB 与 revision 过滤、不串库、查不到旧 revision；中文二元词与英文标识符都能命中。
- 评测离线测试：适配器、四组输出的一致性、共享夹具。

## 完成标准

- 同 09：`check.ps1 -Unit`、`-PostgresIt`、`pytest evaluation/tests` 通过，通过数不少于基线。
- 评测结果入库；`evaluation/README.md` 与根 README「检索评测」节补 v2 结果；`docs/adr/0009-keyword-and-hybrid-retrieval.md`、`contracts.md §2`、`deliveries/10.md`、`status.md` 新节。
- `docs/provenance.md` 第 3 节补「重排与校准拒答」「关键词召回与混合检索」两行；「仍未实现」里的混合检索 / 重排改成「已实现，生产是否开启见 status.md」，上线前不写「已上线」。
- 发布同 09，不在本任务内。
