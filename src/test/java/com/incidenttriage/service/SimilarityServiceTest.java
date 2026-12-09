package com.incidenttriage.service;

import com.incidenttriage.domain.SimilarIncident;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.support.LogCapture;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorEntry;
import com.incidenttriage.vector.VectorIndex;
import com.incidenttriage.vector.VectorMatch;
import java.util.List;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class SimilarityServiceTest {

    static final int TOP_K = 3;
    static final double MIN_SCORE = 0.6;

    @Mock VectorIndex vectorIndex;
    @Mock IncidentRepository repository;

    SimilarityService service() {
        return new SimilarityService(vectorIndex, repository, new SimilarityProperties(TOP_K, MIN_SCORE));
    }

    static Incident incident(String text) {
        return new Incident("svc", Severity.HIGH, text, null, null, text);
    }

    static VectorMatch match(Incident i, double score) {
        return new VectorMatch(i.getId(), i.getId(), DocType.INCIDENT, i.getNormalizedText(), score);
    }

    @Test
    void findSimilarExcludesTheIncidentItselfKeepsScoreOrderAndLimitsToTopK() {
        Incident self = incident("pool exhausted");
        Incident a = incident("pool timeout");
        Incident b = incident("pool starvation");
        // We ask for TOP_K + 1 because the index will return the incident itself as best match.
        when(vectorIndex.search(self.getNormalizedText(), DocType.INCIDENT, TOP_K + 1, MIN_SCORE))
                .thenReturn(List.of(match(self, 1.0), match(a, 0.91), match(b, 0.72)));
        when(repository.findAllById(any())).thenReturn(List.of(b, a)); // DB order is arbitrary

        List<SimilarIncident> result = service().findSimilar(self);

        assertThat(result).extracting(s -> s.incident().getId()).containsExactly(a.getId(), b.getId());
        assertThat(result).extracting(SimilarIncident::score).containsExactly(0.91, 0.72);
    }

    @Test
    void findSimilarDropsMatchesWhoseIncidentNoLongerExistsInDatabase() {
        Incident self = incident("x");
        Incident kept = incident("y");
        Incident deleted = incident("z");
        when(vectorIndex.search(any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyDouble()))
                .thenReturn(List.of(match(kept, 0.9), match(deleted, 0.8)));
        when(repository.findAllById(any())).thenReturn(List.of(kept));

        assertThat(service().findSimilar(self)).extracting(s -> s.incident().getId()).containsExactly(kept.getId());
    }

    @Test
    void findSimilarSkipsDatabaseWhenNothingMatches() {
        when(vectorIndex.search(any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyDouble())).thenReturn(List.of());

        assertThat(service().findSimilar(incident("lonely"))).isEmpty();
        verifyNoInteractions(repository);
    }

    @Test
    void findSimilarToLooksUpTheIncidentThenSearches() {
        Incident self = incident("pool exhausted");
        when(repository.findById(self.getId())).thenReturn(Optional.of(self));
        when(vectorIndex.search(any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyDouble())).thenReturn(List.of());

        assertThat(service().findSimilarTo(self.getId())).isEmpty();
    }

    @Test
    void findSimilarToThrowsNotFoundForUnknownIncident() {
        UUID id = UUID.randomUUID();
        when(repository.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service().findSimilarTo(id)).isInstanceOf(IncidentNotFoundException.class);
    }

    @Test
    void indexUpsertsTheNormalizedTextUnderTheIncidentId() {
        Incident i = incident("pool exhausted");

        service().index(i);

        verify(vectorIndex).upsert(new VectorEntry(i.getId(), DocType.INCIDENT, i.getId(), "pool exhausted"));
    }

    @Test
    void logsSimilaritySearchResultCountTopScoreAndLatency() {
        Incident self = incident("pool exhausted");
        Incident a = incident("pool timeout");
        when(vectorIndex.search(any(), any(), org.mockito.ArgumentMatchers.anyInt(),
                org.mockito.ArgumentMatchers.anyDouble())).thenReturn(List.of(match(a, 0.91)));
        when(repository.findAllById(any())).thenReturn(List.of(a));

        try (LogCapture logs = LogCapture.of(SimilarityService.class)) {
            service().findSimilar(self);

            var fields = LogCapture.fields(logs.event("similarity search completed"));
            assertThat(fields).containsEntry("incidentId", self.getId()).containsEntry("results", 1)
                    .containsEntry("topScore", 0.91);
            assertThat((Long) fields.get("latencyMs")).isGreaterThanOrEqualTo(0);
        }
    }

    @Test
    void reindexAllUpsertsEveryIncidentPageByPageAndReturnsTheCount() {
        Incident a = incident("a");
        Incident b = incident("b");
        Incident c = incident("c");
        when(repository.findAll(any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(a, b), PageRequest.of(0, 2), 3))
                .thenReturn(new PageImpl<>(List.of(c), PageRequest.of(1, 2), 3));

        int count = service().reindexAll();

        assertThat(count).isEqualTo(3);
        verify(vectorIndex).upsert(new VectorEntry(a.getId(), DocType.INCIDENT, a.getId(), "a"));
        verify(vectorIndex).upsert(new VectorEntry(b.getId(), DocType.INCIDENT, b.getId(), "b"));
        verify(vectorIndex).upsert(new VectorEntry(c.getId(), DocType.INCIDENT, c.getId(), "c"));
    }
}
