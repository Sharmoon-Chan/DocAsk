package com.kama.jchatmind.retrieval;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RetrievalSettingsHybridTest {
    @Test
    void defaultsAndBindingKeepHybridOptInWithoutChangingRerank() {
        var settings = new RetrievalSettings();
        var hybrid = settings.getHybrid();
        assertFalse(hybrid.isEnabled());
        assertEquals(20, hybrid.getKeywordK());
        assertEquals(60, hybrid.getRrfK());
        new Binder(new MapConfigurationPropertySource(Map.of("app.retrieval.hybrid.enabled", "true",
                "app.retrieval.hybrid.keyword-k", "35", "app.retrieval.hybrid.rrf-k", "80")))
                .bind("app.retrieval", Bindable.ofInstance(settings));
        assertTrue(hybrid.isEnabled());
        assertEquals(35, hybrid.getKeywordK());
        assertEquals(80, hybrid.getRrfK());
        assertEquals(3, settings.getTopK());
        assertFalse(settings.getRerank().isEnabled());
        assertEquals(20, settings.getRerank().getCandidateK());
        assertNull(settings.getRerank().getMinScore());
        assertNull(settings.getMaxDistance());
    }

    @Test
    void clampsKeywordAndRrfLimitsAtBothBoundaries() {
        var hybrid = new RetrievalSettings().getHybrid();
        for (int value : new int[]{Integer.MIN_VALUE, -1, 0, 2}) {
            hybrid.setKeywordK(value);
            assertEquals(3, hybrid.getKeywordK());
        }
        for (int value : new int[]{51, Integer.MAX_VALUE}) {
            hybrid.setKeywordK(value);
            assertEquals(50, hybrid.getKeywordK());
        }
        for (int value : new int[]{Integer.MIN_VALUE, -1, 0}) {
            hybrid.setRrfK(value);
            assertEquals(1, hybrid.getRrfK());
        }
        for (int value : new int[]{1001, Integer.MAX_VALUE}) {
            hybrid.setRrfK(value);
            assertEquals(1000, hybrid.getRrfK());
        }
        hybrid.setKeywordK(3);
        hybrid.setRrfK(1000);
        assertEquals(3, hybrid.getKeywordK());
        assertEquals(1000, hybrid.getRrfK());
    }
}
