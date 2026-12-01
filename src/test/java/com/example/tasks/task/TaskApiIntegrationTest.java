package com.example.tasks.task;

import static com.example.tasks.support.TaskFixtures.as;
import static com.example.tasks.support.TaskFixtures.postTask;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.TestTokens;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import jakarta.persistence.EntityManagerFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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

/** Whole stack against a real Postgres; every test uses fresh owners so data never collides. */
@Epic("Task service")
@Feature("Task API")
@AutoConfigureMockMvc
class TaskApiIntegrationTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    @Autowired JsonMapper json;

    @Autowired EntityManagerFactory emf;

    @Autowired JdbcTemplate jdbc;

    private static String newUser() {
        return "user-" + UUID.randomUUID();
    }

    private JsonNode body(MvcResult result) throws Exception {
        return json.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode createTask(String sub, String payload) throws Exception {
        MvcResult result =
                mvc.perform(
                                as(sub, postTask())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(payload))
                        .andExpect(status().isCreated())
                        .andReturn();
        return body(result);
    }

    private JsonNode createTask(String sub, String title, String dueDate, Integer categoryId)
            throws Exception {
        String due = dueDate == null ? "null" : "\"" + dueDate + "\"";
        return createTask(
                sub,
                "{\"title\":\""
                        + title
                        + "\",\"dueDate\":"
                        + due
                        + ",\"categoryId\":"
                        + categoryId
                        + "}");
    }

    private MvcResult patchStatus(String sub, String id, String status, String ifMatch)
            throws Exception {
        MockHttpServletRequestBuilder req =
                as(sub, patch("/api/v1/tasks/" + id + "/status"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + status + "\"}");
        if (ifMatch != null) {
            req.header(HttpHeaders.IF_MATCH, ifMatch);
        }
        return mvc.perform(req).andReturn();
    }

    // ---- create / read ----

    @Test
    void createUpsertsUserAndReturnsLocationEtagAndOwnerName() throws Exception {
        String sub = newUser();
        String token =
                TestTokens.signedWithTestKey(
                        TestTokens.claims(sub, java.time.Duration.ofHours(1))
                                .claim("name", "Alice A.")
                                .build());

        MvcResult result =
                mvc.perform(
                                postTask()
                                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"title\":\"Write docs\",\"categoryId\":1}"))
                        .andExpect(status().isCreated())
                        .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                        .andExpect(jsonPath("$.status").value("TODO"))
                        .andExpect(jsonPath("$.ownerId").value(sub))
                        .andExpect(jsonPath("$.ownerName").value("Alice A."))
                        .andExpect(jsonPath("$.categoryName").value("Work"))
                        .andReturn();

        String id = body(result).get("id").asString();
        assertThat(result.getResponse().getHeader(HttpHeaders.LOCATION))
                .isEqualTo("/api/v1/tasks/" + id);
        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM app_user WHERE id = ?", Integer.class, sub))
                .isEqualTo(1);
    }

    @Test
    void secondRequestRefreshesDisplayNameWithoutDuplicatingTheUser() throws Exception {
        String sub = newUser();
        for (String name : List.of("Old Name", "New Name")) {
            String token =
                    TestTokens.signedWithTestKey(
                            TestTokens.claims(sub, java.time.Duration.ofHours(1))
                                    .claim("name", name)
                                    .build());
            mvc.perform(
                            postTask()
                                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"title\":\"t\"}"))
                    .andExpect(status().isCreated());
        }

        assertThat(
                        jdbc.queryForList(
                                "SELECT display_name FROM app_user WHERE id = ?",
                                String.class,
                                sub))
                .containsExactly("New Name");
    }

    @Test
    void pastDueDateIs400AndUnknownCategoryIs404AndNothingIsStored() throws Exception {
        String sub = newUser();

        mvc.perform(
                        as(sub, postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"t\",\"dueDate\":\"2000-01-01T00:00:00Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DUE_DATE"));
        mvc.perform(
                        as(sub, postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"t\",\"categoryId\":999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CATEGORY_NOT_FOUND"));

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM task WHERE owner_id = ?", Integer.class, sub))
                .isZero();
    }

    @Test
    void absurdDueDateIs400NotAServerError() throws Exception {
        String sub = newUser();

        mvc.perform(
                        as(sub, postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"title\":\"t\",\"dueDate\":\"+999999999-12-31T23:59:59Z\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DUE_DATE"));

        assertThat(
                        jdbc.queryForObject(
                                "SELECT count(*) FROM task WHERE owner_id = ?", Integer.class, sub))
                .isZero();
    }

    @Test
    void pageWhoseOffsetOverflowsIs400InvalidPageRequest() throws Exception {
        mvc.perform(
                        as(newUser(), get("/api/v1/tasks"))
                                .param("page", "2147483647")
                                .param("size", "100"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("page"));
    }

    @Test
    void taskWithoutCategoryHasNullCategoryFields() throws Exception {
        String sub = newUser();
        String id = createTask(sub, "{\"title\":\"no category\"}").get("id").asString();

        mvc.perform(as(sub, get("/api/v1/tasks/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value((Object) null))
                .andExpect(jsonPath("$.categoryName").value((Object) null));
    }

    @Test
    void getByIdIssuesExactlyOnePreparedStatement() throws Exception {
        String sub = newUser();
        String id = createTask(sub, "t", null, 1).get("id").asString();
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();

        stats.clear();
        mvc.perform(as(sub, get("/api/v1/tasks/" + id))).andExpect(status().isOk());

        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
    }

    @Test
    void listStatementCountIsConstantRegardlessOfRowsAndCategories() throws Exception {
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        // Full page (size < rows): page query + count query. Page 1 of 3 rows vs 2 pages of 12 rows
        for (int rows : List.of(3, 12)) {
            String sub = newUser();
            for (int index = 0; index < rows; index++) {
                createTask(sub, "t" + index, null, 1 + index % 5);
            }
            stats.clear();
            mvc.perform(as(sub, get("/api/v1/tasks?size=2")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(rows))
                    .andExpect(jsonPath("$.items[0].categoryName").exists());
            assertThat(stats.getPrepareStatementCount()).as("rows=" + rows).isEqualTo(2);
        }
        // Short single page: Spring Data skips the count query, still no per-row statements
        String sub = newUser();
        for (int index = 0; index < 12; index++) {
            createTask(sub, "t" + index, null, 1 + index % 5);
        }
        stats.clear();
        mvc.perform(as(sub, get("/api/v1/tasks?size=50"))).andExpect(status().isOk());
        assertThat(stats.getPrepareStatementCount()).isEqualTo(1);
    }

    // ---- owner isolation ----

    @Test
    void anotherUserCannotSeeChangeOrDeleteTheTask() throws Exception {
        String alice = newUser();
        String bob = newUser();
        String id = createTask(alice, "alice's secret", null, null).get("id").asString();
        // Bob needs a task of his own so he exists as a user and the list is non-trivial
        createTask(bob, "bob's task", null, null);

        mvc.perform(as(bob, get("/api/v1/tasks/" + id)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TASK_NOT_FOUND"));
        assertThat(patchStatus(bob, id, "IN_PROGRESS", null).getResponse().getStatus())
                .isEqualTo(404);
        mvc.perform(as(bob, delete("/api/v1/tasks/" + id))).andExpect(status().isNotFound());
        mvc.perform(as(bob, get("/api/v1/tasks")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].title").value("bob's task"));

        // Untouched for the real owner
        mvc.perform(as(alice, get("/api/v1/tasks/" + id)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TODO"));
    }

    // ---- ETag / If-None-Match ----

    @Test
    void conditionalGetFlow200Then304ThenFreshBodyAfterPatch() throws Exception {
        String sub = newUser();
        String id = createTask(sub, "t", null, null).get("id").asString();

        MvcResult first =
                mvc.perform(as(sub, get("/api/v1/tasks/" + id)))
                        .andExpect(status().isOk())
                        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, no-cache"))
                        .andReturn();
        String etag = first.getResponse().getHeader(HttpHeaders.ETAG);
        assertThat(etag).isEqualTo("\"0\"");

        MvcResult notModified =
                mvc.perform(
                                as(sub, get("/api/v1/tasks/" + id))
                                        .header(HttpHeaders.IF_NONE_MATCH, etag))
                        .andExpect(status().isNotModified())
                        .andReturn();
        assertThat(notModified.getResponse().getContentAsString()).isEmpty();
        assertThat(notModified.getResponse().getHeader(HttpHeaders.ETAG)).isEqualTo(etag);

        assertThat(patchStatus(sub, id, "IN_PROGRESS", etag).getResponse().getStatus())
                .isEqualTo(200);

        mvc.perform(as(sub, get("/api/v1/tasks/" + id)).header(HttpHeaders.IF_NONE_MATCH, etag))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"1\""))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    // ---- PATCH: 409 vs 412 ----

    @Test
    void staleIfMatchIs412AndInvalidTransitionIs409() throws Exception {
        String sub = newUser();
        String id = createTask(sub, "t", null, null).get("id").asString();

        assertThat(patchStatus(sub, id, "IN_PROGRESS", "\"0\"").getResponse().getStatus())
                .isEqualTo(200);

        MvcResult stale = patchStatus(sub, id, "DONE", "\"0\"");
        assertThat(stale.getResponse().getStatus()).isEqualTo(412);
        assertThat(body(stale).get("code").asString()).isEqualTo("PRECONDITION_FAILED");

        assertThat(patchStatus(sub, id, "DONE", "\"1\"").getResponse().getStatus()).isEqualTo(200);
        MvcResult invalid = patchStatus(sub, id, "TODO", null);
        assertThat(invalid.getResponse().getStatus()).isEqualTo(409);
        assertThat(body(invalid).get("code").asString()).isEqualTo("INVALID_STATUS_TRANSITION");
    }

    // Proves only the end state (one winner, version 1): threads may still run one after another,
    // in which case
    // the losers get 412 from the If-Match check. A lost race after that check is proven
    // deterministically in
    // TaskServiceLostRaceIntegrationTest (If-Match -> 412, no If-Match -> 409). All clients here
    // send If-Match,
    // so 409 is not expected.
    @Test
    void concurrentPatchesWithTheSameIfMatchYieldExactlyOneSuccess() throws Exception {
        String sub = newUser();
        String id = createTask(sub, "t", null, null).get("id").asString();
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int index = 0; index < threads; index++) {
                Callable<Integer> call =
                        () -> {
                            ready.countDown();
                            go.await();
                            return patchStatus(sub, id, "IN_PROGRESS", "\"0\"")
                                    .getResponse()
                                    .getStatus();
                        };
                futures.add(pool.submit(call));
            }
            ready.await();
            go.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get());
            }

            assertThat(statuses).filteredOn(status -> status == 200).hasSize(1);
            assertThat(statuses)
                    .filteredOn(status -> status != 200)
                    .allMatch(status -> status == 412);
        } finally {
            pool.shutdownNow();
        }
        mvc.perform(as(sub, get("/api/v1/tasks/" + id)))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    // ---- delete ----

    @Test
    void deleteThenGetIs404AndSecondDeleteIs404() throws Exception {
        String sub = newUser();
        String id = createTask(sub, "t", null, null).get("id").asString();

        mvc.perform(as(sub, delete("/api/v1/tasks/" + id))).andExpect(status().isNoContent());
        mvc.perform(as(sub, get("/api/v1/tasks/" + id))).andExpect(status().isNotFound());
        mvc.perform(as(sub, delete("/api/v1/tasks/" + id))).andExpect(status().isNotFound());
    }

    // ---- list ----

    @Test
    void listDefaultsToTwentyNewestFirstWithPageMetadata() throws Exception {
        String sub = newUser();
        for (int index = 1; index <= 22; index++) {
            createTask(sub, "task-" + index, null, null);
        }

        mvc.perform(as(sub, get("/api/v1/tasks")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(20))
                .andExpect(jsonPath("$.items[0].title").value("task-22"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(22))
                .andExpect(jsonPath("$.totalPages").value(2));
        mvc.perform(as(sub, get("/api/v1/tasks")).param("page", "1"))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[1].title").value("task-1"));
    }

    @Test
    void sizeOutOfBoundsAndNegativePageAndUnknownSortAre400() throws Exception {
        String sub = newUser();

        for (String size : List.of("0", "101")) {
            mvc.perform(as(sub, get("/api/v1/tasks")).param("size", size))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                    .andExpect(jsonPath("$.errors[0].field").value("size"));
        }
        mvc.perform(as(sub, get("/api/v1/tasks")).param("page", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("page"));
        mvc.perform(as(sub, get("/api/v1/tasks")).param("sort", "title,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("sort"));
        mvc.perform(as(sub, get("/api/v1/tasks")).param("size", "100")).andExpect(status().isOk());
    }

    @Test
    void filtersByStatusAndCategory() throws Exception {
        String sub = newUser();
        createTask(sub, "work-todo", null, 1);
        String workDone = createTask(sub, "work-progress", null, 1).get("id").asString();
        createTask(sub, "health-todo", null, 4);
        patchStatus(sub, workDone, "IN_PROGRESS", null);

        mvc.perform(as(sub, get("/api/v1/tasks")).param("status", "TODO"))
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(as(sub, get("/api/v1/tasks")).param("categoryId", "1"))
                .andExpect(jsonPath("$.totalElements").value(2));
        mvc.perform(as(sub, get("/api/v1/tasks")).param("status", "TODO").param("categoryId", "1"))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.items[0].title").value("work-todo"))
                .andExpect(jsonPath("$.items[0].categoryName").value("Work"));
        mvc.perform(as(sub, get("/api/v1/tasks")).param("status", "DONE"))
                .andExpect(jsonPath("$.totalElements").value(0))
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void sortByDueDatePutsNullsLastInBothDirections() throws Exception {
        String sub = newUser();
        createTask(sub, "no-due", null, null);
        createTask(sub, "late", "2099-06-01T00:00:00Z", null);
        createTask(sub, "soon", "2099-01-01T00:00:00Z", null);

        mvc.perform(as(sub, get("/api/v1/tasks")).param("sort", "dueDate,asc"))
                .andExpect(jsonPath("$.items[0].title").value("soon"))
                .andExpect(jsonPath("$.items[1].title").value("late"))
                .andExpect(jsonPath("$.items[2].title").value("no-due"));
        mvc.perform(as(sub, get("/api/v1/tasks")).param("sort", "dueDate,desc"))
                .andExpect(jsonPath("$.items[0].title").value("late"))
                .andExpect(jsonPath("$.items[1].title").value("soon"))
                .andExpect(jsonPath("$.items[2].title").value("no-due"));
    }

    @Test
    void tiesOnTheSortKeyAreBrokenByIdDescendingSoPagesDoNotOverlap() throws Exception {
        String sub = newUser();
        for (int index = 0; index < 5; index++) {
            createTask(sub, "same-due-" + index, "2099-01-01T00:00:00Z", null);
        }

        List<String> seen = new ArrayList<>();
        for (int page = 0; page < 5; page++) {
            JsonNode items =
                    body(mvc.perform(
                                            as(sub, get("/api/v1/tasks"))
                                                    .param("sort", "dueDate,asc")
                                                    .param("size", "1")
                                                    .param("page", String.valueOf(page)))
                                    .andReturn())
                            .get("items");
            seen.add(items.get(0).get("id").asString());
        }

        assertThat(seen)
                .doesNotHaveDuplicates()
                .isSortedAccordingTo(java.util.Comparator.reverseOrder());
    }

    // ---- categories ----

    @Test
    void categoriesListsTheFiveSeededOnes() throws Exception {
        mvc.perform(as(newUser(), get("/api/v1/categories")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].id").value(1))
                .andExpect(jsonPath("$[0].name").value("Work"))
                .andExpect(jsonPath("$[4].name").value("Finance"));
        mvc.perform(get("/api/v1/categories")).andExpect(status().isUnauthorized());
    }
}
