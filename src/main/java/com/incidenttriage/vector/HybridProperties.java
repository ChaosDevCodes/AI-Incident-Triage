package com.incidenttriage.vector;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings for hybrid (vector + keyword) retrieval.
 *
 * @param enabled        turn keyword fusion off to get pure vector search
 * @param candidatePool  how many vector and keyword candidates are fused before cutting to top-k
 * @param rescueMargin   an incident whose cosine score is up to this far BELOW min-score is still returned when it also
 *                       matches on keywords (exact error codes, class names). Applies to incidents only: runbook
 *                       thresholds are tuned for precision, so runbooks are reordered but never rescued.
 * @param rrfK           reciprocal rank fusion constant (60 is the value from the original paper)
 */
@ConfigurationProperties(prefix = "triage.hybrid")
public record HybridProperties(@DefaultValue("true") boolean enabled,
                               @DefaultValue("20") int candidatePool,
                               @DefaultValue("0.05") double rescueMargin,
                               @DefaultValue("60") int rrfK) {
}
