package com.kama.jchatmind.retrieval;

import com.kama.jchatmind.mapper.ChunkBgeM3Mapper;
import com.kama.jchatmind.models.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class RetrievalRerankTest {
    private static final String KB = "11111111-1111-4111-8111-111111111111";
    private static final String REV = "22222222-2222-4222-8222-222222222222";
    private static final String DOC = "33333333-3333-4333-8333-333333333333";
    private final ChunkBgeM3Mapper chunks = mock(ChunkBgeM3Mapper.class);
    private final ModelCatalogService catalog = mock(ModelCatalogService.class);
    private ModelRuntimeService runtime = mock(ModelRuntimeService.class);
    private final RetrievalIndexService indexes = mock(RetrievalIndexService.class);
    private final RetrievalIndexRepository repository = mock(RetrievalIndexRepository.class);
    private final RetrievalSettings settings = new RetrievalSettings();
    private ModelDefinition model = model("openai");
    private RetrievalService service;
    private final List<ScoredChunk> rows = new ArrayList<>();

    @BeforeEach
    void setUp() {
        settings.getRerank().setEnabled(true);
        for (int i = 0; i < 5; i++) rows.add(row("chunk-" + i, 0.1 + i, List.of("部署", "数据库"), "正文 " + i));
        when(catalog.embeddingForKnowledgeBase(KB)).thenAnswer(call -> model);
        when(indexes.resolveScope(KB)).thenReturn(new IndexScope(IndexVersion.BODY_V1, REV));
        when(repository.documentNames(any())).thenReturn(Map.of(DOC, "原文.md"));
        when(chunks.searchScoped(eq(KB), any(), anyString(), anyInt())).thenReturn(rows);
        when(runtime.embed(any(), anyString())).thenReturn(new float[1024]);
        when(runtime.rerank(any(), anyString(), anyString(), anyList(), anyInt())).thenReturn(scores(0.1, 0.9, 0.3, 0.5, 0.7));
        service = new RetrievalServiceImpl(chunks, catalog, runtime, indexes, repository, settings);
    }

    @Test
    void disabledRerankUsesOriginalLimitAndSkipsRuntime() {
        settings.getRerank().setEnabled(false);
        var result = retrieve();
        assertEquals(List.of("chunk-0", "chunk-1", "chunk-2"), ids(result));
        assertNull(result.ranking());
        assertTrue(result.hits().stream().allMatch(hit -> hit.rerankScore() == null));
        verify(runtime, never()).rerank(any(), anyString(), anyString(), anyList(), anyInt());
        verify(chunks).searchScoped(eq(KB), eq(REV), anyString(), eq(3));
        settings.setMaxDistance(0.05);
        assertEquals(RetrievalStatus.NO_MATCH, retrieve().status());
    }

    @Test
    void reranksAllCandidatesThenTruncatesAndRenumbers() {
        rows.clear();
        for (int i = 0; i < 20; i++) rows.add(row("chunk-" + i, i + 0.25, List.of("部署", "数据库"), "正文 " + i));
        when(runtime.rerank(any(), anyString(), anyString(), anyList(), anyInt()))
                .thenReturn(scores(IntStream.range(0, 20).mapToDouble(i -> i).toArray()));
        settings.getRerank().setTimeoutMs(1234);
        var result = retrieve();
        assertEquals(List.of("chunk-19", "chunk-18", "chunk-17"), ids(result));
        assertEquals("APPLIED", result.ranking().reranker());
        assertEquals(20, result.ranking().candidates());
        assertEquals(19.0, result.ranking().topScore());
        for (int i = 0; i < 3; i++) {
            var hit = result.hits().get(i);
            assertEquals(i + 1, hit.rank());
            assertEquals(result.retrievalId() + ":" + (i + 1), hit.citationId());
            assertEquals(19.25 - i, hit.distance());
            assertEquals(19.0 - i, hit.rerankScore());
            assertEquals("hash", hit.source().sourceHash());
            assertEquals(List.of("部署", "数据库"), hit.source().headingPath());
        }
        verify(runtime).rerank(eq(model), eq("BAAI/bge-reranker-v2-m3"), eq("query"),
                eq(IntStream.range(0, 20).mapToObj(i -> "部署 > 数据库\n正文 " + i).toList()), eq(1234));
        verify(chunks, times(1)).searchScoped(eq(KB), eq(REV), anyString(), eq(20));
    }

    @Test
    void equalScoresKeepOriginalVectorRank() {
        when(runtime.rerank(any(), anyString(), anyString(), anyList(), anyInt())).thenReturn(new RerankResult(
                List.of(new RerankResult.RerankScore(4, 1), new RerankResult.RerankScore(3, 1),
                        new RerankResult.RerankScore(2, 1), new RerankResult.RerankScore(1, 1),
                        new RerankResult.RerankScore(0, 1)), 5));
        assertEquals(List.of("chunk-0", "chunk-1", "chunk-2"), ids(retrieve()));
    }

    @Test
    void scoreThresholdRejectsStrictlyBelowAndKeepsRanking() {
        settings.getRerank().setMinScore(0.91);
        var rejected = retrieve();
        assertEquals(RetrievalStatus.NO_MATCH, rejected.status());
        assertEquals(RetrievalErrorCode.NO_MATCH, rejected.errorCode());
        assertTrue(rejected.hits().isEmpty());
        assertEquals("APPLIED", rejected.ranking().reranker());
        assertEquals(0.9, rejected.ranking().topScore());
        settings.getRerank().setMinScore(0.9);
        assertEquals(RetrievalStatus.OK, retrieve().status());
    }

    @Test
    void absentScoreThresholdDoesNotRejectSuccessfulRerank() {
        settings.setMaxDistance(0.01);
        assertEquals(RetrievalStatus.OK, retrieve().status());
        settings.getRerank().setMinScore(0.5);
        assertEquals(RetrievalStatus.OK, retrieve().status());
    }

    @Test
    void unauthorizedRerankNeverCallsAnyModelOrSql() {
        assertThrows(RetrievalAccessDeniedException.class, () -> service.retrieve(KB, "query", id -> false));
        verifyNoInteractions(catalog, runtime, chunks, indexes, repository);
    }

    @Test
    void emptyCandidatesSkipRerankAndKeepExistingStatus() {
        rows.clear();
        for (IndexScope scope : List.of(new IndexScope(IndexVersion.BODY_V1, REV), IndexScope.legacy(),
                new IndexScope(IndexVersion.BODY_V1, null))) {
            when(indexes.resolveScope(KB)).thenReturn(scope);
            var result = retrieve();
            assertEquals(RetrievalStatus.NO_MATCH, result.status());
            assertEquals(scope.hasPublishedRevision() || scope.legacyScope() ? "NO_MATCH" : "NO_INDEXED_CONTENT", result.errorCode());
            assertEquals(RetrievalRanking.off(0), result.ranking());
            assertTrue(result.hits().isEmpty());
        }
        verify(runtime, never()).rerank(any(), anyString(), anyString(), anyList(), anyInt());
    }

    @Test
    void legacyCandidatesCanRerankWithoutInventedPositions() {
        when(indexes.resolveScope(KB)).thenReturn(IndexScope.legacy());
        for (var row : rows) {
            row.setMetadata(null); row.setStartLine(null); row.setEndLine(null); row.setSourceHash(null); row.setIndexVersion(null);
        }
        var result = retrieve();
        assertEquals("chunk-1", result.hits().get(0).chunkId());
        for (var hit : result.hits()) {
            assertNull(hit.source().sourceHash()); assertNull(hit.source().startLine()); assertNull(hit.source().endLine());
            assertEquals("legacy-title-v1", hit.indexVersion());
        }
        verify(runtime).rerank(eq(model), anyString(), anyString(), eq(rows.stream().map(ScoredChunk::getContent).toList()), anyInt());
        verify(chunks).searchScoped(eq(KB), isNull(), anyString(), eq(20));
    }

    @Test
    void invalidVectorDistanceNeverStartsRerank() {
        rows.get(0).setDistance(Double.NaN);
        var result = retrieve();
        assertEquals("INDEX_INVALID", result.errorCode());
        assertEquals(RetrievalStatus.UNAVAILABLE, result.status());
        assertNull(result.ranking());
        verify(runtime, never()).rerank(any(), anyString(), anyString(), anyList(), anyInt());
    }

    @Test
    void requireHitsUsesTheSameRerankAndFallbackPath() {
        assertEquals("chunk-1", service.requireHits(KB, "query", id -> true).get(0).chunkId());
        when(runtime.rerank(any(), anyString(), anyString(), anyList(), anyInt()))
                .thenThrow(new RerankException(RerankException.Reason.TIMEOUT, null, 1));
        assertEquals("chunk-0", service.requireHits(KB, "query", id -> true).get(0).chunkId());
        ModelException failure = new ModelException(502, "safe fixture");
        when(runtime.embed(any(), anyString())).thenThrow(failure);
        assertSame(failure, assertThrows(ModelException.class, () -> service.requireHits(KB, "query", id -> true)));
    }

    @ParameterizedTest
    @EnumSource(RerankException.Reason.class)
    void eachFailureFallsBackWithoutPartialAdoption(RerankException.Reason reason) {
        when(runtime.rerank(any(), anyString(), anyString(), anyList(), anyInt())).thenThrow(new RerankException(reason, null, 12));
        assertFallback(reason);
        verify(chunks, times(1)).searchScoped(eq(KB), eq(REV), anyString(), eq(20));
    }

    @ParameterizedTest
    @EnumSource(RerankException.Reason.class)
    void fallbackStillUsesVectorDistanceThreshold(RerankException.Reason reason) {
        when(runtime.rerank(any(), anyString(), anyString(), anyList(), anyInt())).thenThrow(new RerankException(reason, null, 12));
        settings.getRerank().setMinScore(100.0);
        settings.setMaxDistance(0.2);
        assertFallback(reason);
        settings.setMaxDistance(0.05);
        var result = retrieve();
        assertEquals(RetrievalStatus.NO_MATCH, result.status());
        assertTrue(result.hits().isEmpty());
        assertEquals("FALLBACK", result.ranking().reranker());
        assertNull(result.ranking().topScore());
    }

    @ParameterizedTest
    @MethodSource("malformedScenarios")
    void malformedResultIsDiscardedAsAWhole(String body) {
        rows.subList(2, rows.size()).clear();
        useRuntime(WebClient.builder().exchangeFunction(request -> Mono.just(ClientResponse.create(org.springframework.http.HttpStatus.OK)
                .header("Content-Type", "application/json").body(body).build())));
        try {
            assertFallback(RerankException.Reason.INVALID_RESPONSE);
        } finally { runtime.close(); }
    }

    static Stream<String> malformedScenarios() {
        List<String> bodies = new ArrayList<>(List.of("not-json", "{}", "{\"results\":null}", "{\"results\":{}}",
                "{\"results\":[]}", "{\"results\":[{}]}", "{\"results\":[{},{},{}]}", "{\"results\":[null,{}]}"));
        for (String index : List.of("null", "true", "0.5", "\"0\"", "-1", "2", "2147483648", "1")) {
            bodies.add("{\"results\":[{\"index\":" + index + ",\"relevance_score\":10},{\"index\":1,\"relevance_score\":0.9}]}");
        }
        bodies.add("{\"results\":[{\"relevance_score\":10},{\"index\":1,\"relevance_score\":0.9}]}");
        for (String score : List.of("null", "true", "\"10\"", "1e1000")) {
            bodies.add("{\"results\":[{\"index\":0,\"relevance_score\":" + score + "},{\"index\":1,\"relevance_score\":0.9}]}");
        }
        bodies.add("{\"results\":[{\"index\":0},{\"index\":1,\"relevance_score\":0.9}]}");
        return bodies.stream();
    }

    @ParameterizedTest
    @ValueSource(strings = {"http", "timeout", "ollama"})
    void httpTimeoutAndProtocolFailuresReachFallback(String scenario) {
        if (scenario.equals("ollama")) model = model("ollama");
        if (scenario.equals("timeout")) settings.getRerank().setTimeoutMs(80);
        useRuntime(WebClient.builder().exchangeFunction(request -> scenario.equals("http")
                ? Mono.just(ClientResponse.create(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR).body("private").build())
                : Mono.never()));
        try {
            var reason = switch (scenario) {
                case "http" -> RerankException.Reason.PROVIDER_ERROR;
                case "timeout" -> RerankException.Reason.TIMEOUT;
                default -> RerankException.Reason.UNSUPPORTED_PROTOCOL;
            };
            settings.setMaxDistance(0.2);
            assertFallback(reason);
            settings.setMaxDistance(0.05);
            assertEquals(RetrievalStatus.NO_MATCH, retrieve().status());
        } finally { runtime.close(); }
    }

    @Test
    void candidateLimitNeverFallsBelowTopK() {
        settings.getRerank().setCandidateK(3);
        settings.setTopK(5);
        assertEquals(5, retrieve().hits().size());
        verify(chunks).searchScoped(eq(KB), eq(REV), anyString(), eq(5));
    }

    private void assertFallback(RerankException.Reason reason) {
        var result = retrieve();
        assertEquals(RetrievalStatus.OK, result.status());
        assertEquals(rows.stream().limit(3).map(ScoredChunk::getId).toList(), ids(result));
        assertEquals("FALLBACK", result.ranking().reranker());
        assertEquals(reason.name(), result.ranking().reason());
        assertEquals(rows.size(), result.ranking().candidates());
        assertNull(result.ranking().topScore());
        assertTrue(result.hits().stream().allMatch(hit -> hit.rerankScore() == null));
    }

    private RetrievalEnvelope retrieve() { return service.retrieve(KB, " query ", id -> true); }
    private List<String> ids(RetrievalEnvelope result) { return result.hits().stream().map(RetrievalHit::chunkId).toList(); }

    private void useRuntime(WebClient.Builder builder) {
        runtime = spy(new ModelRuntimeService(mock(ModelSecretCipher.class), new ModelSettings(), builder));
        doReturn(new float[1024]).when(runtime).embed(any(), anyString());
        service = new RetrievalServiceImpl(chunks, catalog, runtime, indexes, repository, settings);
    }

    private static ScoredChunk row(String id, double distance, List<String> headings, String content) {
        ScoredChunk row = new ScoredChunk();
        row.setId(id); row.setKbId(KB); row.setDocId(DOC); row.setContent(content); row.setDistance(distance);
        row.setIndexVersion("body-v1"); row.setSourceHash("hash"); row.setStartLine(5); row.setEndLine(9);
        row.setMetadata(ChunkMetadata.encode(new ChunkDraft(DOC, 0, headings, 5, 9, "hash", content,
                BodyChunker.embeddingText(headings, content)), IndexVersion.BODY_V1, "原文.md"));
        return row;
    }

    private static RerankResult scores(double... values) {
        return new RerankResult(IntStream.range(0, values.length)
                .mapToObj(i -> new RerankResult.RerankScore(i, values[i])).toList(), 12);
    }

    private static ModelDefinition model(String protocol) {
        return new ModelDefinition("bound", "bound", ModelKind.EMBEDDING, protocol, "http://fixture.invalid/v1", "BAAI/bge-m3",
                null, true, true, 1024, Instant.EPOCH, Instant.EPOCH);
    }
}
