package com.kama.jchatmind.retrieval;

import com.kama.jchatmind.mapper.ChunkBgeM3Mapper;
import com.kama.jchatmind.models.ModelCatalogService;
import com.kama.jchatmind.models.ModelDefinition;
import com.kama.jchatmind.models.ModelRuntimeService;
import com.kama.jchatmind.models.RerankException;
import com.kama.jchatmind.models.RerankResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 结构化检索实现：服务端限定 KB + 当前活动索引版本 + 模型绑定；授权发生在模型/向量查询之前。
 *
 * <p>状态区分：空索引或超过校准阈值 = {@code NO_MATCH}；服务/模型/索引异常 = {@code UNAVAILABLE}；
 * 两者的 hits 都为空，不会拿异常当“资料不足”。未授权是访问失败，不返回信封。</p>
 *
 * <p>SQL 在排序与 limit 之前限定 KB 与活动版本：body-v1 只读该 revision 的行，legacy 库只读
 * {@code revision_id IS NULL} 的旧行，两者不会混用。查询按 L2 距离排序（{@code metric = "l2"}），
 * 距离是有限非负值，不是概率，也不做 {@code 1 - distance} 的“置信度”换算。</p>
 */
@Service
@Slf4j
public class RetrievalServiceImpl implements RetrievalService {

    /** 查询文本上限，避免把无界输入送进向量服务。 */
    static final int MAX_QUERY_CHARACTERS = 4000;

    private final ChunkBgeM3Mapper chunks;
    private final ModelCatalogService catalog;
    private final ModelRuntimeService runtime;
    private final RetrievalIndexService indexService;
    private final RetrievalIndexRepository repository;
    private final RetrievalSettings settings;

    public RetrievalServiceImpl(ChunkBgeM3Mapper chunks, ModelCatalogService catalog, ModelRuntimeService runtime,
                                RetrievalIndexService indexService, RetrievalIndexRepository repository,
                                RetrievalSettings settings) {
        this.chunks = chunks;
        this.catalog = catalog;
        this.runtime = runtime;
        this.indexService = indexService;
        this.repository = repository;
        this.settings = settings;
    }

    @Override
    public RetrievalEnvelope retrieve(String kbId, String query, Predicate<String> maySearchKb) {
        String retrievalId = UUID.randomUUID().toString();
        QueryOutcome outcome = query(kbId, query, maySearchKb);
        return switch (outcome.status()) {
            case OK -> RetrievalEnvelope.ok(retrievalId, hits(retrievalId, outcome), outcome.ranking());
            case NO_MATCH -> RetrievalEnvelope.noMatch(retrievalId, outcome.errorCode(), outcome.ranking());
            case UNAVAILABLE -> RetrievalEnvelope.unavailable(retrievalId, outcome.errorCode());
        };
    }

    @Override
    public List<RetrievalHit> requireHits(String kbId, String query, Predicate<String> maySearchKb) {
        QueryOutcome outcome = query(kbId, query, maySearchKb);
        if (outcome.status() == RetrievalStatus.OK) {
            return hits(UUID.randomUUID().toString(), outcome);
        }
        if (outcome.cause() != null) {
            throw outcome.cause();
        }
        throw new IndexingException("检索不可用: " + outcome.errorCode());
    }

