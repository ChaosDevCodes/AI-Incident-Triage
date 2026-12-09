package com.incidenttriage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.incidenttriage.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

/** Phase (a) walking skeleton: the app boots, Flyway ran, pgvector is enabled, health is UP. */
@IntegrationTest
class ApplicationStartupIT {

    @Autowired MockMvc mockMvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired OllamaChatModel ollamaChatModel; // the real auto-configured model bean (the stub is only @Primary)

    @Test
    void healthEndpointReportsUp() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void flywayEnabledPgvectorExtension() {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM pg_extension WHERE extname = 'vector'", Integer.class);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void flywayCreatedCoreTables() {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM information_schema.tables "
                        + "WHERE table_name IN ('incidents', 'runbooks', 'vector_store')", Integer.class);
        assertThat(count).isEqualTo(3);
    }

    @Test
    void ollamaChatIsConfiguredForJsonMode() {
        // Regression test for application.yml: if the property key were wrong, Ollama would not be in JSON mode.
        OllamaChatOptions options = (OllamaChatOptions) ollamaChatModel.getDefaultOptions();

        assertThat(options.getFormat()).isEqualTo("json");
        assertThat(options.getModel()).isEqualTo("llama3.2");
    }
}
