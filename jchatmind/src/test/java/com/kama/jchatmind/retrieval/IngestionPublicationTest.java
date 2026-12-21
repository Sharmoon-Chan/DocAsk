package com.kama.jchatmind.retrieval;

import com.kama.jchatmind.mapper.ChunkBgeM3Mapper;
import com.kama.jchatmind.models.ModelCatalogService;
import com.kama.jchatmind.models.ModelDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IngestionPublicationTest {
    private static final String KB = UUID.randomUUID().toString();
    private static final String BASE = UUID.randomUUID().toString();
    private static final String CURRENT = UUID.randomUUID().toString();
    private static final String NEXT = UUID.randomUUID().toString();
    private static final SourceRef EXISTING = new SourceRef(UUID.randomUUID().toString(), "original");
    private static final SourceRef SIBLING = new SourceRef(UUID.randomUUID().toString(), "sibling");
    private static final SourceRef INCOMING = new SourceRef(UUID.randomUUID().toString(), "incoming");

    private final RetrievalIndexRepository repository = mock(RetrievalIndexRepository.class);
    private final ChunkBgeM3Mapper chunks = mock(ChunkBgeM3Mapper.class);
    private final ModelCatalogService catalog = mock(ModelCatalogService.class);
    private final IndexPublisher publisher = new IndexPublisher(repository, chunks, catalog);

    private static IndexRevision revision(String id, String model) {
        return new IndexRevision(id, KB, IndexVersion.BODY_V1, IndexRevision.IndexStatus.PUBLISHED,
                model, "embedding", 1024, 2, 4, null, null, null, null);
    }

    private static IndexCandidate candidate() {
        List<SourceRef> sources = List.of(EXISTING, INCOMING);
        ChunkDraft draft = new ChunkDraft(INCOMING.documentId(), 0, List.of(), 1, 1, INCOMING.sourceHash(),
                "正文", "正文");
        return new IndexCandidate(KB, IndexVersion.BODY_V1, "model", "embedding", 1024, sources,
                List.of(draft), List.of(new float[1024]), BASE, SourceSets.hash(sources));
    }

    @BeforeEach
    void prepare() {
        when(repository.lockKnowledgeBase(KB)).thenReturn(true);
        when(repository.findState(KB)).thenReturn(Optional.of(new KbIndexState(KB, CURRENT, IndexVersion.BODY_V1, null)));
        when(repository.findRevision(CURRENT)).thenReturn(Optional.of(revision(CURRENT, "model")));
        when(repository.loadRevisionSourceSet(CURRENT)).thenReturn(List.of(EXISTING, SIBLING));
        when(repository.listDocumentIds(KB)).thenReturn(List.of(EXISTING.documentId(), SIBLING.documentId(), INCOMING.documentId()));
    }

    @Test
    void concurrentAdditionCopiesTheCurrentBaseAndHashesThePublishedSet() {
        ModelDefinition model = mock(ModelDefinition.class);
        when(model.id()).thenReturn("model");
        when(catalog.embeddingForKnowledgeBase(KB)).thenReturn(model);
        when(repository.insertRevision(KB, IndexVersion.BODY_V1, IndexRevision.IndexStatus.DRAFT,
                "model", "embedding", 1024)).thenReturn(NEXT);
        when(repository.copyChunks(CURRENT, NEXT, IndexVersion.BODY_V1, Set.of(INCOMING.documentId()))).thenReturn(4);
        when(chunks.insertIndexed(any())).thenReturn(1);
        when(repository.countChunksForRevision(NEXT)).thenReturn(5);
        when(repository.findRevision(NEXT)).thenReturn(Optional.of(revision(NEXT, "model")));

        PublishedIndex result = publisher.publishIngestion(candidate(), INCOMING);
        assertEquals(3, result.documentCount());
        assertEquals(5, result.chunkCount());
        verify(repository).copyChunks(CURRENT, NEXT, IndexVersion.BODY_V1, Set.of(INCOMING.documentId()));
        verify(repository).publishRevision(NEXT, 3, 5, SourceSets.hash(List.of(EXISTING, SIBLING, INCOMING)));
        verify(repository).supersedeRevision(CURRENT);
        verify(chunks).insertIndexed(any());
    }

    @Test
    void aChangedSourceCannotBeHiddenByAnotherAddition() {
        when(repository.loadRevisionSourceSet(CURRENT)).thenReturn(List.of(
                new SourceRef(EXISTING.documentId(), "changed"), SIBLING));
        assertThrows(IndexingException.class, () -> publisher.publishIngestion(candidate(), INCOMING));
        verifyNoInteractions(chunks, catalog);
    }

    @Test
    void changedModelOrNonAdditiveRevisionMustBeRebuilt() {
        when(repository.findRevision(CURRENT)).thenReturn(Optional.of(revision(CURRENT, "other-model")));
        assertThrows(IndexingException.class, () -> publisher.publishIngestion(candidate(), INCOMING));
        when(repository.findRevision(CURRENT)).thenReturn(Optional.of(revision(CURRENT, "model")));
        when(repository.loadRevisionSourceSet(CURRENT)).thenReturn(List.of(EXISTING));
        assertThrows(IndexingException.class, () -> publisher.publishIngestion(candidate(), INCOMING));
        verifyNoInteractions(chunks, catalog);
    }

    @Test
    void regularPublicationNeverIgnoresAnUnpublishedSibling() {
        assertThrows(IndexingException.class, () -> publisher.publish(candidate()));
        verify(repository, never()).unpublishedIngestionIds(KB);
        verifyNoInteractions(chunks, catalog);
    }
}
