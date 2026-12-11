package com.incidenttriage.service;

import com.incidenttriage.domain.Incident;
import com.incidenttriage.domain.RetrievalResult;
import com.incidenttriage.llm.BuiltPrompt;
import com.incidenttriage.llm.InvalidLlmOutputException;
import com.incidenttriage.llm.LlmClient;
import com.incidenttriage.llm.PromptBuilder;
import com.incidenttriage.llm.TriageResponseParser;
import com.incidenttriage.llm.TriageResult;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Orchestrates RAG triage: retrieve context -> refuse if there is none -> build a grounded prompt ->
 * ask the LLM -> validate the answer (retrying once) -> return it.
 */
@Service
public class TriageService {

    private static final Logger log = LoggerFactory.getLogger(TriageService.class);
    static final int MAX_ATTEMPTS = 2; // the first try plus exactly one retry

    private final IncidentService incidentService;
    private final RetrievalService retrievalService;
    private final PromptBuilder promptBuilder;
    private final LlmClient llmClient;
    private final TriageResponseParser parser;
    private final TriageRunService runService;
    private final TriageMetrics metrics;

    public TriageService(IncidentService incidentService, RetrievalService retrievalService,
                         PromptBuilder promptBuilder, LlmClient llmClient, TriageResponseParser parser,
                         TriageRunService runService, TriageMetrics metrics) {
        this.runService = runService;
        this.metrics = metrics;
        this.incidentService = incidentService;
        this.retrievalService = retrievalService;
        this.promptBuilder = promptBuilder;
        this.llmClient = llmClient;
        this.parser = parser;
    }

    public TriageResult triage(UUID incidentId) {
        return triage(incidentId, TriageListener.NONE);
    }

    /** Same as {@link #triage(UUID)}, reporting progress to {@code listener} (and streaming the model's reply). */
    public TriageResult triage(UUID incidentId, TriageListener listener) {
        long start = System.nanoTime();
        Incident incident = incidentService.get(incidentId);
        listener.status("retrieving");
        RetrievalResult retrieval = retrievalService.retrieve(incident);

        // Anti-hallucination gate #1: with nothing to ground on, an LLM would just invent a plausible cause.
        if (!retrieval.hasUsefulContext()) {
            logSummary(incidentId, "INSUFFICIENT_DATA", 0, retrieval, 0, start);
            return remember(incident, TriageResult.insufficientData());
        }

        BuiltPrompt prompt = promptBuilder.build(incident, retrieval);
        String problem = null;
        long llmNanos = 0;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            BuiltPrompt toSend = problem == null ? prompt : promptBuilder.withCorrection(prompt, problem);
            listener.status(attempt == 1 ? "generating" : "retrying");
            long llmStart = System.nanoTime();
            String raw;
            try {
                raw = listener == TriageListener.NONE
                        ? llmClient.complete(toSend.system(), toSend.user())
                        : llmClient.stream(toSend.system(), toSend.user(), listener::token);
            } catch (RuntimeException e) {
                metrics.triage("LLM_UNAVAILABLE", System.nanoTime() - start, System.nanoTime() - llmStart);
                throw e;
            }
            llmNanos += System.nanoTime() - llmStart;
            try {
                TriageResult result = parser.parse(raw);
                requireReferencesInContext(result, retrieval);
                logSummary(incidentId, "OK", attempt, retrieval, llmNanos, start);
                return remember(incident, result);
            } catch (InvalidLlmOutputException e) {
                problem = e.getMessage();
                // The validation message describes the shape problem only; it never includes the model's raw text.
                log.warn("Invalid LLM output for incident {} (attempt {}/{}): {}",
                        incidentId, attempt, MAX_ATTEMPTS, problem);
            }
        }
        logSummary(incidentId, "INVALID_LLM_OUTPUT", MAX_ATTEMPTS, retrieval, llmNanos, start);
        throw new LlmOutputException("The language model did not return a valid triage answer after "
                + MAX_ATTEMPTS + " attempts. Last problem: " + problem);
    }

    /** Stores the answer so it can be rated later. A storage problem must never fail the triage itself. */
    private TriageResult remember(Incident incident, TriageResult result) {
        try {
            runService.record(incident, result);
        } catch (RuntimeException e) {
            log.warn("Could not record the triage run for incident {}: {}", incident.getId(), e.toString());
        }
        return result;
    }

    /** One structured line per triage: what was retrieved, how many LLM attempts, where the time went. */
    private void logSummary(UUID incidentId, String outcome, int attempts, RetrievalResult retrieval,
                            long llmNanos, long startNanos) {
        metrics.triage(outcome, System.nanoTime() - startNanos, llmNanos);
        log.atInfo().setMessage("triage completed")
                .addKeyValue("incidentId", incidentId)
                .addKeyValue("outcome", outcome)
                .addKeyValue("attempts", attempts)
                .addKeyValue("similarIncidents", retrieval.incidents().size())
                .addKeyValue("runbookHits", retrieval.runbookHits().size())
                .addKeyValue("llmLatencyMs", TimeUnit.NANOSECONDS.toMillis(llmNanos))
                .addKeyValue("totalLatencyMs", TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos))
                .log();
    }

    /** Anti-hallucination gate #2: every cited id must be one we actually put in the prompt. */
    private static void requireReferencesInContext(TriageResult result, RetrievalResult retrieval) {
        List<TriageResult.Reference> refs = result.references();
        for (int i = 0; i < refs.size(); i++) {
            TriageResult.Reference ref = refs.get(i);
            boolean known = ref.incidentId() != null
                    ? retrieval.incidentIds().contains(ref.incidentId())
                    : retrieval.runbookIds().contains(ref.runbookId());
            if (!known) {
                UUID cited = ref.incidentId() != null ? ref.incidentId() : ref.runbookId();
                throw new InvalidLlmOutputException(
                        "references[" + i + "] cites " + cited + " which is not in the provided context");
            }
        }
    }
}
