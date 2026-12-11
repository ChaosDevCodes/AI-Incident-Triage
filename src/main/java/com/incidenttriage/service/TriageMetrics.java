package com.incidenttriage.service;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * Metrics for triage, scraped at {@code /actuator/prometheus}:
 * <ul>
 *   <li>{@code triage_requests_total{outcome}}: OK, INSUFFICIENT_DATA, INVALID_LLM_OUTPUT, LLM_UNAVAILABLE</li>
 *   <li>{@code triage_duration_seconds{outcome}}: end-to-end latency, including retrieval and the model</li>
 *   <li>{@code triage_llm_duration_seconds}: model time only</li>
 * </ul>
 * Only outcomes and timings are recorded, never incident text.
 */
@Component
public class TriageMetrics {

    private final MeterRegistry registry;

    public TriageMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void triage(String outcome, long totalNanos, long llmNanos) {
        registry.counter("triage.requests", "outcome", outcome).increment();
        Timer.builder("triage.duration").tag("outcome", outcome).publishPercentileHistogram()
                .register(registry).record(totalNanos, TimeUnit.NANOSECONDS);
        if (llmNanos > 0) {
            Timer.builder("triage.llm.duration").publishPercentileHistogram()
                    .register(registry).record(llmNanos, TimeUnit.NANOSECONDS);
        }
    }
}
