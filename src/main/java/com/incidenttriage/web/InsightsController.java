package com.incidenttriage.web;

import com.incidenttriage.service.ClusterService;
import com.incidenttriage.service.IncidentCluster;
import com.incidenttriage.service.RunbookDraft;
import com.incidenttriage.service.RunbookGap;
import com.incidenttriage.service.RunbookGapService;
import com.incidenttriage.service.TrendReport;
import com.incidenttriage.service.TrendService;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-mostly views over all incidents: clusters, trends and runbook gaps. */
@RestController
@RequestMapping("/api")
public class InsightsController {

    private final ClusterService clusterService;
    private final TrendService trendService;
    private final RunbookGapService gapService;

    public InsightsController(ClusterService clusterService, TrendService trendService, RunbookGapService gapService) {
        this.clusterService = clusterService;
        this.trendService = trendService;
        this.gapService = gapService;
    }

    /** Recent open incidents that look like the same outage, grouped. */
    @GetMapping("/insights/clusters")
    public List<IncidentCluster> clusters() {
        return clusterService.openClusters();
    }

    @GetMapping("/insights/trends")
    public TrendReport trends(@RequestParam(defaultValue = "30") int days) {
        return trendService.report(days);
    }

    /** Incidents that no runbook or past incident covered when triaged. */
    @GetMapping("/insights/runbook-gaps")
    public RunbookGap runbookGaps() {
        return gapService.gaps();
    }

    /** Drafts a runbook (Markdown) from resolved incidents. Nothing is saved; upload it via POST /api/runbooks. */
    @PostMapping("/incidents/{id}/runbook-draft")
    public RunbookDraft runbookDraft(@PathVariable UUID id) {
        return gapService.draft(id);
    }
}
