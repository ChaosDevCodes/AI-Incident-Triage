package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import com.incidenttriage.vector.DocType;
import com.incidenttriage.vector.VectorIndex;
import com.incidenttriage.vector.VectorMatch;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;

@IntegrationTest
class RunbookControllerIT {

    @Autowired MockMvc mockMvc;
    @Autowired VectorIndex vectorIndex;

    // Vocabulary unique to this test so rows from other tests in the shared DB cannot match.
    private static final String RUNBOOK = """
            # Zookeeper quorum loss

            ## Symptoms
            The zookeeper ensemble lost quorum and leader election is stuck. Brokers log session expired errors.

            ## Mitigation
            Restart the zookeeper followers one at a time and verify the leader is elected before continuing.
            """;

    private MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("file", name, "text/markdown", content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void uploadReturns201AndChunksAreSearchableAsRunbookChunksButNotAsIncidents() throws Exception {
        String body = mockMvc.perform(multipart("/api/runbooks").file(file("zk-quorum.md", RUNBOOK)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNotEmpty())
                .andExpect(jsonPath("$.title").value("Zookeeper quorum loss"))
                .andExpect(jsonPath("$.filename").value("zk-quorum.md"))
                .andExpect(jsonPath("$.chunkCount", greaterThanOrEqualTo(1)))
                .andReturn().getResponse().getContentAsString();
        UUID runbookId = UUID.fromString(JsonPath.read(body, "$.id"));

        String query = "zookeeper lost quorum leader election stuck";
        List<VectorMatch> asRunbook = vectorIndex.search(query, DocType.RUNBOOK_CHUNK, 5, 0.3);
        List<VectorMatch> asIncident = vectorIndex.search(query, DocType.INCIDENT, 5, 0.0);

        assertThat(asRunbook).isNotEmpty();
        assertThat(asRunbook.get(0).refId()).isEqualTo(runbookId);
        assertThat(asRunbook.get(0).content()).contains("Symptoms").contains("Mitigation"); // small sections stay together
        assertThat(asIncident).noneMatch(m -> m.refId().equals(runbookId));
    }

    @Test
    void rejectsUnsupportedFileType() throws Exception {
        mockMvc.perform(multipart("/api/runbooks").file(file("runbook.pdf", RUNBOOK)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString(".md")));
    }

    @Test
    void rejectsEmptyFile() throws Exception {
        mockMvc.perform(multipart("/api/runbooks").file(file("empty.md", "")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message", containsString("empty")));
    }
}
