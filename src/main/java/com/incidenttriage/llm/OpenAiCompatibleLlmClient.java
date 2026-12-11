package com.incidenttriage.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** {@code triage.llm.provider=openai}: OpenAI, or any server speaking {@code /chat/completions} (vLLM, LM Studio, ...). */
@Component
@ConditionalOnProperty(name = "triage.llm.provider", havingValue = "openai")
public class OpenAiCompatibleLlmClient extends HttpJsonLlmClient {

    static final String DEFAULT_URL = "https://api.openai.com/v1";
    static final String DEFAULT_MODEL = "gpt-4o-mini";

    private final LlmProviderProperties properties;

    public OpenAiCompatibleLlmClient(LlmProviderProperties properties, ObjectMapper mapper) {
        super(mapper, properties.timeoutSeconds());
        this.properties = properties;
    }

    @Override
    public String complete(String systemPrompt, String userPrompt) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", properties.model().isBlank() ? DEFAULT_MODEL : properties.model());
        body.put("temperature", 0.1);
        body.put("max_tokens", properties.maxTokens());
        body.put("messages", List.of(Map.of("role", "system", "content", systemPrompt),
                Map.of("role", "user", "content", userPrompt)));
        if (properties.jsonMode()) {
            body.put("response_format", Map.of("type", "json_object"));
        }
        String base = trimSlash(properties.baseUrl().isBlank() ? DEFAULT_URL : properties.baseUrl());
        Map<String, String> headers = properties.apiKey().isBlank()
                ? Map.of() : Map.of("Authorization", "Bearer " + properties.apiKey());
        JsonNode reply = post(base + "/chat/completions", headers, body);
        JsonNode content = reply.path("choices").path(0).path("message").path("content");
        return content.isTextual() ? content.asText() : null;
    }
}
