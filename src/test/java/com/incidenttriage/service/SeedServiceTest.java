package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Runbook;
import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.seed.SeedData;
import com.incidenttriage.seed.SeedDataLoader;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorIndex;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SeedServiceTest {

    @Mock IncidentService incidentService;
    @Mock RunbookService runbookService;
    @Mock IncidentRepository incidentRepository;
    @Mock RunbookRepository runbookRepository;
    @Mock VectorIndex vectorIndex;

    final SeedDataLoader loader = new SeedDataLoader(new ObjectMapper());
    SeedData data;
    SeedService service;

    @BeforeEach
    void setUp() {
        data = loader.load();
        service = new SeedService(loader, incidentService, runbookService, incidentRepository, runbookRepository, vectorIndex);
    }

    private void incidentsAreStoredAndIndexed(boolean indexed) {
        when(incidentService.submit(any())).thenAnswer(inv -> {
            SubmitIncidentCommand c = inv.getArgument(0);
            return new SubmissionResult(new Incident(c.service(), c.severity(), c.title(), c.logText(),
                    c.stackTrace(), "n"), List.of(), indexed);
        });
    }

    private void runbooksAreUploaded() {
        when(runbookService.upload(anyString(), anyString()))
                .thenAnswer(inv -> new RunbookUploadResult(new Runbook("t", inv.getArgument(0)), 2));
    }

    @Test
    void seedsAllIncidentsResolvesTheResolvedOnesAndUploadsRunbooksWhenTheDatabaseIsEmpty() {
        when(incidentRepository.count()).thenReturn(0L);
        when(runbookRepository.count()).thenReturn(0L);
        incidentsAreStoredAndIndexed(true);
        runbooksAreUploaded();

        SeedResult result = service.seed(false);

        long expectedResolved = data.incidents().stream().filter(i -> i.resolved()).count();
        assertThat(result.seeded()).isTrue();
        assertThat(result.incidents()).isEqualTo(30);
        assertThat(result.resolved()).isEqualTo((int) expectedResolved);
        assertThat(result.runbooks()).isEqualTo(3);
        verify(incidentService, times(30)).submit(any());
        verify(incidentService, times((int) expectedResolved)).resolve(any(), anyString(), anyString());
        verify(runbookService, times(3)).upload(anyString(), anyString());
    }

    @Test
    void doesNothingWhenDataAlreadyExistsAndForceIsFalse() {
        when(incidentRepository.count()).thenReturn(5L);

        SeedResult result = service.seed(false);

        assertThat(result.seeded()).isFalse();
        assertThat(result.message()).contains("force=true");
        verifyNoInteractions(incidentService, runbookService, vectorIndex);
    }

    @Test
    void forceSeedsEvenWhenDataExists() {
        incidentsAreStoredAndIndexed(true);
        runbooksAreUploaded();

        SeedResult result = service.seed(true);

        assertThat(result.seeded()).isTrue();
        verify(incidentRepository, never()).count();
        verify(incidentService, times(30)).submit(any());
    }

    @Test
    void abortsBeforeWritingAnythingWhenTheEmbeddingBackendIsDown() {
        when(incidentRepository.count()).thenReturn(0L);
        when(runbookRepository.count()).thenReturn(0L);
        when(vectorIndex.search(anyString(), eq(DocType.INCIDENT), anyInt(), anyDouble()))
                .thenThrow(new IllegalStateException("connection refused"));

        assertThatThrownBy(() -> service.seed(false)).isInstanceOf(LlmUnavailableException.class);
        verifyNoInteractions(incidentService, runbookService);
    }

    @Test
    void abortsWithAClearErrorIfAnIncidentCouldNotBeIndexed() {
        when(incidentRepository.count()).thenReturn(0L);
        when(runbookRepository.count()).thenReturn(0L);
        incidentsAreStoredAndIndexed(false);

        assertThatThrownBy(() -> service.seed(false))
                .isInstanceOf(LlmUnavailableException.class).hasMessageContaining("reindex");
    }
}
