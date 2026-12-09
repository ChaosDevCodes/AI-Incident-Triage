package com.incidenttriage.support;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces the Ollama embedding and chat models with deterministic fakes. @Primary wins over the auto-configured ones. */
@TestConfiguration(proxyBeanMethods = false)
public class FakeAiTestConfig {

    @Bean
    @Primary
    EmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel();
    }

    /** Declared with its concrete type so tests can inject it and switch modes. */
    @Bean
    @Primary
    StubChatModel stubChatModel() {
        return new StubChatModel();
    }
}
