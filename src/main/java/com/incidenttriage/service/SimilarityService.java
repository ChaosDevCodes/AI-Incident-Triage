package com.incidenttriage.service;

import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.domain.Incident;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorEntry;
import com.incidenttriage.vector.VectorIndex;
import com.incidenttriage.vector.VectorMatch;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

@Service
public class SimilarityService {

    private final VectorIndex vectorIndex;
    private final IncidentRepository repository;
    private final SimilarityProperties properties;

    public SimilarityService(VectorIndex vectorIndex, IncidentRepository repository,
                             SimilarityProperties properties) {
        this.vectorIndex = vectorIndex;
        this.repository = repository;
        this.properties = properties;
    }

    /** Past incidents most similar to {@code incident}, best first, never including the incident itself. */
    public List<SimilarIncident> findSimilar(Incident incident) {
        // Ask for one extra hit: if the incident is already indexed it will match itself with score 1.0.
        List<VectorMatch> matches = vectorIndex.search(
                incident.getNormalizedText(), DocType.INCIDENT, properties.topK() + 1, properties.minScore());
        List<VectorMatch> others = matches.stream()
                .filter(m -> !m.refId().equals(incident.getId()))
                .limit(properties.topK())
                .toList();
        if (others.isEmpty()) {
            return List.of();
        }
        Map<UUID, Incident> byId = repository.findAllById(others.stream().map(VectorMatch::refId).toList())
                .stream().collect(Collectors.toMap(Incident::getId, Function.identity()));
        // The vector index and the DB can drift (e.g. a row deleted); skip hits with no DB row.
        return others.stream()
                .filter(m -> byId.containsKey(m.refId()))
                .map(m -> new SimilarIncident(byId.get(m.refId()), m.score()))
                .toList();
    }

    public List<SimilarIncident> findSimilarTo(UUID incidentId) {
        Incident incident = repository.findById(incidentId)
                .orElseThrow(() -> new IncidentNotFoundException(incidentId));
        return findSimilar(incident);
    }

    /** Embeds the incident's normalized text and stores it so future incidents can find it. */
    public void index(Incident incident) {
        vectorIndex.upsert(new VectorEntry(
                incident.getId(), DocType.INCIDENT, incident.getId(), incident.getNormalizedText()));
    }
}
