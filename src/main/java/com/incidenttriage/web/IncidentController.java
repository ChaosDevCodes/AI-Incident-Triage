package com.incidenttriage.web;

import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.hints.LogHints;
import com.incidenttriage.service.IncidentFilter;
import com.incidenttriage.llm.TriageResult;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.TriageRunService;
import com.incidenttriage.service.TriageService;
import com.incidenttriage.service.SimilarityService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Thin controller: parse/validate HTTP input, call the service, map to a response DTO. No business logic. */
@RestController
@RequestMapping("/api/incidents")
public class IncidentController {

    private final IncidentService incidentService;
    private final SimilarityService similarityService;
    private final TriageService triageService;
    private final TriageRunService triageRunService;

    public IncidentController(IncidentService incidentService, SimilarityService similarityService,
                              TriageService triageService, TriageRunService triageRunService) {
        this.triageRunService = triageRunService;
        this.incidentService = incidentService;
        this.similarityService = similarityService;
        this.triageService = triageService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public IncidentCreatedResponse create(@Valid @RequestBody CreateIncidentRequest request) {
        return IncidentCreatedResponse.from(incidentService.submit(request.toCommand()));
    }

    @GetMapping
    public List<IncidentResponse> list(
            @RequestParam(required = false) String service,
            @RequestParam(required = false) Severity severity,
            @RequestParam(required = false) IncidentStatus status,
            @PageableDefault(size = 50, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return incidentService.list(new IncidentFilter(service, severity, status), pageable).stream()
                .map(IncidentResponse::from)
                .toList();
    }

    @GetMapping("/{id}")
    public IncidentResponse get(@PathVariable UUID id) {
        return IncidentResponse.from(incidentService.get(id));
    }

    /** Similar past incidents only. No LLM involved: just one embedding + one vector query. */
    @GetMapping("/{id}/similar")
    public List<SimilarIncidentResponse> similar(@PathVariable UUID id) {
        return similarityService.findSimilarTo(id).stream().map(SimilarIncidentResponse::from).toList();
    }

    /** Retrieval-augmented triage: similar incidents + runbooks + LLM, returning validated structured JSON. */
    @PostMapping("/{id}/triage")
    public TriageResult triage(@PathVariable UUID id) {
        return triageService.triage(id);
    }

    /** Rates the latest triage answer of this incident; the verdicts feed GET /api/stats/triage. */
    @PostMapping("/{id}/triage/feedback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void feedback(@PathVariable UUID id, @Valid @RequestBody TriageFeedbackRequest request) {
        incidentService.get(id); // 404 for an unknown incident
        triageRunService.rateLatest(id, request.verdict(), request.comment());
    }

    /** Read-only suggestions for a missing service/severity, taken from the incident's logs. Nothing is saved. */
    @GetMapping("/{id}/suggestions")
    public LogHints suggestions(@PathVariable UUID id) {
        return incidentService.suggestClassification(id);
    }

    /** Sets service and/or severity afterwards, e.g. for incidents imported from raw logs that had neither. */
    @PatchMapping("/{id}")
    public IncidentResponse classify(@PathVariable UUID id, @Valid @RequestBody ClassifyIncidentRequest request) {
        return IncidentResponse.from(incidentService.classify(id, request.service(), request.severity()));
    }

    /** Records the real root cause and fix so future triage of similar incidents can cite them. */
    @PostMapping("/{id}/resolution")
    public IncidentResponse resolve(@PathVariable UUID id, @Valid @RequestBody ResolveIncidentRequest request) {
        return IncidentResponse.from(incidentService.resolve(id, request.rootCause(), request.fix()));
    }
}
