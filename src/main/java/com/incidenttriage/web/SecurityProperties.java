package com.incidenttriage.web;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Optional API-key protection. Both empty (the default) keeps the open local demo.
 *
 * @param apiKey   when set, every {@code /api/**} call except webhooks must send it as {@code X-API-Key}
 * @param adminKey when set, {@code /api/admin/**} needs this key instead (the api key alone is then not enough)
 */
@ConfigurationProperties(prefix = "triage.security")
public record SecurityProperties(@DefaultValue("") String apiKey, @DefaultValue("") String adminKey) {

    public boolean enabled() {
        return !apiKey.isBlank() || !adminKey.isBlank();
    }
}
