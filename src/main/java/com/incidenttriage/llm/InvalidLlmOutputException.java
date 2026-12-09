package com.incidenttriage.llm;

/** The LLM answered, but not with JSON that matches our schema. The message says what was wrong. */
public class InvalidLlmOutputException extends RuntimeException {

    public InvalidLlmOutputException(String message) {
        super(message);
    }
}
