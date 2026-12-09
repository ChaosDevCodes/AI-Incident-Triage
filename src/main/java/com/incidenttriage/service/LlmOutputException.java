package com.incidenttriage.service;

/** The LLM kept answering with invalid output even after the retry. Mapped to HTTP 502. */
public class LlmOutputException extends RuntimeException {

    public LlmOutputException(String message) {
        super(message);
    }
}
