package com.incidenttriage.web;

import com.incidenttriage.service.TriageRunService;
import com.incidenttriage.service.TriageStats;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final TriageRunService triageRunService;

    public StatsController(TriageRunService triageRunService) {
        this.triageRunService = triageRunService;
    }

    /** How often triage was right, from engineers' verdicts and from comparison with real root causes. */
    @GetMapping("/triage")
    public TriageStats triage() {
        return triageRunService.stats();
    }
}
