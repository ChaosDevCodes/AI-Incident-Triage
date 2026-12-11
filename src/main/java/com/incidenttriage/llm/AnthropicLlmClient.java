package com.incidenttriage.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** {@code triage.llm.provider=anthropic}: the Anthropic Messages API. Needs {@code triage.llm.api-key}. */
@Component
@ConditionalOnProperty(name = "triage.llm.provider", havingValue = "anthropic")
public class AnthropicLlmClient extends HttpJsonLlmClient {

    static final String DEFAULT_URL = "https://api.anthropic.com";
    static final String DEFAULT_MODEL = "claude-haiku-5-5";

    private final LlmProviderProperties properties;

    public AnthropicLlmClient(LlmProviderProperties properties, ObjectMapper mapper) {
        super(mapper, properties.timeoutSeconds());
        if (properties.apiKey().isBlank()) {
            throw new IllegalStateException("triage.llm.provider=anthropic needs triage.llm.api-key (TRIAGE_LLM_API_KEY)");
        }
        this.properties = properties;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.model().isBlank() ? DEFAULT_MODEL : properties.model());
        body.put("max_tokens", properties.maxTokens());
        body.put("temperature", 0.1);
        body.put("system", systemPrompt);
        body.put("messages", List.of(Map.of("role", "user", "content", userPrompt)));
        String base = trimSlash(properties.baseUrl().isBlank() ? DEFAULT_URL : properties.baseUrl());
        JsonNode reply = post(base + "/v1/messages",
                Map.of("x-api-key", properties.apiKey(), "anthropic-version", "2023-06-01"), body);
        StringBuilder text = new StringBuilder();
        for (JsonNode block : reply.path("content")) {
            if ("text".equals(block.path("type").asText())) {
                text.append(block.path("text").asText());
            }
        }
        return text.isEmpty() ? null : text.toString();
    }
}
