package com.kama.jchatmind.retrieval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kama.jchatmind.models.RerankException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RetrievalRankingTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void rejectsInconsistentRankingAndScoreCombinations() {
        assertThrows(IllegalArgumentException.class, () -> RetrievalRanking.applied(0, 0, 0.5));
        assertThrows(IllegalArgumentException.class, () -> RetrievalRanking.applied(1, -1, 0.5));
        assertThrows(IllegalArgumentException.class, () -> RetrievalRanking.applied(1, 0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> RetrievalRanking.fallback(0, 0, RerankException.Reason.TIMEOUT));
        assertThrows(IllegalArgumentException.class, () -> RetrievalRanking.fallback(1, -1, RerankException.Reason.TIMEOUT));
        assertThrows(IllegalArgumentException.class, () -> RetrievalRanking.fallback(1, 0, null));
        assertThrows(IllegalArgumentException.class, () -> RetrievalRanking.off(-1));
        assertThrows(IllegalArgumentException.class, () -> new RetrievalRanking("future", "future", -1, null, null, null));
        assertThrows(IllegalArgumentException.class, () -> new RetrievalRanking("future", "future", 1, -1L, null, null));
        for (double score : new double[]{Double.NaN, Double.NEGATIVE_INFINITY, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new RetrievalRanking("future", "future", 1, 0L, score, null));
            assertThrows(IllegalArgumentException.class, () -> hit(score));
        }
        assertEquals("vector", RetrievalRanking.off(5).pipeline());
        assertNull(RetrievalRanking.off(5).latencyMs());
        assertEquals("APPLIED", RetrievalRanking.applied(1, 0, 0).reranker());
        assertEquals("TIMEOUT", RetrievalRanking.fallback(1, 0, RerankException.Reason.TIMEOUT).reason());
    }

    @Test
    void appliedAndFallbackEnvelopesRoundTripWithDefaultMapper() throws Exception {
        for (RetrievalRanking ranking : List.of(RetrievalRanking.applied(3, 123, 0.75),
                RetrievalRanking.fallback(3, 100, RerankException.Reason.PROVIDER_ERROR), RetrievalRanking.off(0),
                new RetrievalRanking("hybrid", "OFF", 5, null, null, null),
                new RetrievalRanking("future", "UNKNOWN", 2, 1L, null, "FUTURE_REASON"))) {
            Double score = "APPLIED".equals(ranking.reranker()) ? ranking.topScore() : null;
            RetrievalEnvelope envelope = RetrievalEnvelope.ok("ret", List.of(hit(score)), ranking);
            String encoded = json.writeValueAsString(envelope);
            assertEquals(envelope, json.readValue(encoded, RetrievalEnvelope.class));
            assertEquals(score != null, json.readTree(encoded).path("hits").get(0).has("rerankScore"));
            assertFalse(encoded.contains("probability"));
            assertFalse(encoded.contains("confidence"));
        }
        var rejected = RetrievalEnvelope.noMatch("ret", "NO_MATCH", RetrievalRanking.applied(3, 10, 0.1));
        assertEquals(rejected, json.readValue(json.writeValueAsString(rejected), RetrievalEnvelope.class));
        // Readers accept newer combinations; producers enforce their own score association in the service.
        var future = RetrievalEnvelope.ok("ret", List.of(hit(1.5)), RetrievalRanking.off(5));
        assertEquals(future, json.readValue(json.writeValueAsString(future), RetrievalEnvelope.class));
    }

    @ParameterizedTest
    @ValueSource(doubles = {-2, 0, 1, 2.5})
    void finiteRawScoresAreNotClampedOrConverted(double score) throws Exception {
        RetrievalRanking ranking = RetrievalRanking.applied(1, 0, score);
        assertEquals(score, ranking.topScore());
        assertEquals(score, hit(score).rerankScore());
        assertEquals(score, json.readTree(json.writeValueAsString(hit(score))).path("rerankScore").doubleValue());
    }

    private static RetrievalHit hit(Double score) {
        return new RetrievalHit("ret:1", "chunk", "kb", 1, "text",
                SourceLocation.withoutPosition("doc", "name", List.of()), "body-v1", "rev", "l2", 0.5, score);
    }
}
