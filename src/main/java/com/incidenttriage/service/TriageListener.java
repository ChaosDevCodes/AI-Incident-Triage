package com.incidenttriage.service;

/** Receives progress while a triage runs, so a client can show it live (see the SSE endpoint). */
public interface TriageListener {

    /** Ignores everything; triage then uses the non-streaming model call. */
    TriageListener NONE = new TriageListener() { };

    /** A coarse step: "retrieving", "generating", "retrying". */
    default void status(String step) {
    }

    /** A piece of the model's raw reply, as it is produced. */
    default void token(String text) {
    }
}