    private QueryOutcome query(String kbId, String query, Predicate<String> maySearchKb) {
        // 1) 授权：任何模型绑定解析、向量调用与向量查询之前完成；未授权不产生结果。
        if (maySearchKb == null || !maySearchKb.test(kbId)) {
            throw new RetrievalAccessDeniedException();
        }
        // 2) 参数校验：非法输入不是一次成功检索。
        String canonicalKb = validKbId(kbId);
        if (canonicalKb == null || query == null || query.isBlank() || query.length() > MAX_QUERY_CHARACTERS) {
            return QueryOutcome.unavailable(RetrievalErrorCode.INVALID_REQUEST, null);
        }
        // 3) 模型绑定（KB 级）——失败即 UNAVAILABLE，不回退到默认模型，也不换别的向量空间。
        ModelDefinition model;
        try {
            model = catalog.embeddingForKnowledgeBase(canonicalKb);
        } catch (RuntimeException unbound) {
            return QueryOutcome.unavailable(RetrievalErrorCode.MODEL_BINDING_UNAVAILABLE, unbound);
        }
        // 4) 当前活动索引版本（legacy 或某次已发布 revision）。
        IndexScope scope;
        try {
            scope = indexService.resolveScope(canonicalKb);
        } catch (RuntimeException unreadable) {
            return QueryOutcome.unavailable(RetrievalErrorCode.INDEX_UNAVAILABLE, unreadable);
        }
        // 5) 查询向量：始终使用该 KB 绑定的模型；维度与有限性由运行时校验。
        float[] vector;
        try {
            vector = runtime.embed(model, query.strip());
        } catch (RuntimeException unavailable) {
            return QueryOutcome.unavailable(RetrievalErrorCode.EMBEDDING_UNAVAILABLE, unavailable);
        }
        // 6) 向量查询：KB + 活动版本限定在 SQL 里，排序/limit 之后才回到 Java。
        RetrievalSettings.Rerank rerank = settings.getRerank();
        boolean rerankEnabled = rerank.isEnabled();
        boolean hybridEnabled = settings.getHybrid().isEnabled() && scope.hasPublishedRevision();
        int topK = settings.getTopK();
        int limit = rerankEnabled || hybridEnabled ? Math.max(rerank.getCandidateK(), topK) : topK;
        String vectorLiteral;
        List<ScoredChunk> rows;
        try {
            vectorLiteral = toPgVector(vector);
            rows = chunks.searchScoped(canonicalKb, scope.revisionId(), vectorLiteral, limit);
        } catch (RuntimeException unreadable) {
            return QueryOutcome.unavailable(RetrievalErrorCode.INDEX_UNAVAILABLE, unreadable);
        }
        if (rows == null) {
            rows = List.of();
        }
        for (ScoredChunk row : rows) {
            Double distance = row.getDistance();
            if (distance == null || !Double.isFinite(distance) || distance < 0) {
                // 距离不合法说明索引数据损坏：不猜一个数字，也不降级成“资料不足”。
                return QueryOutcome.unavailable(RetrievalErrorCode.INDEX_INVALID, null);
            }
        }
        if (rows.isEmpty()) {
            // legacy 库有旧行、已发布版本至少有 1 个 chunk：查询没命中就是 NO_MATCH；
            // 只有“这个 KB 还没有任何已发布正文索引”才是 NO_INDEXED_CONTENT。
            return QueryOutcome.noMatch(scope.hasPublishedRevision() || scope.legacyScope()
                    ? RetrievalErrorCode.NO_MATCH : RetrievalErrorCode.NO_INDEXED_CONTENT,
                    rerankEnabled || hybridEnabled ? RetrievalRanking.off(0) : null);
        }
        // Calibrated against the vector top1, before fusion or candidate truncation.
        double vectorTopDistance = rows.get(0).getDistance();
        KeywordOutcome keyword = null;
        if (hybridEnabled) {
            keyword = keywordCandidates(canonicalKb, scope, query.strip(), vectorLiteral, rows);
            rows = keyword.rows();
            if (rerankEnabled) rows = rows.subList(0, Math.min(rerank.getCandidateK(), rows.size()));
        }
        List<RankedChunk> ranked = vectorOrder(rows);
        RetrievalRanking ranking = null;
        if (rerankEnabled) {
            try {
                RerankResult result = runtime.rerank(model, rerank.getModel(), query.strip(),
                        rerankDocuments(rows), rerank.getTimeoutMs());
                ranked = rerankOrder(rows, result);
                ranking = RetrievalRanking.applied(rows.size(), result.latencyMs(), ranked.get(0).rerankScore());
            } catch (RerankException failure) {
                // Entire batch discarded: preserve the order supplied to reranking (vector or fusion).
                ranked = vectorOrder(rows);
                ranking = RetrievalRanking.fallback(rows.size(), failure.latencyMs(), failure.reason());
            }
        }
        if (keyword != null) {
            if (ranking == null) ranking = RetrievalRanking.off(rows.size());
            ranking = ranking.withKeyword(keyword.status(), keyword.candidates());
        }
        if (ranking != null && "APPLIED".equals(ranking.reranker())) {
            Double minScore = rerank.getMinScore();
            if (minScore != null && ranking.topScore() < minScore) {
                return QueryOutcome.noMatch(RetrievalErrorCode.NO_MATCH, ranking);
            }
        } else {
            Double maxDistance = settings.getMaxDistance();
            if (maxDistance != null && vectorTopDistance > maxDistance) {
                // 已校准的拒绝阈值：宁可返回 NO_MATCH，也不返回一段无关资料。
                return QueryOutcome.noMatch(RetrievalErrorCode.NO_MATCH, ranking);
            }
        }
        return new QueryOutcome(RetrievalStatus.OK, null, scope, canonicalKb,
                List.copyOf(ranked.subList(0, Math.min(topK, ranked.size()))), null, ranking);
    }

    private KeywordOutcome keywordCandidates(String kbId, IndexScope scope, String query, String vectorLiteral,
                                             List<ScoredChunk> vectorRows) {
        try {
            if (chunks.countSearchTerms(query) == 0) return new KeywordOutcome(vectorRows, "NO_TERMS", null);
            List<ScoredChunk> keywordRows = chunks.searchKeywordScoped(kbId, scope.revisionId(), query,
                    vectorLiteral, settings.getHybrid().getKeywordK());
            if (keywordRows == null) keywordRows = List.of();
            for (ScoredChunk row : keywordRows) {
                Double distance = row == null ? null : row.getDistance();
                if (distance == null || !Double.isFinite(distance) || distance < 0) {
                    throw new IllegalArgumentException("invalid keyword distance");
                }
            }
            return new KeywordOutcome(RrfFusion.fuse(fusionRanks(vectorRows), fusionRanks(keywordRows),
                    settings.getHybrid().getRrfK()), "APPLIED", keywordRows.size());
        } catch (RuntimeException failure) {
            // Do not log the exception object, message, query, SQL, documents or provider details.
            String state = sqlState(failure);
            log.warn("keyword fallback: {}{}", failure.getClass().getSimpleName(),
                    state == null ? "" : " SQLState=" + state);
            return new KeywordOutcome(vectorRows, "FALLBACK", null);
        }
    }

