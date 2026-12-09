package com.incidenttriage;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Starts a real Postgres + pgvector container for tests.
 * <p>
 * {@code @ServiceConnection} makes Spring Boot point the DataSource at this container automatically,
 * so no JDBC URL needs to be configured in test properties.
 * Testing against the real database (not H2) matters because pgvector is Postgres-specific.
 */
@TestConfiguration(proxyBeanMethods = false)
public class PgVectorTestContainerConfig {

    @Bean
    @ServiceConnection
    PostgreSQLContainer<?> pgvector() {
        return new PostgreSQLContainer<>(
                DockerImageName.parse("pgvector/pgvector:pg16").asCompatibleSubstituteFor("postgres"));
    }
}
