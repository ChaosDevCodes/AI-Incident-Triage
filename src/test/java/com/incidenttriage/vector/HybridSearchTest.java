package com.incidenttriage.vector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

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
class HybridSearchTest {

    @Mock VectorStore vectorStore;
    @Mock KeywordSearch keywordSearch;

    final HybridProperties props = new HybridProperties(true, 10, 0.05, 60);

    SpringAiVectorIndex index() {
        return new SpringAiVectorIndex(vectorStore, keywordSearch, props);
    }

    private static Document doc(UUID id, DocType type, double score) {
        return Document.builder().id(id.toString()).text("text " + id)
                .metadata(Map.of("type", type.name(), "refId", UUID.randomUUID().toString())).score(score).build();
    }

    @Test
    void keywordMatchPromotesAnIncidentOverAHigherCosineOne() {
        UUID semantic = UUID.randomUUID();
        UUID exact = UUID.randomUUID();
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(doc(semantic, DocType.INCIDENT, 0.80), doc(exact, DocType.INCIDENT, 0.75)));
        when(keywordSearch.search(any(), eq(DocType.INCIDENT), anyInt())).thenReturn(List.of(exact));

        List<VectorMatch> result = index().search("ORA-00054", DocType.INCIDENT, 2, 0.68);

        assertThat(result).extracting(VectorMatch::id).containsExactly(exact, semantic);
        assertThat(result.get(0).score()).isEqualTo(0.75); // scores stay cosine similarities
    }

    @Test
    void anIncidentJustBelowTheThresholdIsRescuedOnlyIfItMatchesKeywords() {
        UUID rescued = UUID.randomUUID();
        UUID dropped = UUID.randomUUID();
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(doc(rescued, DocType.INCIDENT, 0.65), doc(dropped, DocType.INCIDENT, 0.64)));
        when(keywordSearch.search(any(), eq(DocType.INCIDENT), anyInt())).thenReturn(List.of(rescued));

        List<VectorMatch> result = index().search("q", DocType.INCIDENT, 5, 0.68);

        assertThat(result).extracting(VectorMatch::id).containsExactly(rescued);
    }

    @Test
    void theVectorSideIsAskedWithTheLoweredThresholdForIncidentsButNotForRunbooks() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        when(keywordSearch.search(any(), any(), anyInt())).thenReturn(List.of());

        index().search("q", DocType.INCIDENT, 3, 0.68);
        index().search("q", DocType.RUNBOOK_CHUNK, 3, 0.70);

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore, org.mockito.Mockito.times(2)).similaritySearch(captor.capture());
        assertThat(captor.getAllValues().get(0).getSimilarityThreshold()).isEqualTo(0.68 - 0.05);
        assertThat(captor.getAllValues().get(1).getSimilarityThreshold()).isEqualTo(0.70);
    }

    @Test
    void aKeywordFailureFallsBackToPlainVectorResults() {
        UUID ok = UUID.randomUUID();
        UUID nearMiss = UUID.randomUUID();
        when(vectorStore.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(doc(ok, DocType.INCIDENT, 0.80), doc(nearMiss, DocType.INCIDENT, 0.66)));
        when(keywordSearch.search(any(), any(), anyInt())).thenThrow(new DataRetrievalFailureException("no tsv"));

        assertThat(index().search("q", DocType.INCIDENT, 5, 0.68)).extracting(VectorMatch::id).containsExactly(ok);
    }

    @Test
    void disabledHybridIsPlainVectorSearch() {
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        var off = new SpringAiVectorIndex(vectorStore, keywordSearch, new HybridProperties(false, 10, 0.05, 60));

        off.search("q", DocType.INCIDENT, 3, 0.68);

        org.mockito.Mockito.verifyNoInteractions(keywordSearch);
    }
}
