package com.kama.jchatmind.retrieval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.kama.jchatmind.mapper.ChunkBgeM3Mapper;
import com.kama.jchatmind.models.ModelCatalogService;
import com.kama.jchatmind.models.ModelDefinition;
import com.kama.jchatmind.models.ModelKind;
import com.kama.jchatmind.models.ModelRuntimeService;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Pinned on fd938c2 before any production rerank changes; do not update these expectations. */
class RetrievalEnvelopeByteCompatibilityTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String KB = "11111111-1111-4111-8111-111111111111";
    private static final String REV = "22222222-2222-4222-8222-222222222222";
    private static final String DOC = "33333333-3333-4333-8333-333333333333";
    private static final String CHUNK = "44444444-4444-4444-8444-444444444444";
    private static final String FIXED_ID = "pinned-retrieval";

    // Compact bytes actually emitted by the service on fd938c2 with the setup below.
    private static final String OK = """
            {"schemaVersion":1,"retrievalId":"pinned-retrieval","status":"OK","hits":[{"citationId":"pinned-retrieval:1","chunkId":"44444444-4444-4444-8444-444444444444","kbId":"11111111-1111-4111-8111-111111111111","rank":1,"content":"正文片段","source":{"documentId":"33333333-3333-4333-8333-333333333333","documentName":"设计.md","headingPath":[],"sourceHash":"hash-1","startLine":5,"endLine":9},"indexVersion":"body-v1","indexRevision":"22222222-2222-4222-8222-222222222222","metric":"l2","distance":0.25}]}
            """.strip();
    private static final String LEGACY = """
            {"schemaVersion":1,"retrievalId":"pinned-retrieval","status":"OK","hits":[{"citationId":"pinned-retrieval:1","chunkId":"44444444-4444-4444-8444-444444444444","kbId":"11111111-1111-4111-8111-111111111111","rank":1,"content":"正文片段","source":{"documentId":"33333333-3333-4333-8333-333333333333","documentName":"设计.md","headingPath":[],"sourceHash":null,"startLine":null,"endLine":null},"indexVersion":"legacy-title-v1","indexRevision":"legacy-unversioned","metric":"l2","distance":0.25}]}
            """.strip();
    private static final String NO_MATCH = """
            {"schemaVersion":1,"retrievalId":"pinned-retrieval","status":"NO_MATCH","hits":[],"errorCode":"NO_MATCH"}
            """.strip();
    private static final String UNAVAILABLE = """
            {"schemaVersion":1,"retrievalId":"pinned-retrieval","status":"UNAVAILABLE","hits":[],"errorCode":"EMBEDDING_UNAVAILABLE"}
            """.strip();

    @Test
    void oldFixturesSerializeToIdenticalCompactBytes() throws Exception {
        for (String name : List.of("ok.json", "no-match.json", "unavailable.json", "legacy-no-position.json")) {
            try (var stream = getClass().getClassLoader().getResourceAsStream("retrieval-golden/envelopes/" + name)) {
                assertNotNull(stream, name);
                byte[] original = stream.readAllBytes();
                byte[] compact = JSON.writeValueAsBytes(JSON.readTree(original));
                RetrievalEnvelope parsed = JSON.readValue(original, RetrievalEnvelope.class);
                assertArrayEquals(compact, JSON.writeValueAsBytes(parsed), name);
            }
        }
    }

    @Test
    void disabledServiceEnvelopeMatchesOldBytes() throws Exception {
        ChunkBgeM3Mapper chunks = mock(ChunkBgeM3Mapper.class);
        ModelCatalogService catalog = mock(ModelCatalogService.class);
        ModelRuntimeService runtime = mock(ModelRuntimeService.class);
        RetrievalIndexService indexes = mock(RetrievalIndexService.class);
        RetrievalIndexRepository repository = mock(RetrievalIndexRepository.class);
        RetrievalSettings settings = new RetrievalSettings();
        RetrievalService service = new RetrievalServiceImpl(chunks, catalog, runtime, indexes, repository, settings);
        ModelDefinition model = new ModelDefinition("bge-m3", "bge-m3", ModelKind.EMBEDDING, "openai",
                "https://example.invalid", "BAAI/bge-m3", null, true, true, 1024, Instant.EPOCH, Instant.EPOCH);
        when(catalog.embeddingForKnowledgeBase(KB)).thenReturn(model);
        when(runtime.embed(eq(model), anyString())).thenReturn(new float[1024]);
        when(indexes.resolveScope(KB)).thenReturn(new IndexScope(IndexVersion.BODY_V1, REV));
        when(repository.documentNames(any())).thenReturn(Map.of(DOC, "设计.md"));
        ScoredChunk row = new ScoredChunk();
        row.setId(CHUNK);
        row.setDocId(DOC);
        row.setContent("正文片段");
        row.setIndexVersion("body-v1");
        row.setSourceHash("hash-1");
        row.setStartLine(5);
        row.setEndLine(9);
        row.setDistance(0.25);
        when(chunks.searchScoped(eq(KB), any(), anyString(), anyInt())).thenReturn(List.of(row));
        assertBytes(OK, service.retrieve(KB, " 查询 ", id -> true));

        settings.setMaxDistance(0.1);
        assertBytes(NO_MATCH, service.retrieve(KB, "查询", id -> true));
        settings.setMaxDistance(null);
        when(indexes.resolveScope(KB)).thenReturn(IndexScope.legacy());
        row.setIndexVersion(null);
        row.setSourceHash(null);
        row.setStartLine(null);
        row.setEndLine(null);
        assertBytes(LEGACY, service.retrieve(KB, "查询", id -> true));

        when(runtime.embed(eq(model), anyString())).thenThrow(new IllegalStateException("fixture failure"));
        assertBytes(UNAVAILABLE, service.retrieve(KB, "查询", id -> true));
    }

    private static void assertBytes(String expected, RetrievalEnvelope envelope) throws Exception {
        String normalized = JSON.writeValueAsString(envelope).replace(envelope.retrievalId(), FIXED_ID);
        assertArrayEquals(expected.getBytes(StandardCharsets.UTF_8), normalized.getBytes(StandardCharsets.UTF_8));
    }
}
