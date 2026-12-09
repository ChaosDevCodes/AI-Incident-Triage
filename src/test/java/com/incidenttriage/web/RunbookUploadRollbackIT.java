package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.repository.RunbookRepository;
import com.incidenttriage.support.IntegrationTest;
import com.incidenttriage.vector.VectorEntry;
import com.incidenttriage.vector.VectorIndex;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** Proves upload is all-or-nothing: if indexing fails, no runbook row is left behind. */
@IntegrationTest
class RunbookUploadRollbackIT {

    @Autowired MockMvc mockMvc;
    @Autowired RunbookRepository runbookRepository;
    @MockitoBean VectorIndex vectorIndex; // replaces the real index, so this class gets its own Spring context

    @Test
    void failureWhileIndexingRollsBackTheRunbookRow() throws Exception {
        doThrow(new IllegalStateException("embedding backend down")).when(vectorIndex).upsert(any(VectorEntry.class));
        long before = runbookRepository.count();
        var file = new MockMultipartFile("file", "rollback.md", "text/markdown",
                "## Section\nsome body text".getBytes(StandardCharsets.UTF_8));

        mockMvc.perform(multipart("/api/runbooks").file(file))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Internal server error")); // no internals leaked

        verify(vectorIndex).upsert(any(VectorEntry.class)); // we really reached indexing, not an earlier rejection
        assertThat(runbookRepository.count()).isEqualTo(before);
    }
}
