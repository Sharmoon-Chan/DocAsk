package com.kama.jchatmind.retrieval;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kama.jchatmind.mapper.ChunkBgeM3Mapper;
import com.kama.jchatmind.models.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;

import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RetrievalHybridTest {
    private static final String KB = "11111111-1111-4111-8111-111111111111";
    private static final String REV = "22222222-2222-4222-8222-222222222222";
    private static final String DOC = "33333333-3333-4333-8333-333333333333";
    private final ChunkBgeM3Mapper chunks = mock(ChunkBgeM3Mapper.class);
    private final ModelCatalogService catalog = mock(ModelCatalogService.class);
    private final ModelRuntimeService runtime = mock(ModelRuntimeService.class);
    private final RetrievalIndexService indexes = mock(RetrievalIndexService.class);
    private final RetrievalIndexRepository repository = mock(RetrievalIndexRepository.class);
    private final RetrievalSettings settings = new RetrievalSettings();
    private final ModelDefinition model = new ModelDefinition("bound", "bound", ModelKind.EMBEDDING, "openai",
            "https://fixture.invalid", "BAAI/bge-m3", null, true, true, 1024, Instant.EPOCH, Instant.EPOCH);
    private final List<ScoredChunk> vector = new ArrayList<>();
    private final List<ScoredChunk> keyword = new ArrayList<>();
    private RetrievalServiceImpl service;

    @BeforeEach
    void setUp() {
        settings.getHybrid().setEnabled(true);
        for (int i = 1; i <= 4; i++) vector.add(row(i, i / 10.0));
        keyword.add(row(4, 9));
        keyword.add(row(2, 9));
        keyword.add(row(5, 0.7));
        when(catalog.embeddingForKnowledgeBase(KB)).thenReturn(model);
        when(indexes.resolveScope(KB)).thenReturn(new IndexScope(IndexVersion.BODY_V1, REV));
        when(runtime.embed(eq(model), anyString())).thenReturn(new float[1024]);
        when(repository.documentNames(any())).thenReturn(Map.of(DOC, "source.md"));
        when(chunks.searchScoped(eq(KB), any(), anyString(), anyInt())).thenAnswer(call ->
                new ArrayList<>(vector.subList(0, Math.min(vector.size(), call.getArgument(3, Integer.class)))));
        when(chunks.countSearchTerms(anyString())).thenReturn(2);
        when(chunks.searchKeywordScoped(eq(KB), eq(REV), anyString(), anyString(), anyInt())).thenAnswer(call ->
                new ArrayList<>(keyword.subList(0, Math.min(keyword.size(), call.getArgument(4, Integer.class)))));
        when(runtime.rerank(eq(model), anyString(), anyString(), anyList(), anyInt())).thenAnswer(call ->
                scores(IntStream.range(0, ((List<?>) call.getArgument(3)).size()).mapToDouble(i -> 1).toArray()));
        service = new RetrievalServiceImpl(chunks, catalog, runtime, indexes, repository, settings);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void disabledHybridKeepsTask09LimitsAndKeywordFieldsAbsent(boolean rerank) throws Exception {
        settings.getHybrid().setEnabled(false);
        settings.getRerank().setEnabled(rerank);
        var result = retrieve();
        assertEquals(ids(1, 2, 3), ids(result));
        verify(chunks).searchScoped(eq(KB), eq(REV), anyString(), eq(rerank ? 20 : 3));
        noKeywords();
        if (rerank) {
            assertEquals("vector", result.ranking().pipeline());
            assertEquals("APPLIED", result.ranking().reranker());
            assertNull(result.ranking().keywordStatus());
            assertNull(result.ranking().keywordCandidates());
        } else assertNull(result.ranking());
        String json = new ObjectMapper().writeValueAsString(result);
        assertFalse(json.contains("keywordStatus"));
        assertFalse(json.contains("keywordCandidates"));
    }

    @Test
    void appliedHybridDirectlyReturnsFusionTopKAndCountsFullUnion() {
        var result = retrieve();
        assertEquals(RetrievalStatus.OK, result.status());
        assertEquals(ids(2, 4, 1), ids(result));
        assertEquals("hybrid", result.ranking().pipeline());
        assertEquals("APPLIED", result.ranking().keywordStatus());
        assertEquals(3, result.ranking().keywordCandidates());
        assertEquals(5, result.ranking().candidates());
        assertEquals("OFF", result.ranking().reranker());
        assertNull(result.ranking().latencyMs());
        assertNull(result.ranking().topScore());
        assertEquals(List.of(0.2, 0.4, 0.1), result.hits().stream().map(RetrievalHit::distance).toList());
        assertTrue(result.hits().stream().allMatch(hit -> hit.rerankScore() == null));
        for (int i = 0; i < result.hits().size(); i++) {
            assertEquals(i + 1, result.hits().get(i).rank());
            assertEquals(result.retrievalId() + ":" + (i + 1), result.hits().get(i).citationId());
        }
        var order = inOrder(catalog, indexes, runtime, chunks);
        order.verify(catalog).embeddingForKnowledgeBase(KB);
        order.verify(indexes).resolveScope(KB);
        order.verify(runtime).embed(model, "private-query");
        String literal = RetrievalServiceImpl.toPgVector(new float[1024]);
        order.verify(chunks).searchScoped(KB, REV, literal, 20);
        order.verify(chunks).countSearchTerms("private-query");
        order.verify(chunks).searchKeywordScoped(KB, REV, "private-query", literal, 20);
        verify(runtime, never()).rerank(any(), anyString(), anyString(), anyList(), anyInt());
    }

    @Test
    void keywordOnlyHitCanSurviveFusionWithItsOwnDistance() {
        keyword.clear();
        keyword.add(row(5, 7.0));
        settings.setTopK(5);
        var result = retrieve();
        assertEquals(ids(1, 5, 2, 3, 4), ids(result));
        assertEquals(7.0, result.hits().get(1).distance());
        assertEquals(5, result.ranking().candidates());
    }

    @Test
    void wordsWithoutMatchesStillApplyWithZeroKeywordCandidates() {
        keyword.clear();
        var result = retrieve();
        assertEquals(ids(1, 2, 3), ids(result));
        assertEquals("hybrid", result.ranking().pipeline());
        assertEquals("APPLIED", result.ranking().keywordStatus());
        assertEquals(0, result.ranking().keywordCandidates());
        assertEquals(4, result.ranking().candidates());
    }

    @Test
    void noTermsSkipsKeywordQueryAndKeepsVectorRanking() {
        when(chunks.countSearchTerms(anyString())).thenReturn(0);
        var result = retrieve();
        assertVectorFallback(result, "NO_TERMS");
        verify(chunks).countSearchTerms("private-query");
        verify(chunks, never()).searchKeywordScoped(any(), any(), any(), any(), anyInt());
    }

    @Test
    void countFailureFallsBackWithoutKeywordQueryOrRetry() {
        when(chunks.countSearchTerms(anyString())).thenThrow(new IllegalStateException("sensitive details"));
        assertVectorFallback(retrieve(), "FALLBACK");
        verify(chunks, times(1)).countSearchTerms(anyString());
        verify(chunks, never()).searchKeywordScoped(any(), any(), any(), any(), anyInt());
        verify(chunks, times(1)).searchScoped(any(), any(), any(), anyInt());
    }

    @Test
    void keywordQueryFailureFallsBackWithoutRetry() {
        when(chunks.searchKeywordScoped(any(), any(), any(), any(), anyInt())).thenThrow(new IllegalStateException("sensitive details"));
        assertVectorFallback(retrieve(), "FALLBACK");
        verify(chunks, times(1)).searchKeywordScoped(any(), any(), any(), any(), anyInt());
        verify(chunks, times(1)).countSearchTerms(anyString());
        verify(chunks, times(1)).searchScoped(any(), any(), any(), anyInt());
    }

    static Stream<Double> invalidDistances() {
        return Stream.of(null, -0.1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY);
    }

    @ParameterizedTest
    @MethodSource("invalidDistances")
    void invalidKeywordDistanceDiscardsWholeLane(Double distance) {
        keyword.get(1).setDistance(distance);
        assertVectorFallback(retrieve(), "FALLBACK");
    }

    @ParameterizedTest
    @MethodSource("invalidDistances")
    void vectorDataErrorsRemainUnavailableAndSkipKeywordLane(Double distance) {
        vector.get(0).setDistance(distance);
        var result = retrieve();
        assertEquals(RetrievalStatus.UNAVAILABLE, result.status());
        assertEquals(RetrievalErrorCode.INDEX_INVALID, result.errorCode());
        noKeywords();
    }

    @Test
    void vectorQueryErrorsRemainUnavailable() {
        when(chunks.searchScoped(any(), any(), any(), anyInt())).thenThrow(new IllegalStateException("vector down"));
        var result = retrieve();
        assertEquals(RetrievalStatus.UNAVAILABLE, result.status());
        assertEquals(RetrievalErrorCode.INDEX_UNAVAILABLE, result.errorCode());
        assertNull(result.ranking());
        noKeywords();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void legacyScopeKeepsTask09BehaviorEvenWhenHybridIsEnabled(boolean rerank) {
        when(indexes.resolveScope(KB)).thenReturn(IndexScope.legacy());
        settings.getRerank().setEnabled(rerank);
        var result = retrieve();
        assertEquals(RetrievalStatus.OK, result.status());
        verify(chunks).searchScoped(eq(KB), isNull(), anyString(), eq(rerank ? 20 : 3));
        noKeywords();
        if (!rerank) assertNull(result.ranking());
        else {
            assertEquals("vector", result.ranking().pipeline());
            assertEquals("APPLIED", result.ranking().reranker());
            assertNull(result.ranking().keywordStatus());
            assertNull(result.ranking().keywordCandidates());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void emptyVectorCandidatesSkipBothKeywordQueriesAndRerank(boolean rerank) {
        vector.clear();
        settings.getRerank().setEnabled(rerank);
        var result = retrieve();
        assertEquals(RetrievalStatus.NO_MATCH, result.status());
        assertEquals(RetrievalRanking.off(0), result.ranking());
        noKeywords();
        verify(runtime, never()).rerank(any(), anyString(), anyString(), anyList(), anyInt());
    }

    @Test
    void bodyScopeWithoutPublishedRevisionDoesNotEnterHybrid() {
        when(indexes.resolveScope(KB)).thenReturn(new IndexScope(IndexVersion.BODY_V1, null));
        vector.clear();
        var result = retrieve();
        assertEquals(RetrievalStatus.NO_MATCH, result.status());
        assertEquals(RetrievalErrorCode.NO_INDEXED_CONTENT, result.errorCode());
        assertNull(result.ranking());
        noKeywords();
    }

    @Test
    void rerankReceivesExactlyFusionPrefixAndTiesKeepFusionOrder() {
        settings.getRerank().setEnabled(true);
        settings.getRerank().setCandidateK(3);
        var result = retrieve();
        assertEquals(ids(2, 1, 4), ids(result));
        assertEquals("hybrid", result.ranking().pipeline());
        assertEquals("APPLIED", result.ranking().reranker());
        assertEquals(3, result.ranking().candidates());
        verify(chunks).searchScoped(eq(KB), eq(REV), anyString(), eq(3));
        verify(runtime).rerank(eq(model), eq(settings.getRerank().getModel()), eq("private-query"),
                eq(List.of("Heading\nbody-2", "Heading\nbody-1", "Heading\nbody-4")), eq(3000));
    }

    @Test
    void successfulRerankSortsAfterFusionAndScoreThresholdRemainsStrict() {
        settings.getRerank().setEnabled(true);
        settings.getRerank().setMinScore(0.6);
        settings.setMaxDistance(0.01);
        when(runtime.rerank(any(), anyString(), anyString(), anyList(), anyInt())).thenReturn(scores(0.2, 0.3, 0.6, 0.1, 0.4));
        var result = retrieve();
        assertEquals(RetrievalStatus.OK, result.status());
        assertEquals(ids(1, 5, 4), ids(result));
        assertEquals(5, result.ranking().candidates());
        assertEquals(0.6, result.ranking().topScore());
        settings.getRerank().setMinScore(0.601);
        var rejected = retrieve();
        assertEquals(RetrievalStatus.NO_MATCH, rejected.status());
        assertTrue(rejected.hits().isEmpty());
        assertEquals("hybrid", rejected.ranking().pipeline());
        assertEquals("APPLIED", rejected.ranking().keywordStatus());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void maxDistanceUsesOriginalVectorTop1WhenRerankIsOffOrFallsBack(boolean rerank) {
        settings.getRerank().setEnabled(rerank);
        settings.getRerank().setMinScore(99.0);
        when(runtime.rerank(any(), anyString(), anyString(), anyList(), anyInt())).thenThrow(
                new RerankException(RerankException.Reason.TIMEOUT, null, 15));
        settings.setMaxDistance(0.1);
        var result = retrieve();
        assertEquals(RetrievalStatus.OK, result.status());
        assertEquals(ids(2, 4, 1), ids(result));
        assertTrue(result.hits().getFirst().distance() > settings.getMaxDistance());
        assertEquals(rerank ? "FALLBACK" : "OFF", result.ranking().reranker());
        assertEquals("APPLIED", result.ranking().keywordStatus());
        assertTrue(result.hits().stream().allMatch(hit -> hit.rerankScore() == null));
        settings.setMaxDistance(0.099);
        assertEquals(RetrievalStatus.NO_MATCH, retrieve().status());
    }

    @Test
    void hybridVectorLimitIsAtLeastTopKAndKeywordKIsIndependent() {
        settings.setTopK(8);
        settings.getRerank().setCandidateK(3);
        settings.getHybrid().setKeywordK(11);
        retrieve();
        verify(chunks).searchScoped(eq(KB), eq(REV), anyString(), eq(8));
        verify(chunks).searchKeywordScoped(eq(KB), eq(REV), anyString(), anyString(), eq(11));
    }

    @ParameterizedTest
    @ValueSource(strings = {"NO_TERMS", "FALLBACK"})
    void keywordLaneFallbackCanStillRerankVectorCandidates(String status) {
        settings.getRerank().setEnabled(true);
        if ("NO_TERMS".equals(status)) when(chunks.countSearchTerms(anyString())).thenReturn(0);
        else when(chunks.countSearchTerms(anyString())).thenThrow(new IllegalStateException("sensitive details"));
        var result = retrieve();
        assertEquals(RetrievalStatus.OK, result.status());
        assertEquals(ids(1, 2, 3), ids(result));
        assertEquals("vector", result.ranking().pipeline());
        assertEquals("APPLIED", result.ranking().reranker());
        assertEquals(status, result.ranking().keywordStatus());
        assertNull(result.ranking().keywordCandidates());
        assertEquals(4, result.ranking().candidates());
        verify(runtime).rerank(eq(model), anyString(), anyString(),
                eq(List.of("Heading\nbody-1", "Heading\nbody-2", "Heading\nbody-3", "Heading\nbody-4")), anyInt());
    }

    @Test
    void unauthorizedRequestsMakeNoModelOrSqlCalls() {
        assertThrows(RetrievalAccessDeniedException.class, () -> service.retrieve(KB, "private-query", id -> false));
        verifyNoInteractions(chunks, catalog, runtime, indexes, repository);
    }

    @Test
    void invalidInputIsRejectedBeforeModelAndSql() {
        var result = service.retrieve(KB, " ", id -> true);
        assertEquals(RetrievalStatus.UNAVAILABLE, result.status());
        assertEquals(RetrievalErrorCode.INVALID_REQUEST, result.errorCode());
        verifyNoInteractions(chunks, catalog, runtime, indexes, repository);
    }

    @Test
    void fallbackLogsOnlyExceptionTypeAndSqlStateAndDoesNotLeakMessage() {
        String privateMessage = "private-query body-2 https://sensitive.invalid Authorization secret-key";
        when(chunks.countSearchTerms(anyString())).thenThrow(new IllegalStateException(privateMessage,
                new SQLException(privateMessage, "42501")));
        Logger logger = (Logger) LoggerFactory.getLogger(RetrievalServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertVectorFallback(retrieve(), "FALLBACK");
            assertEquals(1, appender.list.size());
            var event = appender.list.getFirst();
            assertEquals("keyword fallback: IllegalStateException SQLState=42501", event.getFormattedMessage());
            assertNull(event.getThrowableProxy());
            assertFalse(event.getFormattedMessage().contains(privateMessage));
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "private-query", "https://sensitive.invalid"})
    void fallbackLogOmitsAbsentOrMalformedSqlState(String state) {
        RuntimeException failure = state.isEmpty() ? new IllegalStateException("private-query")
                : new IllegalStateException("private-query", new SQLException("private-query", state));
        when(chunks.countSearchTerms(anyString())).thenThrow(failure);
        Logger logger = (Logger) LoggerFactory.getLogger(RetrievalServiceImpl.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertVectorFallback(retrieve(), "FALLBACK");
            assertEquals(1, appender.list.size());
            assertEquals("keyword fallback: IllegalStateException", appender.list.getFirst().getFormattedMessage());
            assertNull(appender.list.getFirst().getThrowableProxy());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private RetrievalEnvelope retrieve() { return service.retrieve(KB, " private-query ", id -> true); }

    private void assertVectorFallback(RetrievalEnvelope result, String status) {
        assertEquals(RetrievalStatus.OK, result.status());
        assertEquals(ids(1, 2, 3), ids(result));
        assertEquals("vector", result.ranking().pipeline());
        assertEquals("OFF", result.ranking().reranker());
        assertEquals(status, result.ranking().keywordStatus());
        assertNull(result.ranking().keywordCandidates());
        assertTrue(result.hits().stream().allMatch(hit -> hit.rerankScore() == null));
    }

    private void noKeywords() {
        verify(chunks, never()).countSearchTerms(any());
        verify(chunks, never()).searchKeywordScoped(any(), any(), any(), any(), anyInt());
    }

    private static String id(int value) { return String.format(Locale.ROOT, "00000000-0000-0000-0000-%012d", value); }
    private static List<String> ids(int... values) { return IntStream.of(values).mapToObj(RetrievalHybridTest::id).toList(); }
    private static List<String> ids(RetrievalEnvelope result) { return result.hits().stream().map(RetrievalHit::chunkId).toList(); }

    private static ScoredChunk row(int value, double distance) {
        ScoredChunk row = new ScoredChunk();
        row.setId(id(value)); row.setKbId(KB); row.setDocId(DOC); row.setContent("body-" + value);
        row.setDistance(distance); row.setIndexVersion("body-v1"); row.setRevisionId(REV);
        row.setMetadata("{\"headingPath\":[\"Heading\"]}");
        return row;
    }

    private static RerankResult scores(double... scores) {
        return new RerankResult(IntStream.range(0, scores.length)
                .mapToObj(i -> new RerankResult.RerankScore(i, scores[i])).toList(), 12);
    }
}
