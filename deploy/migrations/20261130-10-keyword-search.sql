BEGIN;

-- 英文与数字：按 C 规则小写后切词；连续汉字切二元词，单字成段时保留单字。
-- 生成列依赖此函数：以后改分词规则必须另写迁移，并重算 search_tsv。
CREATE OR REPLACE FUNCTION docask_search_terms(input text)
RETURNS text[]
LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$
    SELECT coalesce(array_agg(DISTINCT term COLLATE "C" ORDER BY term COLLATE "C"), ARRAY[]::text[])
    FROM (
        SELECT m.part[1] AS term
        FROM regexp_matches(lower(coalesce(input, '') COLLATE "C"), '([a-z0-9]+)', 'g') AS m(part)
        UNION ALL
        SELECT CASE WHEN char_length(r.part[1]) = 1 THEN r.part[1]
                    ELSE substr(r.part[1], s.pos, 2) END
        FROM regexp_matches(coalesce(input, ''), '([一-鿿]+)', 'g') AS r(part),
             LATERAL generate_series(1, greatest(char_length(r.part[1]) - 1, 1)) AS s(pos)
    ) AS t
    WHERE term <> '';
$$;

-- 查询词之间是 OR；没有可用词时返回 NULL。不经文本解析器，不引入词干或停用词规则。
CREATE OR REPLACE FUNCTION docask_search_query(input text)
RETURNS tsquery
LANGUAGE sql IMMUTABLE PARALLEL SAFE
AS $$
    SELECT CASE WHEN cardinality(terms) = 0 THEN NULL
                ELSE array_to_string(ARRAY(SELECT quote_literal(t) FROM unnest(terms) AS t), ' | ')::tsquery
           END
    FROM (SELECT docask_search_terms(input) AS terms) AS s;
$$;

-- 只索引正文；标题和 metadata 不参与关键词匹配。已有行由 STORED 生成列自动计算。
ALTER TABLE chunk_bge_m3
    ADD COLUMN IF NOT EXISTS search_tsv tsvector
    GENERATED ALWAYS AS (array_to_tsvector(docask_search_terms(content))) STORED;

CREATE INDEX IF NOT EXISTS idx_chunk_bge_m3_search_tsv ON chunk_bge_m3 USING gin (search_tsv);

COMMIT;
