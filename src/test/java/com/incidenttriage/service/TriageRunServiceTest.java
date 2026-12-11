package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.domain.TriageRun;
import com.incidenttriage.domain.TriageVerdict;
import com.incidenttriage.llm.Confidence;
import com.incidenttriage.llm.TriageResult;
import com.incidenttriage.repository.TriageRunRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TriageRunServiceTest {

    @Mock TriageRunRepository repository;
    TriageRunService service;

    @BeforeEach
    void setUp() {
        service = new TriageRunService(repository);
    }

    private static TriageRun run(String service, String cause, TriageVerdict verdict) {
        TriageRun r = new TriageRun(UUID.randomUUID(), service, cause, "HIGH", false);
        if (verdict != null) {
            r.rate(verdict, null);
        }
        return r;
    }

    @Test
    void recordsAnAnswerAndFlagsInsufficientData() {
        Incident incident = new Incident("orders", Severity.HIGH, "t", "l", null, "n");
        when(repository.save(any(TriageRun.class))).thenAnswer(i -> i.getArgument(0));

        TriageRun answered = service.record(incident,
                new TriageResult("pool exhausted", List.of("raise pool"), Confidence.HIGH, List.of()));
        TriageRun refused = service.record(incident, TriageResult.insufficientData());

        assertThat(answered.isInsufficientData()).isFalse();
        assertThat(answered.getService()).isEqualTo("orders");
        assertThat(refused.isInsufficientData()).isTrue();
    }

    @Test
    void ratingAnUntriagedIncidentIsRejected() {
        UUID id = UUID.randomUUID();
        when(repository.findFirstByIncidentIdOrderByCreatedAtDesc(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.rateLatest(id, TriageVerdict.CORRECT, null))
                .isInstanceOf(TriageRunNotFoundException.class);
    }

    @Test
    void ratingStoresTheVerdictAndTrimsTheComment() {
        TriageRun latest = run("orders", "pool", null);
        when(repository.findFirstByIncidentIdOrderByCreatedAtDesc(latest.getIncidentId())).thenReturn(Optional.of(latest));
        when(repository.save(latest)).thenReturn(latest);

        service.rateLatest(latest.getIncidentId(), TriageVerdict.PARTIAL, "  half right ");

        assertThat(latest.getVerdict()).isEqualTo(TriageVerdict.PARTIAL);
        assertThat(latest.getFeedbackComment()).isEqualTo("half right");
        assertThat(latest.getFeedbackAt()).isNotNull();
    }

    @Test
    void resolutionStoresOverlapUnlessTheAnswerWasInsufficientData() {
        Incident resolved = new Incident("orders", Severity.HIGH, "t", "l", null, "n");
        resolved.resolve("connection pool exhausted", "raise pool");
        TriageRun answered = run("orders", "connection pool exhausted", null);
        when(repository.findFirstByIncidentIdOrderByCreatedAtDesc(resolved.getId())).thenReturn(Optional.of(answered));

        service.compareWithResolution(resolved);

        assertThat(answered.getRootCauseOverlap()).isEqualTo(1.0);

        TriageRun refused = new TriageRun(resolved.getId(), "orders", TriageResult.INSUFFICIENT_DATA, "NONE", true);
        when(repository.findFirstByIncidentIdOrderByCreatedAtDesc(resolved.getId())).thenReturn(Optional.of(refused));
        service.compareWithResolution(resolved);
        assertThat(refused.getRootCauseOverlap()).isNull();
        verify(repository, org.mockito.Mockito.times(1)).save(any());
    }

    @Test
    void statsCountVerdictsAccuracyAndPerServiceBreakdown() {
        TriageRun overlap = run("orders", "x", TriageVerdict.CORRECT);
        overlap.recordOverlap(0.5);
        TriageRun refused = new TriageRun(UUID.randomUUID(), "orders", "insufficient data", "NONE", true);
        when(repository.findAll()).thenReturn(List.of(
                overlap, run("orders", "x", TriageVerdict.PARTIAL), run("billing", "x", TriageVerdict.INCORRECT),
                run(null, "x", null), refused));

        TriageStats stats = service.stats();

        assertThat(stats.totalRuns()).isEqualTo(5);
        assertThat(stats.insufficientData()).isEqualTo(1);
        assertThat(stats.insufficientDataRate()).isCloseTo(0.2, within(1e-9));
        assertThat(stats.rated()).isEqualTo(3);
        assertThat(stats.correct()).isEqualTo(1);
        assertThat(stats.partial()).isEqualTo(1);
        assertThat(stats.incorrect()).isEqualTo(1);
        assertThat(stats.accuracy()).isCloseTo(0.5, within(1e-9)); // (1 + 0.5 + 0) / 3
        assertThat(stats.comparedWithResolution()).isEqualTo(1);
        assertThat(stats.averageOverlap()).isEqualTo(0.5);
        assertThat(stats.byService()).extracting(TriageStats.ServiceStats::service)
                .containsExactly("orders", "(unclassified)", "billing");
        assertThat(stats.byService().get(0).accuracy()).isCloseTo(0.75, within(1e-9));
    }

    @Test
    void statsAreEmptyButValidWithNoRuns() {
        when(repository.findAll()).thenReturn(List.of());

        TriageStats stats = service.stats();

        assertThat(stats.totalRuns()).isZero();
        assertThat(stats.accuracy()).isNull();
        assertThat(stats.byService()).isEmpty();
        verify(repository, never()).save(any());
    }
}
