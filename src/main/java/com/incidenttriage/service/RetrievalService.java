package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.RetrievalResult;
import com.incidenttriage.domain.Runbook;
import com.incidenttriage.domain.RunbookHit;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorIndex;
import com.incidenttriage.vector.VectorMatch;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** The "R" in RAG: gathers similar past incidents and relevant runbook excerpts for one incident. */
@Service
public class RetrievalService {

    private final SimilarityService similarityService;
    private final VectorIndex vectorIndex;
    private final RunbookRepository runbookRepository;
    private final RetrievalProperties properties;

    public RetrievalService(SimilarityService similarityService, VectorIndex vectorIndex,
                            RunbookRepository runbookRepository, RetrievalProperties properties) {
        this.similarityService = similarityService;
        this.vectorIndex = vectorIndex;
        this.runbookRepository = runbookRepository;
        this.properties = properties;
    }

    public RetrievalResult retrieve(Incident incident) {
        List<SimilarIncident> incidents = similarityService.findSimilar(incident);
        List<VectorMatch> chunks = vectorIndex.search(incident.getNormalizedText(), DocType.RUNBOOK_CHUNK,
                properties.runbookTopK(), properties.runbookMinScore());
        if (chunks.isEmpty()) {
            return new RetrievalResult(incidents, List.of());
        }
        Map<UUID, Runbook> runbooks = runbookRepository
                .findAllById(chunks.stream().map(VectorMatch::refId).distinct().toList())
                .stream().collect(Collectors.toMap(Runbook::getId, Function.identity()));
        List<RunbookHit> hits = chunks.stream()
                .filter(c -> runbooks.containsKey(c.refId()))
                .map(c -> new RunbookHit(c.refId(), runbooks.get(c.refId()).getTitle(), c.content(), c.score()))
                .toList();
        return new RetrievalResult(incidents, hits);
    }
}
