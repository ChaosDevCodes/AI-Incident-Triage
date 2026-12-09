package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.RetrievalResult;
import com.incidenttriage.domain.Runbook;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.support.LogCapture;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorIndex;
import com.incidenttriage.vector.VectorMatch;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RetrievalServiceTest {

    @Mock SimilarityService similarityService;
    @Mock VectorIndex vectorIndex;
    @Mock RunbookRepository runbookRepository;

    RetrievalService service() {
        return new RetrievalService(similarityService, vectorIndex, runbookRepository, new RetrievalProperties(3, 0.55));
    }

    static Incident incident() {
        return new Incident("svc", Severity.HIGH, "t", null, null, "pool exhausted");
    }

    @Test
    void combinesSimilarIncidentsAndRunbookChunksWithRunbookTitles() {
        Incident current = incident();
        Incident past = incident();
        past.resolve("cause", "fix");
        Runbook runbook = new Runbook("Pool exhaustion", "pool.md");
        when(similarityService.findSimilar(current)).thenReturn(List.of(new SimilarIncident(past, 0.9)));
        when(vectorIndex.search("pool exhausted", DocType.RUNBOOK_CHUNK, 3, 0.55)).thenReturn(List.of(
                new VectorMatch(UUID.randomUUID(), runbook.getId(), DocType.RUNBOOK_CHUNK, "## Mitigation\nrestart", 0.8)));
        when(runbookRepository.findAllById(any())).thenReturn(List.of(runbook));

        RetrievalResult result = service().retrieve(current);

        assertThat(result.incidents()).hasSize(1);
        assertThat(result.runbookHits()).singleElement().satisfies(h -> {
            assertThat(h.runbookId()).isEqualTo(runbook.getId());
            assertThat(h.title()).isEqualTo("Pool exhaustion");
            assertThat(h.text()).contains("restart");
            assertThat(h.score()).isEqualTo(0.8);
        });
        assertThat(result.hasUsefulContext()).isTrue();
    }

    @Test
    void dropsRunbookChunksWhoseRunbookRowIsGone() {
        Incident current = incident();
        when(similarityService.findSimilar(current)).thenReturn(List.of());
        when(vectorIndex.search(any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyDouble()))
                .thenReturn(List.of(new VectorMatch(UUID.randomUUID(), UUID.randomUUID(),
                        DocType.RUNBOOK_CHUNK, "orphan", 0.9)));
        when(runbookRepository.findAllById(any())).thenReturn(List.of());

        RetrievalResult result = service().retrieve(current);

        assertThat(result.runbookHits()).isEmpty();
        assertThat(result.hasUsefulContext()).isFalse();
    }

    @Test
    void onlyUnresolvedSimilarIncidentsIsNotUsefulContext() {
        Incident current = incident();
        when(similarityService.findSimilar(current)).thenReturn(List.of(new SimilarIncident(incident(), 0.95)));
        when(vectorIndex.search(any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyDouble()))
                .thenReturn(List.of());

        assertThat(service().retrieve(current).hasUsefulContext()).isFalse();
    }

    @Test
    void logsRunbookRetrievalCountsTopScoreAndLatency() {
        Incident current = incident();
        Runbook runbook = new Runbook("Pool exhaustion", "pool.md");
        when(similarityService.findSimilar(current)).thenReturn(List.of());
        when(vectorIndex.search("pool exhausted", DocType.RUNBOOK_CHUNK, 3, 0.55)).thenReturn(List.of(
                new VectorMatch(UUID.randomUUID(), runbook.getId(), DocType.RUNBOOK_CHUNK, "x", 0.81)));
        when(runbookRepository.findAllById(any())).thenReturn(List.of(runbook));

        try (LogCapture logs = LogCapture.of(RetrievalService.class)) {
            service().retrieve(current);

            var fields = LogCapture.fields(logs.event("retrieval completed"));
            assertThat(fields).containsEntry("incidentId", current.getId()).containsEntry("runbookHits", 1)
                    .containsEntry("topRunbookScore", 0.81);
            assertThat((Long) fields.get("latencyMs")).isGreaterThanOrEqualTo(0);
        }
    }
}
