package com.incidenttriage.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;

class CorsConfigTest {

    private static class Registry extends CorsRegistry {
        Map<String, CorsConfiguration> configurations() {
            return getCorsConfigurations();
        }
    }

    @Test
    void theUiMaySendTheApiKeyHeaderCrossOrigin() {
        Registry registry = new Registry();

        new CorsConfig(new CorsProperties(List.of("http://localhost:4200"))).addCorsMappings(registry);

        CorsConfiguration api = registry.configurations().get("/api/**");
        assertThat(api.getAllowedHeaders()).contains("Content-Type", "X-Request-Id", "X-API-Key");
        assertThat(api.getAllowedOrigins()).containsExactly("http://localhost:4200");
    }
}
