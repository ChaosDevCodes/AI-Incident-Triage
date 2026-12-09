package com.incidenttriage.service;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound from {@code triage.retrieval.*}: how many runbook chunks to fetch and how similar they must be.
 * <p>
 * The runbook threshold is lower than the incident one on purpose: a short incident description is compared with a
 * longer runbook chunk, and such "short query vs long document" pairs score lower even when they match well.
 * The default is a starting point, not a measured value: run RetrievalEvaluationOllamaIT to see real scores.
 */
@ConfigurationProperties(prefix = "triage.retrieval")
public record RetrievalProperties(@DefaultValue("3") int runbookTopK, @DefaultValue("0.70") double runbookMinScore) {
}
