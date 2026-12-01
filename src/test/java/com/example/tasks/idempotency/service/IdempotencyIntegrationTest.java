package com.example.tasks.idempotency.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.TaskFixtures;
import com.example.tasks.support.TestTokens;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Real Postgres, real transactions: the idempotency invariants. Every test uses fresh owners. */
@Epic("Task service")
@Feature("Idempotency")
@AutoConfigureMockMvc
class IdempotencyIntegrationTest extends AbstractIntegrationTest {

    private static final String KEY_HEADER = "Idempotency-Key";
    private static final String REPLAYED = "Idempotent-Replayed";
    private static final int THREADS = 8;

    @Autowired MockMvc mvc;

    @Autowired JsonMapper json;

    @Autowired JdbcTemplate jdbc;

    @Autowired IdempotencyService service;

    private final List<String> users = new ArrayList<>();

    private String newUser() {
        String sub = "user-" + UUID.randomUUID();
        users.add(sub);
        return sub;
    }

    // The container is shared; keep it tidy for other classes
    @AfterEach
    void removeCreatedData() {
        for (String sub : users) {
            jdbc.update("DELETE FROM task WHERE owner_id = ?", sub);
            jdbc.update("DELETE FROM idempotency_key WHERE user_id = ?", sub);
            jdbc.update("DELETE FROM app_user WHERE id = ?", sub);
        }
    }

