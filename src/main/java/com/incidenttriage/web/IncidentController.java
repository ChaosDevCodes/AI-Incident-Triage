package com.incidenttriage.web;

import com.incidenttriage.domain.IncidentStatus;
import com.incidenttriage.domain.Severity;
import com.incidenttriage.service.IncidentFilter;
import com.incidenttriage.service.IncidentService;
import com.incidenttriage.service.SimilarityService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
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

    public IncidentController(IncidentService incidentService, SimilarityService similarityService) {
        this.incidentService = incidentService;
        this.similarityService = similarityService;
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
}
