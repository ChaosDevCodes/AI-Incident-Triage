package com.incidenttriage.eval;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/** The labelled evaluation data (src/test/resources/eval/retrieval-fixture.json). Synthetic only. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RetrievalFixture(List<IncidentCase> incidents, List<RunbookCase> runbooks,
                               List<RunbookQuery> runbookQueries) {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IncidentCase(String key, String pair, String service, String severity,
                               String title, String logText, String stackTrace) {
    }

    public record RunbookCase(String filename, String content) {
    }

    public record RunbookQuery(String title, String logText, String expectedRunbook) {
    }

    public static RetrievalFixture load() {
        try (InputStream in = RetrievalFixture.class.getResourceAsStream("/eval/retrieval-fixture.json")) {
            return new ObjectMapper().readValue(in, RetrievalFixture.class);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The key of the incident that is the known similar partner of {@code key} (same pair letter). */
    public String partnerOf(String key) {
        String pair = incidents.stream().filter(i -> i.key().equals(key)).findFirst().orElseThrow().pair();
        return incidents.stream().filter(i -> i.pair().equals(pair) && !i.key().equals(key))
                .findFirst().orElseThrow().key();
    }
}
