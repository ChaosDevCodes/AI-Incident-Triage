package com.incidenttriage.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;

/**
 * Shared plumbing for chat models reached over plain HTTP + JSON. Any failure becomes {@link LlmUnavailableException}.
 * Error messages carry the HTTP status only: a provider's error body can echo parts of the prompt.
 */
abstract class HttpJsonLlmClient implements LlmClient {

    private final HttpClient client;
    private final ObjectMapper mapper;
    private final Duration timeout;

    HttpJsonLlmClient(ObjectMapper mapper, int timeoutSeconds) {
        this.mapper = mapper;
        this.timeout = Duration.ofSeconds(timeoutSeconds);
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    final JsonNode post(String url, Map<String, String> headers, Object body) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(timeout)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)));
            headers.forEach(request::header);
            HttpResponse<String> response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() / 100 != 2) {
                throw new LlmUnavailableException("The language model call failed: HTTP " + response.statusCode(), null);
            }
            return mapper.readTree(response.body());
        } catch (IOException e) {
            throw new LlmUnavailableException("The language model call failed: " + e.getClass().getSimpleName(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmUnavailableException("The language model call was interrupted", e);
        } catch (IllegalArgumentException e) {
            throw new LlmUnavailableException("The language model URL is invalid", e);
        }
    }

    static String trimSlash(String url) {
        return url.replaceAll("/+$", "");
    }
}
