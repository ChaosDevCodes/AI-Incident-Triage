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
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

@Service
public class SimilarityService {

    private static final Logger log = LoggerFactory.getLogger(SimilarityService.class);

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
        long start = System.nanoTime();
        List<SimilarIncident> result = search(incident);
        // Only ids, counts, scores and timing are logged: never incident text (it may contain secrets).
        log.atInfo().setMessage("similarity search completed")
                .addKeyValue("incidentId", incident.getId())
                .addKeyValue("results", result.size())
                .addKeyValue("topScore", result.isEmpty() ? 0.0 : result.get(0).score())
                .addKeyValue("latencyMs", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start))
                .log();
        return result;
    }

    private List<SimilarIncident> search(Incident incident) {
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

    /**
     * Re-embeds every incident, 100 at a time. Upserts are idempotent (same id overwrites), so it is safe to run
     * repeatedly. Repairs the gap left when submit stored an incident while the embedding backend was down.
     */
    public int reindexAll() {
        int count = 0;
        Pageable page = PageRequest.of(0, 100, Sort.by("createdAt"));
        Page<Incident> batch;
        do {
            batch = repository.findAll(page);
            for (Incident incident : batch) {
                index(incident);
                count++;
            }
            page = batch.nextPageable();
        } while (batch.hasNext());
        return count;
    }
}
