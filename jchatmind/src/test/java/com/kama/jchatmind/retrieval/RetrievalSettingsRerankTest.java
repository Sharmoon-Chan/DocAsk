package com.kama.jchatmind.retrieval;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RetrievalSettingsRerankTest {
    @Test
    void defaultsAndBindingPreserveDisabledRerank() {
        RetrievalSettings settings = new RetrievalSettings();
        var rerank = settings.getRerank();
        assertFalse(rerank.isEnabled());
        assertEquals("BAAI/bge-reranker-v2-m3", rerank.getModel());
        assertEquals(20, rerank.getCandidateK());
        assertNull(rerank.getMinScore());
        assertEquals(3000, rerank.getTimeoutMs());
        new Binder(new MapConfigurationPropertySource(Map.of(
                "app.retrieval.rerank.enabled", "true", "app.retrieval.rerank.model", " custom-rerank ",
                "app.retrieval.rerank.candidate-k", "15", "app.retrieval.rerank.min-score", "0.25",
                "app.retrieval.rerank.timeout-ms", "1234")))
                .bind("app.retrieval", Bindable.ofInstance(settings));
        assertTrue(rerank.isEnabled());
        assertEquals("custom-rerank", rerank.getModel());
        assertEquals(15, rerank.getCandidateK());
        assertEquals(0.25, rerank.getMinScore());
        assertEquals(1234, rerank.getTimeoutMs());
        assertEquals(3, settings.getTopK());
        assertNull(settings.getMaxDistance());
    }

    @Test
    void clampsCandidatesAndHandlesInvalidOptionalValues() {
        var rerank = new RetrievalSettings().getRerank();
        rerank.setCandidateK(-1);
        assertEquals(3, rerank.getCandidateK());
        rerank.setCandidateK(100);
        assertEquals(50, rerank.getCandidateK());
        for (int invalid : new int[]{-1, 0}) {
            rerank.setTimeoutMs(invalid);
            assertEquals(3000, rerank.getTimeoutMs());
        }
        for (Double invalid : new Double[]{null, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            rerank.setMinScore(invalid);
            assertNull(rerank.getMinScore());
        }
        for (double raw : new double[]{0, -2, 2.5}) {
            rerank.setMinScore(raw);
            assertEquals(raw, rerank.getMinScore());
        }
        for (String blank : new String[]{null, "", "  "}) {
            rerank.setModel(blank);
            assertEquals("BAAI/bge-reranker-v2-m3", rerank.getModel());
        }
    }
}
