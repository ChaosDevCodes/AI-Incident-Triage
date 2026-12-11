package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.domain.TriageRun;
import com.incidenttriage.llm.LlmClient;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.TriageRunRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RunbookGapServiceTest {

    @Mock TriageRunRepository runRepository;
    @Mock IncidentRepository incidentRepository;
    @Mock IncidentService incidentService;
    @Mock SimilarityService similarityService;
    @Mock LlmClient llmClient;
    RunbookGapService service;

    @BeforeEach
    void setUp() {
        service = new RunbookGapService(runRepository, incidentRepository, incidentService, similarityService, llmClient);
    }

    private static Incident incident(String title) {
        return new Incident("orders", Severity.HIGH, title, "log", null, title);
    }

    @Test
    void listsIncidentsWhoseLatestTriageHadNoContext() {
        Incident gap = incident("Mystery outage");
        Incident closed = incident("Later answered");
        TriageRun gapRun = new TriageRun(gap.getId(), "orders", "insufficient data", "NONE", true);
        TriageRun oldRun = new TriageRun(closed.getId(), "orders", "insufficient data", "NONE", true);
        TriageRun newerAnswer = new TriageRun(closed.getId(), "orders", "pool", "HIGH", false);
        when(runRepository.findByInsufficientDataTrueOrderByCreatedAtDesc()).thenReturn(List.of(gapRun, oldRun));
        when(incidentRepository.findAllById(org.mockito.ArgumentMatchers.<Iterable<java.util.UUID>>any()))
                .thenReturn(List.of(gap, closed));
        when(runRepository.findFirstByIncidentIdOrderByCreatedAtDesc(gap.getId())).thenReturn(Optional.of(gapRun));
        when(runRepository.findFirstByIncidentIdOrderByCreatedAtDesc(closed.getId())).thenReturn(Optional.of(newerAnswer));

        RunbookGap result = service.gaps();

        assertThat(result.total()).isEqualTo(1);
        assertThat(result.incidents()).singleElement().satisfies(e -> assertThat(e.title()).isEqualTo("Mystery outage"));
        assertThat(result.byService()).singleElement().satisfies(s -> assertThat(s.gaps()).isEqualTo(1));
    }

    @Test
    void draftsFromTheIncidentsOwnResolutionAndSimilarResolvedOnes() {
        Incident current = incident("Pool exhausted");
        current.resolve("slow query held connections", "added statement timeout");
        Incident similar = incident("Pool exhausted again");
        similar.resolve("report job leaked connections", "moved report to replica");
        Incident openSimilar = incident("Still open");
        when(incidentService.get(current.getId())).thenReturn(current);
        when(similarityService.findSimilar(current))
                .thenReturn(List.of(new SimilarIncident(similar, 0.9), new SimilarIncident(openSimilar, 0.88)));
        when(llmClient.complete(anyString(), contains("slow query held connections"))).thenReturn("  # Pool exhausted\n## Symptoms  ");

        RunbookDraft draft = service.draft(current.getId());

        assertThat(draft.markdown()).startsWith("# Pool exhausted");
        assertThat(draft.basedOnIncidents()).containsExactly(current.getId(), similar.getId());
    }

    @Test
    void refusesToDraftWhenNothingIsResolved() {
        Incident current = incident("Brand new");
        when(incidentService.get(current.getId())).thenReturn(current);
        when(similarityService.findSimilar(current)).thenReturn(List.of());

        assertThatThrownBy(() -> service.draft(current.getId())).isInstanceOf(InvalidRunbookException.class);
        verifyNoInteractions(llmClient);
    }

    @Test
    void anEmptyModelReplyIsAnError() {
        Incident current = incident("x");
        current.resolve("cause", "fix");
        when(incidentService.get(current.getId())).thenReturn(current);
        when(similarityService.findSimilar(current)).thenReturn(List.of());
        when(llmClient.complete(anyString(), anyString())).thenReturn("   ");

        assertThatThrownBy(() -> service.draft(current.getId())).isInstanceOf(LlmOutputException.class);
    }
}
