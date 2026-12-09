package com.incidenttriage.web;

import com.incidenttriage.service.SeedResult;
import com.incidenttriage.service.SeedService;
import com.incidenttriage.service.SimilarityService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Operational endpoints for a local demo. In a real deployment these would sit behind authentication
 * (listed under "what I'd improve next" in the interview notes).
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    public record ReindexResult(int reindexed) {
    }

    private final SeedService seedService;
    private final SimilarityService similarityService;

    public AdminController(SeedService seedService, SimilarityService similarityService) {
        this.seedService = seedService;
        this.similarityService = similarityService;
    }

    /** Loads the synthetic demo data. A no-op if the database already has data, unless force=true. */
    @PostMapping("/seed")
    public SeedResult seed(@RequestParam(defaultValue = "false") boolean force) {
        return seedService.seed(force);
    }

    /** Re-embeds every incident. Use after an outage left some incidents stored but not searchable. */
    @PostMapping("/reindex")
    public ReindexResult reindex() {
        return new ReindexResult(similarityService.reindexAll());
    }
}
