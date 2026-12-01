package com.helpmepatch.test;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * One Postgres container per test JVM. Spring caches the application context across
 * subclasses, so a per-class {@code @Container} would be stopped while the cached
 * context still points at it.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@ActiveProfiles("test")
public abstract class PostgresIT {
    static final PostgreSQLContainer<?> PG = startPostgres();

    private static PostgreSQLContainer<?> startPostgres() {
        try {
            PostgreSQLContainer<?> container = new PostgreSQLContainer<>("postgres:16-alpine")
                .withDatabaseName("helpmepatch")
                .withUsername("helpmepatch")
                .withPassword("helpmepatch");
            container.start();
            return container;
        } catch (RuntimeException e) {
            return null;
        }
    }

    @DynamicPropertySource
    static void props(DynamicPropertyRegistry r) {
        if (PG != null) {
            r.add("spring.datasource.url", PG::getJdbcUrl);
            r.add("spring.datasource.username", PG::getUsername);
            r.add("spring.datasource.password", PG::getPassword);
        }
        r.add("helpmepatch.jwt.secret", () -> "test-secret-0123456789abcdef0123456789abcdef");
    }
}
