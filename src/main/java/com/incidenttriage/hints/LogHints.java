package com.incidenttriage.hints;

/** What could be read from a log. A null field means "no clear signal": we do not guess. */
public record LogHints(Hint service, Hint severity) {
}
