package com.incidenttriage.importer;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound from {@code triage.import.*}. A file with more rows than this is rejected as a whole, never half-imported:
 * each row costs an embedding call, so the limit keeps one upload from tying up the model for minutes.
 */
@ConfigurationProperties(prefix = "triage.import")
public record ImportProperties(@DefaultValue("1000") int maxRows) {
}
