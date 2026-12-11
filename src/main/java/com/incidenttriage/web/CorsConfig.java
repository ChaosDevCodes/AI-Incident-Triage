package com.incidenttriage.web;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Lets the Angular UI (a different origin during local development) call the REST API. */
@Configuration
public class CorsConfig implements WebMvcConfigurer {

    private final CorsProperties properties;

    public CorsConfig(CorsProperties properties) {
        this.properties = properties;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins(properties.allowedOrigins().toArray(String[]::new))
                .allowedMethods("GET", "POST", "PATCH", "OPTIONS")   // PATCH: set service/severity on the incident page
                .allowedHeaders("Content-Type", "X-Request-Id", "X-API-Key") // X-API-Key: see ApiKeyFilter
                .exposedHeaders("X-Request-Id")   // so the UI can show the id of a failed request
                .maxAge(3600);                    // browsers may cache the preflight answer for an hour
    }
}
