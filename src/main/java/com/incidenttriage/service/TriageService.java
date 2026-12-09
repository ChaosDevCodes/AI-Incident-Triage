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

    public TriageService(IncidentService incidentService, RetrievalService retrievalService,
                         PromptBuilder promptBuilder, LlmClient llmClient, TriageResponseParser parser) {
        this.incidentService = incidentService;
        this.retrievalService = retrievalService;
        this.promptBuilder = promptBuilder;
        this.llmClient = llmClient;
        this.parser = parser;
    }

    public TriageResult triage(UUID incidentId) {
        Incident incident = incidentService.get(incidentId);
        RetrievalResult retrieval = retrievalService.retrieve(incident);

        // Anti-hallucination gate #1: with nothing to ground on, an LLM would just invent a plausible cause.
        if (!retrieval.hasUsefulContext()) {
            return TriageResult.insufficientData();
        }

        BuiltPrompt prompt = promptBuilder.build(incident, retrieval);
        String problem = null;
        for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {
            BuiltPrompt toSend = problem == null ? prompt : promptBuilder.withCorrection(prompt, problem);
            String raw = llmClient.complete(toSend.system(), toSend.user());
            try {
                TriageResult result = parser.parse(raw);
                requireReferencesInContext(result, retrieval);
                return result;
            } catch (InvalidLlmOutputException e) {
                problem = e.getMessage();
                log.warn("Invalid LLM output for incident {} (attempt {}/{}): {}",
                        incidentId, attempt, MAX_ATTEMPTS, problem);
            }
        }
        throw new LlmOutputException("The language model did not return a valid triage answer after "
                + MAX_ATTEMPTS + " attempts. Last problem: " + problem);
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
