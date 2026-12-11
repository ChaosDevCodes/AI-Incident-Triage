package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.repository.IncidentRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Groups recent OPEN incidents that are near-duplicates of each other, so twenty alerts for one outage read as one
 * item. Uses the same similarity search as everything else, then connects incidents scoring at or above
 * {@code triage.insights.cluster-threshold} (single-link: A~B and B~C puts all three together).
 */
@Service
public class ClusterService {

    private static final Logger log = LoggerFactory.getLogger(ClusterService.class);

    private final IncidentRepository repository;
    private final SimilarityService similarityService;
    private final InsightsProperties properties;

    public ClusterService(IncidentRepository repository, SimilarityService similarityService,
                          InsightsProperties properties) {
        this.repository = repository;
        this.similarityService = similarityService;
        this.properties = properties;
    }

    public List<IncidentCluster> openClusters() {
        Instant since = Instant.now().minus(Duration.ofHours(properties.clusterWindowHours()));
        List<Incident> open = repository.findByCreatedAtAfterOrderByCreatedAtDesc(
                        since, PageRequest.of(0, properties.clusterMaxIncidents())).stream()
                .filter(i -> i.getStatus() == IncidentStatus.OPEN).toList();
        Map<UUID, Incident> byId = new LinkedHashMap<>();
        open.forEach(i -> byId.put(i.getId(), i));

        Map<UUID, UUID> parent = new HashMap<>();
        byId.keySet().forEach(id -> parent.put(id, id));
        Map<UUID, Double> strongest = new HashMap<>();
        for (Incident incident : open) {
            List<SimilarIncident> similar;
            try {
                similar = similarityService.findSimilar(incident);
            } catch (RuntimeException e) {
                log.warn("Skipping incident {} while clustering: {}", incident.getId(), e.toString());
                continue;
            }
            for (SimilarIncident s : similar) {
                UUID other = s.incident().getId();
                if (s.score() >= properties.clusterThreshold() && byId.containsKey(other)) {
                    UUID a = find(parent, incident.getId());
                    UUID b = find(parent, other);
                    parent.put(a, b);
                    strongest.merge(incident.getId(), s.score(), Math::max);
                    strongest.merge(other, s.score(), Math::max);
                }
            }
        }

        Map<UUID, List<Incident>> groups = new LinkedHashMap<>();
        for (Incident incident : open) {
            groups.computeIfAbsent(find(parent, incident.getId()), k -> new ArrayList<>()).add(incident);
        }
        return groups.values().stream()
                .filter(g -> g.size() >= 2)
                .map(g -> toCluster(g, strongest))
                .sorted(Comparator.comparingInt(IncidentCluster::size).reversed())
                .toList();
    }

    private static IncidentCluster toCluster(List<Incident> group, Map<UUID, Double> strongest) {
        List<IncidentCluster.Member> members = group.stream()
                .sorted(Comparator.comparing(Incident::getCreatedAt))
                .map(i -> new IncidentCluster.Member(i.getId(), i.getTitle(), i.getService(), i.getCreatedAt()))
                .toList();
        double best = group.stream().mapToDouble(i -> strongest.getOrDefault(i.getId(), 0.0)).max().orElse(0.0);
        List<String> services = group.stream().map(Incident::getService).filter(s -> s != null).distinct().sorted().toList();
        return new IncidentCluster(group.size(), best, services, members);
    }

    private static UUID find(Map<UUID, UUID> parent, UUID id) {
        UUID root = id;
        while (!parent.get(root).equals(root)) {
            root = parent.get(root);
        }
        UUID node = id;
        while (!parent.get(node).equals(root)) { // path compression
            UUID next = parent.get(node);
            parent.put(node, root);
            node = next;
        }
        return root;
    }
}
