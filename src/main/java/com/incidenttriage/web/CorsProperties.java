package com.incidenttriage.web;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound from {@code triage.cors.*}: which browser origins may call the API. The default is the Angular dev server
 * only. Anything else must be listed explicitly, so a deployed UI is an opt-in and never "allow everything".
 */
@ConfigurationProperties(prefix = "triage.cors")
public record CorsProperties(@DefaultValue("http://localhost:4200") List<String> allowedOrigins) {
}
