package com.incidenttriage.llm;

/** A prompt ready to send: instructions for the model (system) and the task with its data (user). */
public record BuiltPrompt(String system, String user) {
}
