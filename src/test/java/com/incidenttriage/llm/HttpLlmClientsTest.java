package com.incidenttriage.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The OpenAI-compatible and Anthropic clients against a real local HTTP server that plays the provider. */
class HttpLlmClientsTest {

    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;
    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<com.sun.net.httpserver.Headers> headers = new AtomicReference<>();
    private volatile int status = 200;
    private volatile String reply = "{}";

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            path.set(exchange.getRequestURI().getPath());
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            headers.set(exchange.getRequestHeaders());
            byte[] bytes = reply.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private LlmProviderProperties props(String model, String key, boolean json) {
        return new LlmProviderProperties("x", model, url() + "/", key, json, 5, 256);
    }

    @Test
    void openAiClientSendsAChatCompletionAndReadsTheMessage() throws Exception {
        reply = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"ok\\\":true}\"}}]}";

        String result = new OpenAiCompatibleLlmClient(props("my-model", "sk-test", true), mapper).complete("SYS", "USER");

        assertThat(result).isEqualTo("{\"ok\":true}");
        assertThat(path.get()).isEqualTo("/chat/completions");
        assertThat(headers.get().getFirst("Authorization")).isEqualTo("Bearer sk-test");
        JsonNode sent = mapper.readTree(body.get());
        assertThat(sent.path("model").asText()).isEqualTo("my-model");
        assertThat(sent.path("messages").path(0).path("role").asText()).isEqualTo("system");
        assertThat(sent.path("messages").path(1).path("content").asText()).isEqualTo("USER");
        assertThat(sent.path("response_format").path("type").asText()).isEqualTo("json_object");
    }

    @Test
    void openAiClientWorksWithoutAKeyAndWithoutJsonMode() throws Exception {
        reply = "{\"choices\":[{\"message\":{\"content\":\"hi\"}}]}";

        new OpenAiCompatibleLlmClient(props("", "", false), mapper).complete("s", "u");

        assertThat(headers.get().getFirst("Authorization")).isNull();
        JsonNode sent = mapper.readTree(body.get());
        assertThat(sent.path("model").asText()).isEqualTo(OpenAiCompatibleLlmClient.DEFAULT_MODEL);
        assertThat(sent.has("response_format")).isFalse();
    }

    @Test
    void anthropicClientSendsAMessagesRequestAndJoinsTheTextBlocks() throws Exception {
        reply = "{\"content\":[{\"type\":\"text\",\"text\":\"{\\\"a\\\":\"},{\"type\":\"text\",\"text\":\"1}\"}]}";

        String result = new AnthropicLlmClient(props("", "key-1", true), mapper).complete("SYS", "USER");

        assertThat(result).isEqualTo("{\"a\":1}");
        assertThat(path.get()).isEqualTo("/v1/messages");
        assertThat(headers.get().getFirst("X-api-key")).isEqualTo("key-1");
        assertThat(headers.get().getFirst("Anthropic-version")).isEqualTo("2023-06-01");
        JsonNode sent = mapper.readTree(body.get());
        assertThat(sent.path("system").asText()).isEqualTo("SYS");
        assertThat(sent.path("max_tokens").asInt()).isEqualTo(256);
        assertThat(sent.path("model").asText()).isEqualTo(AnthropicLlmClient.DEFAULT_MODEL);
        assertThat(sent.path("messages").path(0).path("content").asText()).isEqualTo("USER");
    }

    @Test
    void anthropicNeedsAKey() {
        assertThatThrownBy(() -> new AnthropicLlmClient(props("", "", true), mapper))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("api-key");
    }

    @Test
    void httpErrorsBecomeLlmUnavailableWithoutLeakingTheBody() {
        status = 500;
        reply = "{\"error\":\"echoes your secret prompt\"}";

        assertThatThrownBy(() -> new OpenAiCompatibleLlmClient(props("m", "k", true), mapper).complete("s", "u"))
                .isInstanceOf(LlmUnavailableException.class)
                .hasMessageContaining("HTTP 500").hasMessageNotContaining("secret prompt");
    }

    @Test
    void anUnreachableServerBecomesLlmUnavailable() {
        server.stop(0);

        assertThatThrownBy(() -> new OpenAiCompatibleLlmClient(props("m", "k", true), mapper).complete("s", "u"))
                .isInstanceOf(LlmUnavailableException.class);
    }

    @Test
    void anUnexpectedReplyShapeGivesNullForTheParserToReject() {
        reply = "{\"unexpected\":true}";

        assertThat(new OpenAiCompatibleLlmClient(props("m", "k", true), mapper).complete("s", "u")).isNull();
        assertThat(new AnthropicLlmClient(props("m", "k", true), mapper).complete("s", "u")).isNull();
    }
}
