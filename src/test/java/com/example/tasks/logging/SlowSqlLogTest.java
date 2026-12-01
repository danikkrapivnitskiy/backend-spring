package com.example.tasks.logging;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.LogCapture;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

/** The threshold is the single app property; the test lowers it to 100 ms. */
@TestPropertySource(properties = "app.observability.slow-sql-ms=100")
@Transactional
class SlowSqlLogTest extends AbstractIntegrationTest {

    private static final String SLOW_LOGGER = "org.hibernate.SQL_SLOW";

    @PersistenceContext EntityManager em;

    @Autowired JdbcClient jdbc;

    @Test
    void hibernateLogsStatementsSlowerThanTheConfiguredThreshold() {
        try (LogCapture logs = LogCapture.of(SLOW_LOGGER)) {
            em.createNativeQuery("select pg_sleep(0.3)::text").getResultList();

            assertThat(logs.events())
                    .singleElement()
                    .satisfies(event -> {
                        assertThat(event.getFormattedMessage())
                                .contains("Slow query took")
                                .contains("pg_sleep(0.3)");
                        assertThat(event.getLevel().toString()).isEqualTo("INFO");
                    });
        }
    }

    @Test
    void fastStatementsAreNotLogged() {
        try (LogCapture logs = LogCapture.of(SLOW_LOGGER)) {
            em.createNativeQuery("select 1").getResultList();

            assertThat(logs.events()).isEmpty();
        }
    }
}
