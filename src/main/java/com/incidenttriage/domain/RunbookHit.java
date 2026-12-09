package com.incidenttriage.domain;

import java.util.UUID;

/** A runbook excerpt retrieved for an incident: which runbook, its title, the chunk text and its similarity. */
public record RunbookHit(UUID runbookId, String title, String text, double score) {
}
