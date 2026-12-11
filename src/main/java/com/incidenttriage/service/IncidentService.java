package com.incidenttriage.service;

import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.hints.LogHintExtractor;
import com.incidenttriage.hints.LogHints;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.normalize.LogNormalizer;
import com.incidenttriage.redact.SensitiveDataRedactor;
import com.incidenttriage.repository.IncidentRepository;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class IncidentService {

    private static final Logger log = LoggerFactory.getLogger(IncidentService.class);

    private final IncidentRepository repository;
    private final LogNormalizer normalizer;
    private final SimilarityService similarityService;

    private final LogHintExtractor hintExtractor;
    private final SensitiveDataRedactor redactor;
    private final TriageRunService triageRunService;

    public IncidentService(IncidentRepository repository, LogNormalizer normalizer,
                           SimilarityService similarityService, LogHintExtractor hintExtractor,
                           SensitiveDataRedactor redactor, TriageRunService triageRunService) {
        this.redactor = redactor;
        this.triageRunService = triageRunService;
        this.repository = repository;
        this.normalizer = normalizer;
        this.similarityService = similarityService;
        this.hintExtractor = hintExtractor;
    }

    /**
     * Saves the incident, then looks for similar past incidents, then indexes it.
     * Deliberately NOT one big transaction: embedding is a slow network call and must not hold a DB connection.
     * Recording an incident must work even if the AI side is down, so embedding failures are logged
     * and the incident is returned with no matches (a reindex job would repair the gap; see interview notes).
     */
    public SubmissionResult submit(SubmitIncidentCommand command) {
        Incident saved = save(command);
        // Search BEFORE indexing so the new incident can never be returned as similar to itself.
        List<SimilarIncident> similar = List.of();
        try {
            similar = similarityService.findSimilar(saved);
        } catch (RuntimeException e) {
            log.warn("Similarity search failed for incident {}: {}", saved.getId(), e.toString());
        }
        return new SubmissionResult(saved, similar, tryIndex(saved));
    }

    /**
     * Saves and indexes an incident WITHOUT searching for similar ones. Used by the bulk importer, where a similarity
     * lookup per row would double the number of embedding calls for a result nobody reads.
     */
    public StoredIncident store(SubmitIncidentCommand command) {
        Incident saved = save(command);
        return new StoredIncident(saved, tryIndex(saved));
    }

    private Incident save(SubmitIncidentCommand command) {
        // Title + logs + stack trace together describe the incident; this is what we will embed later.
        // Secrets and personal data are masked first, so they are never stored, embedded or sent to the LLM.
        String title = redactor.redact(command.title());
        String logText = redactor.redact(command.logText());
        String stackTrace = redactor.redact(command.stackTrace());
        String combined = Stream.of(title, logText, stackTrace)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("\n"));
        Incident incident = new Incident(command.service(), command.severity(), title,
                logText, stackTrace, normalizer.normalize(combined));
        incident.setSourceRef(command.sourceRef());
        return repository.save(incident);
    }

    private boolean tryIndex(Incident saved) {
        try {
            similarityService.index(saved);
            return true;
        } catch (RuntimeException e) {
            log.warn("Indexing failed for incident {}; it will not be searchable: {}", saved.getId(), e.toString());
            return false;
        }
    }

    /**
     * Records the actual root cause and fix. We do NOT re-embed: the vector stays "what the symptoms looked like",
     * which is what future incidents are compared against. The resolution is joined in from the database when a
     * match is used as triage context, so it helps future triage immediately and cheaply.
     */
    /**
     * Suggests a service and severity read from the incident's own log text, only for the fields that are still
     * missing. Read-only: nothing is saved until the user confirms through {@link #classify}.
     */
    @Transactional(readOnly = true)
    public LogHints suggestClassification(UUID id) {
        Incident incident = get(id);
        LogHints found = hintExtractor.extract(incident.getLogText());
        return new LogHints(incident.getService() == null ? found.service() : null,
                incident.getSeverity() == null ? found.severity() : null);
    }

    /** Sets service and/or severity of an existing incident (used after an import that had neither). */
    @Transactional
    public Incident classify(UUID id, String service, Severity severity) {
        Incident incident = get(id);
        incident.classify(service, severity);
        return repository.save(incident);
    }

    @Transactional
    public Incident resolve(UUID id, String rootCause, String fix) {
        Incident incident = get(id);
        if (incident.getStatus() == IncidentStatus.RESOLVED) {
            throw new IncidentAlreadyResolvedException(id);
        }
        // The resolution is later shown to the model and to hosted providers, so it is masked like the logs are.
        incident.resolve(redactor.redact(rootCause), redactor.redact(fix));
        Incident saved = repository.save(incident);
        triageRunService.compareWithResolution(saved); // feeds the accuracy statistics
        return saved;
    }

    /** True if an incident with this idempotency key already exists. */
    @Transactional(readOnly = true)
    public boolean existsBySourceRef(String sourceRef) {
        return sourceRef != null && repository.existsBySourceRef(sourceRef);
    }

    @Transactional(readOnly = true)
    public Incident get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new IncidentNotFoundException(id));
    }

    @Transactional(readOnly = true)
    public List<Incident> list(IncidentFilter filter, Pageable pageable) {
        Specification<Incident> spec = Specification.where(null);
        if (filter.service() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("service"), filter.service()));
        }
        if (filter.severity() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("severity"), filter.severity()));
        }
        if (filter.status() != null) {
            spec = spec.and((root, q, cb) -> cb.equal(root.get("status"), filter.status()));
        }
        return repository.findAll(spec, pageable).getContent();
    }
}
