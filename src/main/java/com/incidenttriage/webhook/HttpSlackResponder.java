package com.incidenttriage.webhook;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Posts to Slack's response_url. The URL comes from the request, so it is only used if it is an https URL on
 * {@code hooks.slack.com}: otherwise a forged request could make this server call any address (SSRF).
 */
@Component
public class HttpSlackResponder implements SlackResponder {

    private static final Logger log = LoggerFactory.getLogger(HttpSlackResponder.class);

    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper mapper;

    public HttpSlackResponder(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    static boolean isAllowed(String responseUrl) {
        try {
            URI uri = URI.create(responseUrl);
            return "https".equals(uri.getScheme()) && "hooks.slack.com".equals(uri.getHost()) && uri.getUserInfo() == null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    @Override
    public void respond(String responseUrl, Map<String, Object> message) {
        if (responseUrl == null || !isAllowed(responseUrl)) {
            log.warn("Refusing to post to a response_url that is not on hooks.slack.com");
            return;
        }
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(responseUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(message))).build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() >= 300) {
                log.warn("Slack answered {} to the delayed response", response.statusCode());
            }
        } catch (JsonProcessingException e) {
            log.warn("Could not serialize the Slack message: {}", e.toString());
        } catch (IOException e) {
            log.warn("Could not reach Slack: {}", e.toString());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
