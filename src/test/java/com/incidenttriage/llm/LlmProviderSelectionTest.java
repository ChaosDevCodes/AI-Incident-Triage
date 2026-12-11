package com.incidenttriage.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** {@code triage.llm.provider} picks exactly one LlmClient. */
class LlmProviderSelectionTest {

    @Configuration
    @EnableConfigurationProperties(LlmProviderProperties.class)
    @Import({SpringAiLlmClient.class, OpenAiCompatibleLlmClient.class, AnthropicLlmClient.class})
    static class Config {
        @Bean ChatModel chatModel() {
            return mock(ChatModel.class);
        }

        @Bean ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }

    private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class);

    @Test
    void ollamaIsTheDefault() {
        runner.run(ctx -> assertThat(ctx).hasSingleBean(LlmClient.class).hasSingleBean(SpringAiLlmClient.class));
    }

    @Test
    void openAiIsSelectedByProperty() {
        runner.withPropertyValues("triage.llm.provider=openai").run(ctx ->
                assertThat(ctx).hasSingleBean(LlmClient.class).hasSingleBean(OpenAiCompatibleLlmClient.class));
    }

    @Test
    void anthropicIsSelectedByPropertyAndNeedsAKey() {
        runner.withPropertyValues("triage.llm.provider=anthropic", "triage.llm.api-key=k").run(ctx ->
                assertThat(ctx).hasSingleBean(LlmClient.class).hasSingleBean(AnthropicLlmClient.class));
        runner.withPropertyValues("triage.llm.provider=anthropic").run(ctx -> assertThat(ctx).hasFailed());
    }
}
