package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.TriageRun;
import com.incidenttriage.domain.TriageVerdict;
import com.incidenttriage.llm.TriageResult;
import com.incidenttriage.repository.TriageRunRepository;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Records triage answers, collects engineers' verdicts and reports how often triage was right. */
@Service
public class TriageRunService {

    static final String UNKNOWN_SERVICE = "(unclassified)";

    private final TriageRunRepository repository;

    public TriageRunService(TriageRunRepository repository) {
        this.repository = repository;
    }

    public TriageRun record(Incident incident, TriageResult result) {
        boolean insufficient = TriageResult.INSUFFICIENT_DATA.equals(result.likelyRootCause());
        return repository.save(new TriageRun(incident.getId(), incident.getService(), result.likelyRootCause(),
                result.confidence().name(), insufficient));
    }

    /** Rates the most recent answer for the incident. Rating again replaces the earlier verdict. */
    @Transactional
    public TriageRun rateLatest(UUID incidentId, TriageVerdict verdict, String comment) {
        TriageRun run = repository.findFirstByIncidentIdOrderByCreatedAtDesc(incidentId)
                .orElseThrow(() -> new TriageRunNotFoundException(incidentId));
        run.rate(verdict, comment == null || comment.isBlank() ? null : comment.trim());
        return repository.save(run);
    }

    /** Called when an incident is resolved: compares the latest answer with the real root cause. */
    @Transactional
    public void compareWithResolution(Incident resolved) {
        repository.findFirstByIncidentIdOrderByCreatedAtDesc(resolved.getId())
                .filter(run -> !run.isInsufficientData())
                .ifPresent(run -> {
                    run.recordOverlap(RootCauseOverlap.score(run.getLikelyRootCause(), resolved.getRootCause()));
                    repository.save(run);
                });
    }

    @Transactional(readOnly = true)
    public TriageStats stats() {
        List<TriageRun> runs = repository.findAll();
        List<TriageRun> answered = runs.stream().filter(r -> !r.isInsufficientData()).toList();
        int insufficient = runs.size() - answered.size();
        List<TriageRun> overlapRuns = answered.stream().filter(r -> r.getRootCauseOverlap() != null).toList();

        Map<String, List<TriageRun>> byService = answered.stream().collect(Collectors.groupingBy(
                r -> r.getService() == null ? UNKNOWN_SERVICE : r.getService()));
        List<TriageStats.ServiceStats> services = byService.entrySet().stream()
                .map(e -> new TriageStats.ServiceStats(e.getKey(), e.getValue().size(),
                        (int) rated(e.getValue()).count(), accuracy(e.getValue())))
                .sorted(Comparator.comparing(TriageStats.ServiceStats::runs).reversed()
                        .thenComparing(TriageStats.ServiceStats::service))
                .toList();

        Map<TriageVerdict, Long> counts = rated(answered)
                .collect(Collectors.groupingBy(TriageRun::getVerdict, Collectors.counting()));
        return new TriageStats(runs.size(), insufficient,
                runs.isEmpty() ? null : (double) insufficient / runs.size(),
                (int) rated(answered).count(),
                counts.getOrDefault(TriageVerdict.CORRECT, 0L).intValue(),
                counts.getOrDefault(TriageVerdict.PARTIAL, 0L).intValue(),
                counts.getOrDefault(TriageVerdict.INCORRECT, 0L).intValue(),
                accuracy(answered), overlapRuns.size(),
                overlapRuns.isEmpty() ? null : overlapRuns.stream().mapToDouble(TriageRun::getRootCauseOverlap)
                        .average().orElse(0),
                services);
    }

    private static java.util.stream.Stream<TriageRun> rated(List<TriageRun> runs) {
        return runs.stream().filter(r -> r.getVerdict() != null);
    }

    private static Double accuracy(List<TriageRun> runs) {
        List<TriageRun> rated = rated(runs).toList();
        if (rated.isEmpty()) {
            return null;
        }
        double points = rated.stream().mapToDouble(r -> switch (r.getVerdict()) {
            case CORRECT -> 1.0;
            case PARTIAL -> 0.5;
            case INCORRECT -> 0.0;
        }).sum();
        return points / rated.size();
    }
}
