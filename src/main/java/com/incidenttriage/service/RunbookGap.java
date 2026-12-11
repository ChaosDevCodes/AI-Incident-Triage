package com.incidenttriage.service;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Incidents where triage found nothing to ground an answer on, i.e. no past incident or runbook covers them.
 * Each is a candidate for a new runbook.
 */
public record RunbookGap(int total, List<ServiceCount> byService, List<Entry> incidents) {

    public record ServiceCount(String service, int gaps) {
    }

    public record Entry(UUID incidentId, String title, String service, String status, Instant detectedAt) {
    }
}
