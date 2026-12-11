package com.incidenttriage.llm;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Which model answers triage questions. Embeddings always stay on local Ollama (the stored vectors must keep one
 * dimension), so only the chat model is pluggable.
 *
 * @param provider       {@code ollama} (default, local), {@code openai} (any OpenAI-compatible server) or {@code anthropic}
 * @param model          model name; empty = a sensible default for the provider
 * @param baseUrl        API root; empty = the provider's public API
 * @param apiKey         secret for hosted providers; never logged
 * @param jsonMode       ask OpenAI-compatible servers for a JSON object (turn off if the server rejects it)
 * @param timeoutSeconds per request
 * @param maxTokens      reply size cap (Anthropic requires one)
 */
@ConfigurationProperties(prefix = "triage.llm")
public record LlmProviderProperties(@DefaultValue("ollama") String provider,
                                    @DefaultValue("") String model,
                                    @DefaultValue("") String baseUrl,
                                    @DefaultValue("") String apiKey,
                                    @DefaultValue("true") boolean jsonMode,
                                    @DefaultValue("60") int timeoutSeconds,
                                    @DefaultValue("1024") int maxTokens) {
}