    private static MockHttpServletRequestBuilder create(String sub, UUID key, String body) {
        return post("/api/v1/tasks")
                .header(HttpHeaders.AUTHORIZATION, TaskFixtures.bearer(sub))
                .header(KEY_HEADER, key.toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private static String text(MvcResult result) {
        try {
            return result.getResponse().getContentAsString();
        } catch (java.io.UnsupportedEncodingException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private int taskCount(String sub) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM task WHERE owner_id = ?", Integer.class, sub);
    }

    private int keyRows(String sub) {
        return jdbc.queryForObject(
                "SELECT count(*) FROM idempotency_key WHERE user_id = ?", Integer.class, sub);
    }

    private String id(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString()).get("id").asString();
    }

    @Test
    void concurrentRequestsWithTheSameKeyCreateExactlyOneTask() throws Exception {
        String sub = newUser();
        UUID key = UUID.randomUUID();
        String body = "{\"title\":\"once\",\"categoryId\":1}";
        CountDownLatch ready = new CountDownLatch(THREADS);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        List<Future<MvcResult>> futures = new ArrayList<>();
        try {
            for (int index = 0; index < THREADS; index++) {
                futures.add(
                        pool.submit(() -> {
                            ready.countDown();
                            go.await();
                            return mvc.perform(create(sub, key, body)).andReturn();
                        }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<MvcResult> results = new ArrayList<>();
            for (Future<MvcResult> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }

            assertThat(results).hasSize(THREADS);
            assertThat(results)
                    .allSatisfy(
                            result -> assertThat(result.getResponse().getStatus()).isEqualTo(201));
            Set<String> ids = new java.util.HashSet<>();
            for (MvcResult result : results) {
                ids.add(id(result));
            }
            assertThat(ids).as("distinct task ids returned").hasSize(1);
            assertThat(results.stream().map(IdempotencyIntegrationTest::text).distinct())
                    .as("identical bodies")
                    .hasSize(1);
            assertThat(
                            results.stream()
                                    .map(result ->
                                            result.getResponse().getHeader(HttpHeaders.LOCATION))
                                    .distinct())
                    .hasSize(1);
            // Whoever claimed the key first executed; every other request must have been a replay
            assertThat(
                            results.stream()
                                    .filter(result ->
                                            result.getResponse().getHeader(REPLAYED) == null))
                    .as("non-replayed responses")
                    .hasSize(1);
            assertThat(
                            results.stream()
                                    .filter(result ->
                                            "true"
                                                    .equals(
                                                            result.getResponse()
                                                                    .getHeader(REPLAYED))))
                    .hasSize(THREADS - 1);
            assertThat(taskCount(sub)).isEqualTo(1);
            assertThat(keyRows(sub)).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void replayReturnsIdenticalStatusLocationEtagAndBody() throws Exception {
        String sub = newUser();
        UUID key = UUID.randomUUID();
        String body = "{\"title\":\"same\",\"description\":\"d\"}";

        MvcResult first =
                mvc.perform(create(sub, key, body)).andExpect(status().isCreated()).andReturn();
        // Same content, different key order and whitespace: still the same parsed request
        MvcResult second =
                mvc.perform(create(sub, key, "{ \"description\":\"d\", \"title\":\"same\" }"))
                        .andExpect(status().isCreated())
                        .andReturn();

        assertThat(first.getResponse().getHeader(REPLAYED)).isNull();
        assertThat(second.getResponse().getHeader(REPLAYED)).isEqualTo("true");
        assertThat(second.getResponse().getHeader(HttpHeaders.LOCATION))
                .isEqualTo(first.getResponse().getHeader(HttpHeaders.LOCATION));
        assertThat(second.getResponse().getHeader(HttpHeaders.ETAG))
                .isEqualTo(first.getResponse().getHeader(HttpHeaders.ETAG));
        assertThat(second.getResponse().getContentAsString())
                .isEqualTo(first.getResponse().getContentAsString());
        assertThat(second.getResponse().getContentType())
                .startsWith(MediaType.APPLICATION_JSON_VALUE);
        assertThat(taskCount(sub)).isEqualTo(1);
    }

    @Test
    void sameKeyWithDifferentBodyIs422AndCreatesNothingMore() throws Exception {
        String sub = newUser();
        UUID key = UUID.randomUUID();
        mvc.perform(create(sub, key, "{\"title\":\"a\"}")).andExpect(status().isCreated());

        mvc.perform(create(sub, key, "{\"title\":\"b\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        assertThat(taskCount(sub)).isEqualTo(1);
        assertThat(keyRows(sub)).isEqualTo(1);
    }

    @Test
    void failedValidationLeavesNoKeyAndACorrectedRetryWithTheSameKeySucceeds() throws Exception {
        String sub = newUser();
        UUID key = UUID.randomUUID();
        String past = Instant.now().minus(Duration.ofDays(1)).toString();
        String future = Instant.now().plus(Duration.ofDays(1)).toString();

        mvc.perform(create(sub, key, "{\"title\":\"t\",\"dueDate\":\"" + past + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DUE_DATE"));
        assertThat(keyRows(sub)).as("key row after rolled-back attempt").isZero();
        assertThat(taskCount(sub)).isZero();

        MvcResult retry =
                mvc.perform(create(sub, key, "{\"title\":\"t\",\"dueDate\":\"" + future + "\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();
        assertThat(retry.getResponse().getHeader(REPLAYED)).isNull();
        assertThat(taskCount(sub)).isEqualTo(1);
        assertThat(keyRows(sub)).isEqualTo(1);
    }

    @Test
    void unknownCategoryAlsoLeavesNoKeyRow() throws Exception {
        String sub = newUser();

        mvc.perform(create(sub, UUID.randomUUID(), "{\"title\":\"t\",\"categoryId\":9999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));

        assertThat(keyRows(sub)).isZero();
    }

    @Test
    void sameKeyForTwoUsersIsIndependent() throws Exception {
        String alice = newUser();
        String bob = newUser();
        UUID key = UUID.randomUUID();
        String body = "{\"title\":\"shared key\"}";

        MvcResult aliceResult =
                mvc.perform(create(alice, key, body)).andExpect(status().isCreated()).andReturn();
        MvcResult bobResult =
                mvc.perform(create(bob, key, body)).andExpect(status().isCreated()).andReturn();

        assertThat(bobResult.getResponse().getHeader(REPLAYED)).isNull();
        assertThat(id(aliceResult)).isNotEqualTo(id(bobResult));
        assertThat(taskCount(alice)).isEqualTo(1);
        assertThat(taskCount(bob)).isEqualTo(1);
    }

    @Test
    void replayAfterTheTaskWasDeletedStillReturnsTheStoredBody() throws Exception {
        String sub = newUser();
        UUID key = UUID.randomUUID();
        String body = "{\"title\":\"short lived\"}";
        MvcResult first =
                mvc.perform(create(sub, key, body)).andExpect(status().isCreated()).andReturn();
        String taskId = id(first);
        String auth = TaskFixtures.bearer(sub);
        mvc.perform(delete("/api/v1/tasks/" + taskId).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/tasks/" + taskId).header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(status().isNotFound());

        MvcResult replay =
                mvc.perform(create(sub, key, body)).andExpect(status().isCreated()).andReturn();

        assertThat(replay.getResponse().getHeader(REPLAYED)).isEqualTo("true");
        assertThat(replay.getResponse().getContentAsString())
                .isEqualTo(first.getResponse().getContentAsString());
        assertThat(taskCount(sub)).as("no task is re-created").isZero();
    }

    @Test
    void missingOrMalformedKeyIsRejectedAndCreatesNothing() throws Exception {
        String sub = newUser();
        String auth = TaskFixtures.bearer(sub);

        mvc.perform(
                        post("/api/v1/tasks")
                                .header(HttpHeaders.AUTHORIZATION, auth)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"t\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        mvc.perform(
                        post("/api/v1/tasks")
                                .header(HttpHeaders.AUTHORIZATION, auth)
                                .header(KEY_HEADER, "nope")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"t\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertThat(taskCount(sub)).isZero();
        assertThat(keyRows(sub)).isZero();
    }

    @Test
    void nulInJwtNameFallsBackAndTheTaskIsCreated() throws Exception {
        String sub = newUser();
        String token =
                TestTokens.signedWithTestKey(
                        TestTokens.claims(sub, Duration.ofHours(1))
                                .claim("name", "Al\u0000ice")
                                .claim("preferred_username", "alice")
                                .build());

        JsonNode created =
                json.readTree(
                        mvc.perform(
                                        post("/api/v1/tasks")
                                                .header(
                                                        HttpHeaders.AUTHORIZATION,
                                                        "Bearer " + token)
                                                .header(KEY_HEADER, UUID.randomUUID().toString())
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content("{\"title\":\"t\"}"))
                                .andExpect(status().isCreated())
                                .andReturn()
                                .getResponse()
                                .getContentAsString());

        assertThat(created.get("ownerName").asString()).isEqualTo("alice");
    }

    @Test
    void expiredRowWithADifferentBodyIsTakenOverAndCreatesANewTask() throws Exception {
        String sub = newUser();
        UUID key = UUID.randomUUID();
        insertKey(sub, key, Instant.now().minus(Duration.ofHours(1)));

        MvcResult result =
                mvc.perform(create(sub, key, "{\"title\":\"after ttl\"}"))
                        .andExpect(status().isCreated())
                        .andReturn();

        assertThat(result.getResponse().getHeader(REPLAYED)).isNull();
        assertThat(taskCount(sub)).isEqualTo(1);
        assertThat(keyRows(sub)).isEqualTo(1);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT expires_at > now() AND response_status = 201 FROM idempotency_key WHERE user_id = ?",
                                Boolean.class,
                                sub))
                .as("row refreshed by the take-over")
                .isTrue();
        // The new claim is a normal live one: a repeat replays it
        mvc.perform(create(sub, key, "{\"title\":\"after ttl\"}"))
                .andExpect(status().isCreated())
                .andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                                .string(REPLAYED, "true"));
    }

    @Test
    void liveRowStillConflictsInsteadOfBeingTakenOver() throws Exception {
        String sub = newUser();
        UUID key = UUID.randomUUID();
        insertKey(sub, key, Instant.now().plus(Duration.ofHours(1)));

        mvc.perform(create(sub, key, "{\"title\":\"x\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));

        assertThat(taskCount(sub)).isZero();
        assertThat(
                        jdbc.queryForObject(
                                "SELECT request_hash FROM idempotency_key WHERE user_id = ?",
                                String.class,
                                sub))
                .isEqualTo("h");
    }

    @Test
    void cleanupDeletesOnlyExpiredKeys() {
        String sub = newUser();
        UUID expired = UUID.randomUUID();
        UUID alive = UUID.randomUUID();
        insertKey(sub, expired, Instant.now().minus(Duration.ofHours(1)));
        insertKey(sub, alive, Instant.now().plus(Duration.ofHours(1)));

        int deleted = service.deleteExpired();

        assertThat(deleted).isGreaterThanOrEqualTo(1);
        assertThat(
                        jdbc.queryForList(
                                "SELECT key FROM idempotency_key WHERE user_id = ?",
                                UUID.class,
                                sub))
                .containsExactly(alive);
    }

    private void insertKey(String sub, UUID key, Instant expiresAt) {
        jdbc.update(
                "INSERT INTO idempotency_key (user_id, key, request_hash, response_status, created_at, expires_at)"
                        + " VALUES (?, ?, 'h', 201, now(), ?)",
                sub,
                key,
                Timestamp.from(expiresAt));
    }
}
