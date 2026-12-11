package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.SimilarIncident;
import com.incidenttriage.domain.TriageRun;
import com.incidenttriage.llm.LlmClient;
import com.incidenttriage.repository.IncidentRepository;
import com.incidenttriage.repository.TriageRunRepository;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Finds incidents no runbook or past incident covers, and drafts a runbook for one from resolved incidents. */
@Service
public class RunbookGapService {

    static final int MAX_GAPS = 50;
    static final int MAX_SOURCES = 4;
    private static final int MAX_FIELD_CHARS = 1500;
    private static final String UNCLASSIFIED = "(unclassified)";

    private final TriageRunRepository runRepository;
    private final IncidentRepository incidentRepository;
    private final IncidentService incidentService;
    private final SimilarityService similarityService;
    private final LlmClient llmClient;
    private final String systemPrompt;

    public RunbookGapService(TriageRunRepository runRepository, IncidentRepository incidentRepository,
                             IncidentService incidentService, SimilarityService similarityService,
                             LlmClient llmClient) {
        this.runRepository = runRepository;
        this.incidentRepository = incidentRepository;
        this.incidentService = incidentService;
        this.similarityService = similarityService;
        this.llmClient = llmClient;
        try {
            this.systemPrompt = new String(new ClassPathResource("prompts/runbook-draft-system.txt")
                    .getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Incidents whose most recent triage answered "insufficient data", newest first. */
    @Transactional(readOnly = true)
    public RunbookGap gaps() {
        // One query for the runs, one for the incidents: nothing per incident, whatever the history size.
        Map<UUID, TriageRun> latestPerIncident = new LinkedHashMap<>();
        for (TriageRun run : runRepository.findLatestRunsWithoutContext()) {
            latestPerIncident.putIfAbsent(run.getIncidentId(), run);
        }
        Map<UUID, Incident> incidents = incidentRepository.findAllById(latestPerIncident.keySet()).stream()
                .collect(Collectors.toMap(Incident::getId, i -> i));
        List<RunbookGap.Entry> entries = latestPerIncident.values().stream()
                .filter(r -> incidents.containsKey(r.getIncidentId()))
                .map(r -> {
                    Incident i = incidents.get(r.getIncidentId());
                    return new RunbookGap.Entry(i.getId(), i.getTitle(), i.getService(), i.getStatus().name(),
                            r.getCreatedAt());
                })
                .limit(MAX_GAPS)
                .toList();
        List<RunbookGap.ServiceCount> byService = entries.stream()
                .collect(Collectors.groupingBy(e -> e.service() == null ? UNCLASSIFIED : e.service(),
                        Collectors.counting()))
                .entrySet().stream()
                .map(e -> new RunbookGap.ServiceCount(e.getKey(), e.getValue().intValue()))
                .sorted(Comparator.comparingInt(RunbookGap.ServiceCount::gaps).reversed()
                        .thenComparing(RunbookGap.ServiceCount::service))
                .toList();
        return new RunbookGap(entries.size(), byService, entries);
    }

    /**
     * Drafts a runbook for the incident from its own resolution (if resolved) plus the closest resolved incidents.
     * Refuses when there is nothing resolved to learn from, instead of letting the model invent a procedure.
     */
    public RunbookDraft draft(UUID incidentId) {
        Incident incident = incidentService.get(incidentId);
        List<Incident> sources = new ArrayList<>();
        if (incident.getStatus() == IncidentStatus.RESOLVED) {
            sources.add(incident);
        }
        for (SimilarIncident s : similarityService.findSimilar(incident)) {
            if (sources.size() >= MAX_SOURCES) {
                break;
            }
            Incident other = s.incident();
            if (other.getStatus() == IncidentStatus.RESOLVED && sources.stream().noneMatch(x -> x.getId().equals(other.getId()))) {
                sources.add(other);
            }
        }
        if (sources.isEmpty()) {
            throw new InvalidRunbookException("There is no resolved incident to learn from yet. Resolve this incident "
                    + "(or a similar one) first, then draft the runbook.");
        }
        String reply = llmClient.complete(systemPrompt, userPrompt(incident, sources));
        if (reply == null || reply.isBlank()) {
            throw new LlmOutputException("The language model returned an empty runbook draft.");
        }
        return new RunbookDraft(reply.trim(), sources.stream().map(Incident::getId).toList());
    }

    private static String userPrompt(Incident current, List<Incident> sources) {
        // The current title is user-controlled text too, so it sits inside the untrusted markers like the rest.
        StringBuilder sb = new StringBuilder("Write a runbook for the kind of incident described in the first block.\n")
                .append("\nCURRENT INCIDENT\n<<<CURRENT>>>\nTitle: ").append(clip(current.getTitle()))
                .append("\n<<<END>>>\n\nRESOLVED INCIDENTS\n");
        for (Incident i : sources) {
            sb.append("<<<INCIDENT ").append(i.getId()).append(">>>\n")
                    .append("Title: ").append(clip(i.getTitle())).append('\n')
                    .append("Symptoms: ").append(clip(i.getNormalizedText())).append('\n')
                    .append("Root cause: ").append(clip(i.getRootCause())).append('\n')
                    .append("Fix: ").append(clip(i.getResolutionFix())).append("\n<<<END>>>\n");
        }
        return sb.toString();
    }

    private static String clip(String text) {
        if (text == null) {
            return "not recorded";
        }
        return text.length() <= MAX_FIELD_CHARS ? text : text.substring(0, MAX_FIELD_CHARS) + "…";
    }
}
