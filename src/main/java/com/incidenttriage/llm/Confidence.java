package com.incidenttriage.llm;

/** NONE is reserved for "insufficient data"; the LLM itself may only answer LOW, MEDIUM or HIGH. */
public enum Confidence {
    LOW, MEDIUM, HIGH, NONE
}
