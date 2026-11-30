package com.kama.jchatmind.retrieval;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RerankDocumentTextTest {
    @Test
    void sharedFixtureMatchesBodyChunkerEmbeddingText() throws Exception {
        ObjectMapper json = new ObjectMapper();
        try (var stream = getClass().getClassLoader().getResourceAsStream("retrieval-golden/rerank/document-text.json")) {
            assertNotNull(stream);
            for (var item : json.readTree(stream)) {
                List<String> headings = item.path("headingPath").isNull() ? null
                        : json.convertValue(item.get("headingPath"), new TypeReference<List<String>>() {});
                assertEquals(item.path("expected").textValue(), BodyChunker.embeddingText(headings, item.path("content").textValue()));
            }
        }
    }
}
