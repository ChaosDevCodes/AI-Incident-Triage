package com.incidenttriage.llm;

/** The LLM backend could not be reached or errored. Mapped to HTTP 503. Not retried by the triage logic. */
public class LlmUnavailableException extends RuntimeException {

    public LlmUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
