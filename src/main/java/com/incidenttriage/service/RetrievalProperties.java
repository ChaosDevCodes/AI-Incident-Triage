package com.incidenttriage.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Bound from {@code triage.retrieval.*}: how many runbook chunks to fetch and how similar they must be. */
@ConfigurationProperties(prefix = "triage.retrieval")
public record RetrievalProperties(@DefaultValue("3") int runbookTopK, @DefaultValue("0.55") double runbookMinScore) {
}
