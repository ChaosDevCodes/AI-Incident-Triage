package com.incidenttriage.service;

import com.incidenttriage.llm.LlmUnavailableException;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.seed.SeedData;
import com.incidenttriage.seed.SeedDataLoader;
import com.incidenttriage.seed.SeedIncident;
import com.incidenttriage.seed.SeedRunbook;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorIndex;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Loads the synthetic demo data (30 incidents, 3 runbooks) through the normal services, so it is really embedded. */
@Service
public class SeedService {

    private static final Logger log = LoggerFactory.getLogger(SeedService.class);

    private final SeedDataLoader loader;
    private final IncidentService incidentService;
    private final RunbookService runbookService;
    private final IncidentRepository incidentRepository;
    private final RunbookRepository runbookRepository;
    private final VectorIndex vectorIndex;

    public SeedService(SeedDataLoader loader, IncidentService incidentService, RunbookService runbookService,
                       IncidentRepository incidentRepository, RunbookRepository runbookRepository,
                       VectorIndex vectorIndex) {
        this.loader = loader;
        this.incidentService = incidentService;
        this.runbookService = runbookService;
        this.incidentRepository = incidentRepository;
        this.runbookRepository = runbookRepository;
        this.vectorIndex = vectorIndex;
    }

    /**
     * Seeds only into an empty database unless {@code force} is set, so running it twice does not duplicate data.
     * Not transactional: embedding 30+ texts is slow, and each item is stored independently.
     */
    public SeedResult seed(boolean force) {
        if (!force && !(incidentRepository.count() == 0 && runbookRepository.count() == 0)) {
            return new SeedResult(false, 0, 0, 0, "Database already contains data; call with force=true to seed anyway");
        }
        requireEmbeddingBackend();

        SeedData data = loader.load();
        int resolved = 0;
        for (SeedIncident seed : data.incidents()) {
            SubmissionResult submitted = incidentService.submit(new SubmitIncidentCommand(
                    seed.service(), seed.severity(), seed.title(), seed.logText(), seed.stackTrace()));
            if (!submitted.indexed()) {
                // Submit tolerates a dead embedding backend; for seeding that would silently produce a useless demo.
                throw new LlmUnavailableException("Embedding failed while seeding. Fix the embedding backend, then "
                        + "call POST /api/admin/reindex to index what was stored", null);
            }
            if (seed.resolved()) {
                incidentService.resolve(submitted.incident().getId(), seed.rootCause(), seed.fix());
                resolved++;
            }
        }
        for (SeedRunbook runbook : data.runbooks()) {
            runbookService.upload(runbook.filename(), runbook.content());
        }
        log.atInfo().setMessage("seed completed").addKeyValue("incidents", data.incidents().size())
                .addKeyValue("resolved", resolved).addKeyValue("runbooks", data.runbooks().size()).log();
        return new SeedResult(true, data.incidents().size(), resolved, data.runbooks().size(), "Seeded demo data");
    }

    /** Pre-flight: one tiny embedding call, so we fail before writing anything if Ollama is not reachable. */
    private void requireEmbeddingBackend() {
        try {
            vectorIndex.search("seed preflight check", DocType.INCIDENT, 1, 0.99);
        } catch (RuntimeException e) {
            throw new LlmUnavailableException(
                    "The embedding model is unavailable; start Ollama and pull the models before seeding", e);
        }
    }
}
