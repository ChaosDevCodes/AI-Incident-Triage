package com.incidenttriage.service;

import java.util.List;
import java.util.UUID;

/** A generated runbook in Markdown. It is a draft for a human to edit; nothing is saved. */
public record RunbookDraft(String markdown, List<UUID> basedOnIncidents) {
}
