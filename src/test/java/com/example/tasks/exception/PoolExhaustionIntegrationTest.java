package com.example.tasks.exception;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.TaskFixtures;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.sql.Connection;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Timeouts are effective: a saturated pool fails fast with a clean 503, a slow JPA statement is
 * cancelled.
 */
@AutoConfigureMockMvc
@TestPropertySource(
        properties = {
            "spring.datasource.hikari.maximum-pool-size=2",
            "spring.datasource.hikari.connection-timeout=1000",
            "spring.jpa.properties.jakarta.persistence.query.timeout=500"
        })
class PoolExhaustionIntegrationTest extends AbstractIntegrationTest {

    private static final long CONNECTION_TIMEOUT_MS = 1000;

    @Autowired MockMvc mvc;

    @Autowired DataSource dataSource;

    @Autowired JsonMapper json;

    @Autowired TransactionTemplate tx;

    @PersistenceContext EntityManager em;

    @Test
    void jpaQueryTimeoutCancelsASlowStatement() {
        long start = System.nanoTime();
        assertThatThrownBy(() ->
                        tx.executeWithoutResult(status ->
                                em.createNativeQuery("select pg_sleep(10)").getSingleResult()))
                .hasStackTraceContaining("canceling statement due to user request");
        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .isBetween(Duration.ofMillis(400), Duration.ofSeconds(3));
    }

    @Test
    void exhaustedPoolAnswers503WithinConnectionTimeoutAndRecoversWhenReleased() throws Exception {
        String auth = TaskFixtures.bearer("pool-user");
        List<Connection> held = new ArrayList<>();
        try {
            for (int index = 0; index < 2; index++) {
                held.add(dataSource.getConnection());
            }

            long start = System.nanoTime();
            MvcResult result =
                    mvc.perform(get("/api/v1/tasks").header(HttpHeaders.AUTHORIZATION, auth))
                            .andExpect(status().isServiceUnavailable())
                            .andReturn();
            Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

            assertThat(elapsed.toMillis())
                    .isBetween(CONNECTION_TIMEOUT_MS - 100, CONNECTION_TIMEOUT_MS + 1500);
            assertThat(result.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
            assertThat(result.getResponse().getContentType())
                    .startsWith("application/problem+json");
            var problem = json.readTree(result.getResponse().getContentAsString());
            assertThat(problem.get("code").asString()).isEqualTo("SERVICE_UNAVAILABLE");
            assertThat(problem.get("status").asInt()).isEqualTo(503);
            // no pool name, SQL state or exception text in the body
            assertThat(result.getResponse().getContentAsString())
                    .doesNotContain("Hikari", "SQL", "Exception");

            // writes go through the idempotency claim and a different transaction entry point
            mvc.perform(
                            post("/api/v1/tasks")
                                    .header(HttpHeaders.AUTHORIZATION, auth)
                                    .header("Idempotency-Key", UUID.randomUUID().toString())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"title\":\"x\"}"))
                    .andExpect(status().isServiceUnavailable());
        } finally {
            for (Connection connection : held) {
                connection.close();
            }
        }

        mvc.perform(get("/api/v1/tasks").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isOk());
    }
}
