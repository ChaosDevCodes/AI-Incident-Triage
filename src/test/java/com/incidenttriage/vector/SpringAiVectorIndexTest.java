package com.incidenttriage.vector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.incidenttriage.llm.LlmUnavailableException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.dao.DataRetrievalFailureException;

@ExtendWith(MockitoExtension.class)
class SpringAiVectorIndexTest {

    @Mock VectorStore vectorStore;

    SpringAiVectorIndex index() {
        return new SpringAiVectorIndex(vectorStore);
    }

    @Test
    @SuppressWarnings("unchecked")
    void upsertStoresADocumentWithIdTextAndTypeAndRefIdMetadata() {
        UUID id = UUID.randomUUID();
        UUID refId = UUID.randomUUID();

        index().upsert(new VectorEntry(id, DocType.RUNBOOK_CHUNK, refId, "restart the pool"));

        ArgumentCaptor<List<Document>> captor = ArgumentCaptor.forClass(List.class);
        verify(vectorStore).add(captor.capture());
        Document doc = captor.getValue().get(0);
        assertThat(doc.getId()).isEqualTo(id.toString());
        assertThat(doc.getText()).isEqualTo("restart the pool");
        assertThat(doc.getMetadata()).containsEntry("type", "RUNBOOK_CHUNK").containsEntry("refId", refId.toString());
    }

    @Test
    void searchAsksForTheTypeTopKAndThresholdAndMapsDocumentsToMatches() {
        UUID id = UUID.randomUUID();
        UUID refId = UUID.randomUUID();
        Document hit = Document.builder().id(id.toString()).text("pool exhausted")
                .metadata(Map.of("type", "INCIDENT", "refId", refId.toString())).score(0.87).build();
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(hit));

        List<VectorMatch> matches = index().search("pool problem", DocType.INCIDENT, 4, 0.6);

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        SearchRequest request = captor.getValue();
        assertThat(request.getQuery()).isEqualTo("pool problem");
        assertThat(request.getTopK()).isEqualTo(4);
        assertThat(request.getSimilarityThreshold()).isEqualTo(0.6);
        assertThat(request.getFilterExpression()).isNotNull();
        assertThat(matches).singleElement().satisfies(m -> {
            assertThat(m.id()).isEqualTo(id);
            assertThat(m.refId()).isEqualTo(refId);
            assertThat(m.type()).isEqualTo(DocType.INCIDENT);
            assertThat(m.content()).isEqualTo("pool exhausted");
            assertThat(m.score()).isEqualTo(0.87);
        });
    }

    @Test
    void embeddingFailuresDuringSearchBecomeLlmUnavailable() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenThrow(new IllegalStateException("connection refused"));

        assertThatThrownBy(() -> index().search("q", DocType.INCIDENT, 3, 0.5))
                .isInstanceOf(LlmUnavailableException.class).hasMessageContaining("embedding");
    }

    @Test
    void embeddingFailuresDuringUpsertBecomeLlmUnavailable() {
        org.mockito.Mockito.doThrow(new IllegalStateException("connection refused")).when(vectorStore).add(any());

        assertThatThrownBy(() -> index().upsert(new VectorEntry(UUID.randomUUID(), DocType.INCIDENT, UUID.randomUUID(), "x")))
                .isInstanceOf(LlmUnavailableException.class);
    }

    @Test
    void databaseErrorsAreNotReportedAsAnAiOutage() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenThrow(new DataRetrievalFailureException("db is sad"));

        assertThatThrownBy(() -> index().search("q", DocType.INCIDENT, 3, 0.5))
                .isInstanceOf(DataRetrievalFailureException.class);
    }
}
