package com.incidenttriage.service;

import com.incidenttriage.domain.SimilarIncident;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.hints.LogHintExtractor;
import com.incidenttriage.hints.LogHints;
import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.normalize.LogNormalizer;
import com.incidenttriage.repository.IncidentRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class IncidentServiceTest {

    @Mock IncidentRepository repository;
    @Mock SimilarityService similarityService;
    @Mock TriageRunService triageRunService;

    IncidentService service;

    @BeforeEach
    void setUp() {
        // LogNormalizer is a pure function, so we use the real one instead of mocking it.
        service = new IncidentService(repository, new LogNormalizer(), similarityService, new LogHintExtractor(),
                new com.incidenttriage.redact.SensitiveDataRedactor(true), triageRunService);
    }

    @Test
    void submitStoresNormalizedTextAndOpensTheIncident() {
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));
        var command = new SubmitIncidentCommand("orders-api", Severity.HIGH, "DB pool exhausted",
                "2024-05-01T12:30:45Z ERROR HikariPool-1 timed out after 30000ms", null);

        SubmissionResult result = service.submit(command);
        Incident saved = result.incident();

        ArgumentCaptor<Incident> captor = ArgumentCaptor.forClass(Incident.class);
        verify(repository).save(captor.capture());
        Incident persisted = captor.getValue();
        assertThat(saved).isSameAs(persisted);
        assertThat(persisted.getId()).isNotNull();
        assertThat(persisted.getStatus()).isEqualTo(IncidentStatus.OPEN);
        assertThat(persisted.getCreatedAt()).isNotNull();
        assertThat(persisted.getLogText()).contains("2024-05-01T12:30:45Z"); // raw text is kept as-is
        assertThat(persisted.getNormalizedText())
                .contains("DB pool exhausted")
                .contains("<TS> ERROR HikariPool-<NUM> timed out after <NUM>ms")
                .doesNotContain("2024-05-01");
    }

    @Test
    void submitFindsSimilarIncidentsBeforeIndexingSoTheNewIncidentCannotMatchItself() {
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));
        Incident past = new Incident("svc", Severity.LOW, "past", null, null, "past");
        var similar = List.of(new SimilarIncident(past, 0.88));
        when(similarityService.findSimilar(any(Incident.class))).thenReturn(similar);

        SubmissionResult result = service.submit(new SubmitIncidentCommand("svc", Severity.LOW, "new", null, null));

        assertThat(result.similar()).isEqualTo(similar);
        assertThat(result.indexed()).isTrue();
        InOrder order = inOrder(similarityService);
        order.verify(similarityService).findSimilar(result.incident());
        order.verify(similarityService).index(result.incident());
    }

    @Test
    void submitStillSucceedsWithNoMatchesWhenTheEmbeddingBackendIsDown() {
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));
        when(similarityService.findSimilar(any(Incident.class))).thenThrow(new IllegalStateException("ollama down"));

        SubmissionResult result = service.submit(new SubmitIncidentCommand("svc", Severity.LOW, "new", null, null));

        assertThat(result.incident().getId()).isNotNull();
        assertThat(result.similar()).isEmpty();
        assertThat(result.indexed()).as("index succeeded even though the search failed").isTrue();
    }

    @Test
    void submitReportsIndexedFalseWhenIndexingFailsSoClientsKnowTheIncidentIsNotSearchable() {
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));
        org.mockito.Mockito.doThrow(new IllegalStateException("ollama down")).when(similarityService)
                .index(any(Incident.class));

        SubmissionResult result = service.submit(new SubmitIncidentCommand("svc", Severity.LOW, "new", null, null));

        assertThat(result.incident().getId()).isNotNull();
        assertThat(result.indexed()).isFalse();
    }

    @Test
    void getReturnsIncidentWhenFound() {
        Incident incident = new Incident("svc", Severity.LOW, "t", null, null, "t");
        when(repository.findById(incident.getId())).thenReturn(Optional.of(incident));

        assertThat(service.get(incident.getId())).isSameAs(incident);
    }

    @Test
    void getThrowsNotFoundForUnknownId() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.get(id))
                .isInstanceOf(IncidentNotFoundException.class)
                .hasMessageContaining(id.toString());
    }

    @Test
    void resolveRecordsRootCauseAndFixAndSaves() {
        Incident incident = new Incident("svc", Severity.LOW, "t", null, null, "t");
        when(repository.findById(incident.getId())).thenReturn(Optional.of(incident));
        when(repository.save(incident)).thenReturn(incident);

        Incident resolved = service.resolve(incident.getId(), "slow query", "added index");

        assertThat(resolved.getStatus()).isEqualTo(IncidentStatus.RESOLVED);
        assertThat(resolved.getRootCause()).isEqualTo("slow query");
        assertThat(resolved.getResolutionFix()).isEqualTo("added index");
        verify(repository).save(incident);
    }

    @Test
    void resolveRejectsAnIncidentThatIsAlreadyResolved() {
        Incident incident = new Incident("svc", Severity.LOW, "t", null, null, "t");
        incident.resolve("first", "first fix");
        when(repository.findById(incident.getId())).thenReturn(Optional.of(incident));

        assertThatThrownBy(() -> service.resolve(incident.getId(), "second", "second fix"))
                .isInstanceOf(IncidentAlreadyResolvedException.class);
        assertThat(incident.getRootCause()).isEqualTo("first");
    }

    @Test
    void resolveThrowsNotFoundForUnknownId() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.resolve(id, "a", "b")).isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void classifyUpdatesServiceAndSeverityOfAnExistingIncident() {
        Incident incident = new Incident(null, null, "t", "log", null, "log");
        when(repository.findById(incident.getId())).thenReturn(Optional.of(incident));
        when(repository.save(incident)).thenReturn(incident);

        Incident result = service.classify(incident.getId(), "orders-api", Severity.HIGH);

        assertThat(result.getService()).isEqualTo("orders-api");
        assertThat(result.getSeverity()).isEqualTo(Severity.HIGH);
        verify(repository).save(incident);
    }

    @Test
    void classifyThrowsNotFoundForUnknownId() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.classify(id, "a", Severity.LOW)).isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void suggestClassificationReadsHintsFromTheLogButOnlyForFieldsThatAreMissing() {
        Incident unclassified = new Incident(null, null, "t", "ERROR service=orders-api failed", null, "x");
        when(repository.findById(unclassified.getId())).thenReturn(Optional.of(unclassified));

        LogHints hints = service.suggestClassification(unclassified.getId());

        assertThat(hints.service().value()).isEqualTo("orders-api");
        assertThat(hints.severity().value()).isEqualTo("HIGH");

        Incident hasService = new Incident("billing", null, "t", "ERROR service=orders-api failed", null, "x");
        when(repository.findById(hasService.getId())).thenReturn(Optional.of(hasService));
        LogHints partial = service.suggestClassification(hasService.getId());
        assertThat(partial.service()).isNull();            // already set: nothing to suggest
        assertThat(partial.severity().value()).isEqualTo("HIGH");
    }

    @Test
    void suggestClassificationThrowsNotFoundForUnknownId() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.suggestClassification(id)).isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void storeSavesAndIndexesButNeverRunsASimilaritySearch() {
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));
        var command = new SubmitIncidentCommand("orders-api", Severity.HIGH, "DB pool exhausted",
                "2024-05-01T12:30:45Z ERROR HikariPool-1 timed out after 30000ms", null);

        StoredIncident stored = service.store(command);

        assertThat(stored.indexed()).isTrue();
        assertThat(stored.incident().getNormalizedText()).contains("<TS> ERROR HikariPool-<NUM>");
        verify(similarityService).index(stored.incident());
        org.mockito.Mockito.verify(similarityService, org.mockito.Mockito.never()).findSimilar(any());
    }

    @Test
    void storeStillSavesTheIncidentWhenIndexingFailsAndSaysItIsNotIndexed() {
        when(repository.save(any(Incident.class))).thenAnswer(inv -> inv.getArgument(0));
        org.mockito.Mockito.doThrow(new IllegalStateException("embedding down")).when(similarityService).index(any());

        StoredIncident stored = service.store(new SubmitIncidentCommand("s", Severity.LOW, "t", null, null));

        assertThat(stored.indexed()).isFalse();
        assertThat(stored.incident().getId()).isNotNull();
    }

    @Test
    void resolutionTextIsRedactedBeforeItIsStored() {
        Incident incident = new Incident("orders", Severity.HIGH, "t", "l", null, "n");
        org.mockito.Mockito.when(repository.findById(incident.getId())).thenReturn(java.util.Optional.of(incident));
        org.mockito.Mockito.when(repository.save(org.mockito.ArgumentMatchers.any(Incident.class)))
                .thenAnswer(i -> i.getArgument(0));

        Incident saved = service.resolve(incident.getId(), "bad password=hunter2 in config", "rotated key AKIAIOSFODNN7EXAMPLE");

        org.assertj.core.api.Assertions.assertThat(saved.getRootCause()).isEqualTo("bad password=<SECRET> in config");
        org.assertj.core.api.Assertions.assertThat(saved.getResolutionFix()).isEqualTo("rotated key <SECRET>");
    }
}
