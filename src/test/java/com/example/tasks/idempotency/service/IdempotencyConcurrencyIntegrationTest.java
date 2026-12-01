package com.example.tasks.idempotency.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.TaskFixtures;
import com.example.tasks.task.api.CreateTaskRequest;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * A "holder" transaction keeps a claimed key open while a second HTTP request arrives for the same
 * key. The short JDBC query timeout is set for this class only (own Spring context), so other
 * classes are unaffected.
 */
@Epic("Task service")
@Feature("Idempotency")
@Story("Concurrent requests with one key")
@AutoConfigureMockMvc
@TestPropertySource(properties = "spring.jdbc.template.query-timeout=2s")
class IdempotencyConcurrencyIntegrationTest extends AbstractIntegrationTest {

    private static final String BODY = "{\"title\":\"held\"}";
    private static final CreateTaskRequest REQUEST =
            new CreateTaskRequest("held", null, null, null);

    @Autowired MockMvc mvc;

    @Autowired IdempotencyService service;

    @Autowired PlatformTransactionManager txManager;

    @Autowired JdbcTemplate jdbc;

    private final String sub = "user-" + UUID.randomUUID();
    private final UUID key = UUID.randomUUID();

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM task WHERE owner_id = ?", sub);
        jdbc.update("DELETE FROM idempotency_key WHERE user_id = ?", sub);
        jdbc.update("DELETE FROM app_user WHERE id = ?", sub);
    }

    private static final class HolderRollback extends RuntimeException {
        private static final long serialVersionUID = 1L;

        HolderRollback() {
            super("test rollback", null, false, false);
        }
    }

    /** Claims the key in an open transaction; {@link #commit} or {@link #rollback} ends it. */
    private final class Holder {
        private final CountDownLatch claimed = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private volatile boolean commit;
        private final CompletableFuture<Void> done;

        Holder(Object request) {
            done =
                    CompletableFuture.runAsync(() ->
                            new TransactionTemplate(txManager)
                                    .executeWithoutResult(tx ->
                                            service.execute(
                                                    sub,
                                                    key,
                                                    request,
                                                    () -> {
                                                        claimed.countDown();
                                                        await(release);
                                                        if (!commit) {
                                                            throw new HolderRollback();
                                                        }
                                                        return new IdempotentResult(
                                                                201,
                                                                Map.of(
                                                                        "Location",
                                                                        "/api/v1/tasks/held"),
                                                                Map.of("id", "held"),
                                                                null);
                                                    })));
            assertThat(await(claimed)).as("holder claimed the key").isTrue();
        }

        void commit() {
            commit = true;
            release.countDown();
            done.join();
        }

        void rollback() {
            commit = false;
            release.countDown();
            try {
                done.join();
            } catch (CompletionException exception) {
                assertThat(exception.getCause()).isInstanceOf(HolderRollback.class);
            }
        }
    }

    private static boolean await(CountDownLatch latch) {
        try {
            return latch.await(30, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    private MockHttpServletRequestBuilder create(String body) {
        return post("/api/v1/tasks")
                .header(HttpHeaders.AUTHORIZATION, TaskFixtures.bearer(sub))
                .header("Idempotency-Key", key.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private CompletableFuture<MvcResult> secondRequest(String body) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return mvc.perform(create(body)).andReturn();
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
        });
    }

    /** True once Postgres reports a backend blocked on a lock inside the claim statement. */
    private boolean claimIsBlockedInDatabase() {
        Integer count =
                jdbc.queryForObject(
                        "SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock'"
                                + " AND query LIKE 'INSERT INTO idempotency_key%'",
                        Integer.class);
        return count != null && count > 0;
    }

    /** Proves the second request is really waiting on the holder, not just slow or not started. */
    private void awaitBlocked(CompletableFuture<MvcResult> second) throws InterruptedException {
        // Upper bound only: a cold first request on a slow CI runner can take seconds to reach the
        // database.
        Awaitility.await()
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(25))
                .untilAsserted(() -> {
                    assertThat(second).as("second request returned before blocking").isNotDone();
                    assertThat(claimIsBlockedInDatabase())
                            .as("second request blocked on the claim")
                            .isTrue();
                });
        assertThat(second).isNotDone();
    }

    private int taskCount() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM task WHERE owner_id = ?", Integer.class, sub);
    }

    private int keyRows() {
        return jdbc.queryForObject(
                "SELECT count(*) FROM idempotency_key WHERE user_id = ?", Integer.class, sub);
    }

    @Test
    void secondRequestBlocksUntilHolderCommitsThenReplaysItsResponse() throws Exception {
        Holder holder = new Holder(REQUEST);
        CompletableFuture<MvcResult> second = secondRequest(BODY);
        awaitBlocked(second);

        holder.commit();
        MvcResult result = second.get(10, TimeUnit.SECONDS);

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(result.getResponse().getContentAsString()).isEqualTo("{\"id\":\"held\"}");
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION))
                .isEqualTo("/api/v1/tasks/held");
        assertThat(taskCount()).as("second request created nothing").isZero();
        assertThat(keyRows()).isEqualTo(1);
    }

    @Test
    void secondRequestWithDifferentBodyGets422AfterHolderCommits() throws Exception {
        Holder holder = new Holder(REQUEST);
        CompletableFuture<MvcResult> second = secondRequest("{\"title\":\"different\"}");
        awaitBlocked(second);

        holder.commit();
        MvcResult result = second.get(10, TimeUnit.SECONDS);

        assertThat(result.getResponse().getStatus()).isEqualTo(422);
        assertThat(result.getResponse().getContentAsString()).contains("IDEMPOTENCY_KEY_REUSED");
        assertThat(taskCount()).isZero();
    }

    @Test
    void secondRequestWinsTheClaimWhenHolderRollsBack() throws Exception {
        Holder holder = new Holder(REQUEST);
        CompletableFuture<MvcResult> second = secondRequest(BODY);
        awaitBlocked(second);

        holder.rollback();
        MvcResult result = second.get(10, TimeUnit.SECONDS);

        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(result.getResponse().getHeader("Idempotent-Replayed")).isNull();
        assertThat(taskCount()).isEqualTo(1);
        assertThat(keyRows()).isEqualTo(1);
    }

    @Test
    void waitingLongerThanTheQueryTimeoutIs409InProgressWithRetryAfter() throws Exception {
        Holder holder = new Holder(REQUEST);
        long start = System.nanoTime();
        CompletableFuture<MvcResult> second = secondRequest(BODY);
        awaitBlocked(second);

        MvcResult result;
        try {
            result = second.get(15, TimeUnit.SECONDS);
        } catch (Exception exception) {
            holder.rollback();
            throw exception;
        }
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        assertThat(elapsedMs)
                .as("really waited for the 2s query timeout")
                .isGreaterThanOrEqualTo(1800);
        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(result.getResponse().getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
        assertThat(result.getResponse().getContentAsString())
                .contains("\"code\":\"IDEMPOTENCY_IN_PROGRESS\"");
        assertThat(taskCount()).isZero();

        // The timed-out transaction rolled back cleanly: once the holder commits, the same key
        // replays
        holder.commit();
        MvcResult retry = mvc.perform(create(BODY)).andReturn();
        assertThat(retry.getResponse().getStatus()).isEqualTo(201);
        assertThat(retry.getResponse().getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(keyRows()).isEqualTo(1);
    }
}