    private static List<RrfFusion.RankedCandidate> fusionRanks(List<ScoredChunk> rows) {
        List<RrfFusion.RankedCandidate> ranked = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) ranked.add(new RrfFusion.RankedCandidate(rows.get(i), i + 1));
        return ranked;
    }

    private static String sqlState(RuntimeException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && sql.getSQLState().matches("[A-Z0-9]{5}")) return sql.getSQLState();
        }
        return null;
    }

    private List<RankedChunk> vectorOrder(List<ScoredChunk> rows) {
        List<RankedChunk> result = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) result.add(new RankedChunk(rows.get(i), i, null));
        return result;
    }

    private List<RankedChunk> rerankOrder(List<ScoredChunk> rows, RerankResult result) {
        if (result == null || result.scores().size() != rows.size()) {
            throw new RerankException(RerankException.Reason.INVALID_RESPONSE, null,
                    result == null ? 0 : result.latencyMs());
        }
        List<RankedChunk> ranked = new ArrayList<>();
        for (RerankResult.RerankScore score : result.scores()) {
            ranked.add(new RankedChunk(rows.get(score.index()), score.index(), score.relevanceScore()));
        }
        ranked.sort(Comparator.comparingDouble((RankedChunk row) -> row.rerankScore()).reversed()
                .thenComparingInt(RankedChunk::vectorRank));
        return ranked;
    }

    private List<String> rerankDocuments(List<ScoredChunk> rows) {
        return rows.stream().map(row -> BodyChunker.embeddingText(ChunkMetadata.decode(row.getMetadata()).headingPath(),
                row.getContent() == null ? "" : row.getContent())).toList();
    }

    private List<RetrievalHit> hits(String retrievalId, QueryOutcome outcome) {
        Set<String> documentIds = new LinkedHashSet<>();
        for (RankedChunk ranked : outcome.rows()) {
            ScoredChunk row = ranked.row();
            documentIds.add(row.getDocId().toLowerCase(Locale.ROOT));
        }
        Map<String, String> names;
        try {
            names = repository.documentNames(documentIds);
        } catch (RuntimeException unreadable) {
            names = Map.of();
        }
        List<RetrievalHit> hits = new ArrayList<>();
        for (RankedChunk ranked : outcome.rows()) {
            ScoredChunk row = ranked.row();
            ChunkMetadata metadata = ChunkMetadata.decode(row.getMetadata());
            String documentId = row.getDocId().toLowerCase(Locale.ROOT);
            String documentName = names.getOrDefault(documentId, metadata.documentName());
            SourceLocation source = new SourceLocation(documentId, documentName == null ? "" : documentName,
                    metadata.headingPath(),
                    row.getSourceHash() != null ? row.getSourceHash() : metadata.sourceHash(),
                    row.getStartLine() != null ? row.getStartLine() : metadata.startLine(),
                    row.getEndLine() != null ? row.getEndLine() : metadata.endLine());
            hits.add(new RetrievalHit(retrievalId + ":" + (hits.size() + 1), row.getId(), outcome.kbId(),
                    hits.size() + 1, row.getContent() == null ? "" : row.getContent(), source,
                    row.getIndexVersion() == null ? outcome.scope().indexVersion().wire() : row.getIndexVersion(),
                    outcome.scope().indexRevision(), RetrievalHit.METRIC_L2, row.getDistance(), ranked.rerankScore()));
        }
        return hits;
    }

    private static String validKbId(String kbId) {
        try {
            return kbId != null && UUID.fromString(kbId).toString().equalsIgnoreCase(kbId)
                    ? UUID.fromString(kbId).toString() : null;
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    static String toPgVector(float[] vector) {
        StringBuilder literal = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                literal.append(',');
            }
            literal.append(vector[i]);
        }
        return literal.append(']').toString();
    }

    private record RankedChunk(ScoredChunk row, int vectorRank, Double rerankScore) { }

    private record KeywordOutcome(List<ScoredChunk> rows, String status, Integer candidates) { }

    /** 内部结果：状态 + 安全错误码 + 原始异常（给过渡适配重新抛出，不对外暴露）。 */
    private record QueryOutcome(RetrievalStatus status, String errorCode, IndexScope scope, String kbId,
                                List<RankedChunk> rows, RuntimeException cause, RetrievalRanking ranking) {

        static QueryOutcome noMatch(String errorCode) {
            return noMatch(errorCode, null);
        }

        static QueryOutcome noMatch(String errorCode, RetrievalRanking ranking) {
            return new QueryOutcome(RetrievalStatus.NO_MATCH, errorCode, null, null, List.of(), null, ranking);
        }

        static QueryOutcome unavailable(String errorCode, RuntimeException cause) {
            return new QueryOutcome(RetrievalStatus.UNAVAILABLE, errorCode, null, null, List.of(), cause, null);
        }
    }
}
