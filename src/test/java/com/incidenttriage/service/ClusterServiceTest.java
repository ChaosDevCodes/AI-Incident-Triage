package com.incidenttriage.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.repository.IncidentRepository;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;

@ExtendWith(MockitoExtension.class)
class ClusterServiceTest {

    @Mock IncidentRepository repository;
    @Mock SimilarityService similarityService;
    ClusterService service;

    @BeforeEach
    void setUp() {
        service = new ClusterService(repository, similarityService, new InsightsProperties(0.85, 24, 100));
    }

    private static Incident incident(String service, String title) {
        return new Incident(service, Severity.HIGH, title, "log", null, title);
    }

    private void known(List<Incident> all) {
        when(repository.findByCreatedAtAfterOrderByCreatedAtDesc(any(), any(Pageable.class))).thenReturn(all);
        lenient().when(similarityService.findSimilar(any())).thenReturn(List.of());
    }

    @Test
    void groupsNearDuplicatesIntoOneClusterAndLeavesUnrelatedOnesOut() {
        Incident a = incident("orders", "Pool exhausted on orders");
        Incident b = incident("orders", "Pool exhausted on orders again");
        Incident c = incident("billing", "Pool exhausted for billing");
        Incident unrelated = incident("search", "Index corrupted");
        known(List.of(a, b, c, unrelated));
        when(similarityService.findSimilar(a)).thenReturn(List.of(new SimilarIncident(b, 0.93)));
        when(similarityService.findSimilar(b)).thenReturn(List.of(new SimilarIncident(a, 0.93), new SimilarIncident(c, 0.88)));

        List<IncidentCluster> clusters = service.openClusters();

        assertThat(clusters).singleElement().satisfies(cluster -> {
            assertThat(cluster.size()).isEqualTo(3); // single link: a~b and b~c
            assertThat(cluster.strongestLink()).isEqualTo(0.93);
            assertThat(cluster.services()).containsExactly("billing", "orders");
            assertThat(cluster.members()).extracting(IncidentCluster.Member::incidentId)
                    .contains(a.getId(), b.getId(), c.getId()).doesNotContain(unrelated.getId());
        });
    }

    @Test
    void similarityBelowTheThresholdDoesNotCluster() {
        Incident a = incident("orders", "x");
        Incident b = incident("orders", "y");
        known(List.of(a, b));
        when(similarityService.findSimilar(a)).thenReturn(List.of(new SimilarIncident(b, 0.80)));

        assertThat(service.openClusters()).isEmpty();
    }

    @Test
    void resolvedAndOutOfSetIncidentsAreIgnored() {
        Incident open = incident("orders", "x");
        Incident resolved = incident("orders", "y");
        resolved.resolve("cause", "fix");
        Incident outside = incident("orders", "z");
        known(List.of(open, resolved));
        when(similarityService.findSimilar(open))
                .thenReturn(List.of(new SimilarIncident(resolved, 0.95), new SimilarIncident(outside, 0.95)));

        assertThat(service.openClusters()).isEmpty();
    }

    @Test
    void aFailingSimilaritySearchSkipsThatIncidentOnly() {
        Incident a = incident("orders", "x");
        Incident b = incident("orders", "y");
        known(List.of(a, b));
        when(similarityService.findSimilar(a)).thenThrow(new IllegalStateException("embedding down"));
        when(similarityService.findSimilar(b)).thenReturn(List.of(new SimilarIncident(a, 0.9)));

        assertThat(service.openClusters()).singleElement().satisfies(c -> assertThat(c.size()).isEqualTo(2));
    }
}
