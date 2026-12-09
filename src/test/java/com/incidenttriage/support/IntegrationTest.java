package com.incidenttriage.support;

import com.incidenttriage.PgVectorTestContainerConfig;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

/**
 * One annotation for all integration tests: full app + real pgvector Postgres (Testcontainers) + fake AI beans.
 * Using the same annotation everywhere lets Spring cache and reuse a single context and a single container.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@SpringBootTest
@AutoConfigureMockMvc
@Import({PgVectorTestContainerConfig.class, FakeAiTestConfig.class})
public @interface IntegrationTest {
}
