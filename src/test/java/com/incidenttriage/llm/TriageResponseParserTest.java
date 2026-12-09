package com.incidenttriage.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class TriageResponseParserTest {

    static final UUID INCIDENT = UUID.fromString("11111111-1111-1111-1111-111111111111");
    static final UUID RUNBOOK = UUID.fromString("22222222-2222-2222-2222-222222222222");

    static final String VALID = """
            {
              "likelyRootCause": "Connection pool exhausted by a slow query",
              "suggestedFixes": ["Raise pool size", "Add a query timeout"],
              "confidence": "HIGH",
              "references": [
                {"incidentId": "11111111-1111-1111-1111-111111111111", "snippet": "Same HikariPool timeout"},
                {"runbookId": "22222222-2222-2222-2222-222222222222", "snippet": "Restart and raise the pool"}
              ]
            }""";

    final TriageResponseParser parser = new TriageResponseParser(new ObjectMapper());

    @Test
    void parsesAValidResponse() {
        TriageResult r = parser.parse(VALID);

        assertThat(r.likelyRootCause()).isEqualTo("Connection pool exhausted by a slow query");
        assertThat(r.suggestedFixes()).containsExactly("Raise pool size", "Add a query timeout");
        assertThat(r.confidence()).isEqualTo(Confidence.HIGH);
        assertThat(r.references()).hasSize(2);
        assertThat(r.references().get(0).incidentId()).isEqualTo(INCIDENT);
        assertThat(r.references().get(0).runbookId()).isNull();
        assertThat(r.references().get(1).runbookId()).isEqualTo(RUNBOOK);
        assertThat(r.references().get(1).snippet()).isEqualTo("Restart and raise the pool");
    }

    @Test
    void toleratesMarkdownFencesAndChattyTextAroundTheJson() {
        String wrapped = "Sure! Here is the analysis:\n```json\n" + VALID + "\n```\nHope this helps.";

        assertThat(parser.parse(wrapped).likelyRootCause()).startsWith("Connection pool");
    }

    @Test
    void confidenceIsCaseInsensitiveAndUnknownFieldsAreIgnored() {
        String json = VALID.replace("\"HIGH\"", "\"medium\"").replace("\"references\"", "\"extra\": 1, \"references\"");

        assertThat(parser.parse(json).confidence()).isEqualTo(Confidence.MEDIUM);
    }

    @Test
    void longSnippetsAreTruncated() {
        String json = VALID.replace("Same HikariPool timeout", "x".repeat(900));

        assertThat(parser.parse(json).references().get(0).snippet()).hasSize(500);
    }

    @Test
    void rejectsTextWithNoJsonObject() {
        assertThatThrownBy(() -> parser.parse("I think the database is slow."))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("JSON");
        assertThatThrownBy(() -> parser.parse(null)).isInstanceOf(InvalidLlmOutputException.class);
        assertThatThrownBy(() -> parser.parse("  ")).isInstanceOf(InvalidLlmOutputException.class);
    }

    @Test
    void rejectsTruncatedJson() {
        String truncated = VALID.substring(0, VALID.indexOf("\"references\"")) + "\"references\": [ {\"incid}";

        assertThatThrownBy(() -> parser.parse(truncated))
                .isInstanceOf(InvalidLlmOutputException.class).hasMessageContaining("not valid JSON");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "missing root cause|\"likelyRootCause\": \"Connection pool exhausted by a slow query\",|''|likelyRootCause",
            "blank root cause|Connection pool exhausted by a slow query|'   '|likelyRootCause",
            "fixes not an array|[\"Raise pool size\", \"Add a query timeout\"]|\"just restart\"|suggestedFixes",
            "empty fixes|[\"Raise pool size\", \"Add a query timeout\"]|[]|suggestedFixes",
            "blank fix entry|\"Raise pool size\"|\"  \"|suggestedFixes",
            "unknown confidence|\"HIGH\"|\"SURE\"|confidence",
            "NONE is reserved|\"HIGH\"|\"NONE\"|confidence",
            "missing confidence|\"confidence\": \"HIGH\",|''|confidence",
            "bad incident uuid|11111111-1111-1111-1111-111111111111|not-a-uuid|incidentId",
            "blank snippet|Same HikariPool timeout|'  '|snippet"})
    void rejectsInvalidFields(String name, String original, String replacement, String expectedFieldInMessage) {
        String json = VALID.replace(original, replacement);

        assertThatThrownBy(() -> parser.parse(json))
                .isInstanceOf(InvalidLlmOutputException.class)
                .hasMessageContaining(expectedFieldInMessage);
    }

    @Test
    void rejectsMissingOrEmptyReferences() {
        String noRefs = VALID.substring(0, VALID.indexOf("\"references\"")) + "\"references\": []}";
        String missing = VALID.substring(0, VALID.indexOf(",\n  \"references\"")) + "}";

        assertThatThrownBy(() -> parser.parse(noRefs)).hasMessageContaining("references");
        assertThatThrownBy(() -> parser.parse(missing)).hasMessageContaining("references");
    }

    @Test
    void referenceMustHaveExactlyOneOfIncidentIdOrRunbookId() {
        String both = VALID.replace("{\"incidentId\": \"11111111-1111-1111-1111-111111111111\",",
                "{\"incidentId\": \"11111111-1111-1111-1111-111111111111\", \"runbookId\": \"" + RUNBOOK + "\",");
        String neither = VALID.replace("{\"incidentId\": \"11111111-1111-1111-1111-111111111111\", ", "{");

        assertThatThrownBy(() -> parser.parse(both)).hasMessageContaining("exactly one");
        assertThatThrownBy(() -> parser.parse(neither)).hasMessageContaining("exactly one");
    }
}
