package com.incidenttriage.support;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/** Replaces the Ollama embedding model with the deterministic fake. @Primary wins over the auto-configured one. */
@TestConfiguration(proxyBeanMethods = false)
public class FakeAiTestConfig {

    @Bean
    @Primary
    EmbeddingModel fakeEmbeddingModel() {
        return new FakeEmbeddingModel();
    }
}
