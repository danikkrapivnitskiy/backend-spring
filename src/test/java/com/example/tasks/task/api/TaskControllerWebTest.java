package com.example.tasks.task.api;

import static com.example.tasks.support.TaskFixtures.postTask;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.config.AppConfig;
import com.example.tasks.config.JacksonConfig;
import com.example.tasks.idempotency.service.IdempotencyService;
import com.example.tasks.idempotency.service.IdempotentResponse;
import com.example.tasks.idempotency.service.IdempotentResult;
import com.example.tasks.security.OwnerContext;
import com.example.tasks.security.OwnerContextWebConfig;
import com.example.tasks.security.SecurityConfig;
import com.example.tasks.support.TaskFixtures;
import com.example.tasks.task.PageResponse;
import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskListView;
import com.example.tasks.task.TaskStatus;
import com.example.tasks.task.VersionPrecondition;
import com.example.tasks.task.service.CreateTaskCommand;
import com.example.tasks.task.service.TaskService;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.json.JsonMapper;

@Epic("Task service")
@Feature("Task API")
@WebMvcTest(TaskController.class)
@Import({AppConfig.class, JacksonConfig.class, SecurityConfig.class, OwnerContextWebConfig.class})
@ActiveProfiles("test")
class TaskControllerWebTest {

    private static final Instant FIXED_TIME = Instant.parse("2026-12-01T10:00:00Z");

    @Autowired MockMvc mvc;

    @MockitoBean TaskService service;

    @MockitoBean IdempotencyService idempotency;

    @Autowired JsonMapper json;

    // Runs the action like the real component would on a first execution; replay is tested per case
    @SuppressWarnings("unchecked")
    @BeforeEach
    void runActionOnFirstExecution() {
        when(idempotency.execute(any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    IdempotentResult result =
                            ((Supplier<IdempotentResult>) inv.getArgument(3)).get();
                    return new IdempotentResponse(
                            result.status(),
                            result.headers(),
                            json.writeValueAsString(result.body()),
                            false);
                });
    }

    private static TaskDetailView view(UUID id, TaskStatus status, long version) {
        return TaskFixtures.detail(id, status, version, FIXED_TIME);
    }

    private static MockHttpServletRequestBuilder auth(MockHttpServletRequestBuilder builder) {
        return TaskFixtures.as("alice", builder);
    }

    // ---- create ----

    @Test
    void createReturns201WithLocationEtagAndBody() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.create(any(), any())).thenReturn(view(id, TaskStatus.TODO, 0));

        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"title\":\"Title\",\"description\":\"Desc\",\"categoryId\":2}"))
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/v1/tasks/" + id))
                .andExpect(header().string(HttpHeaders.ETAG, "\"0\""))
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.status").value("TODO"))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.createdAt").value("2026-12-01T10:00:00Z"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"));

        ArgumentCaptor<OwnerContext> owner = ArgumentCaptor.forClass(OwnerContext.class);
        ArgumentCaptor<CreateTaskCommand> cmd = ArgumentCaptor.forClass(CreateTaskCommand.class);
        verify(service).create(owner.capture(), cmd.capture());
        org.assertj.core.api.Assertions.assertThat(owner.getValue().ownerId()).isEqualTo("alice");
        org.assertj.core.api.Assertions.assertThat(cmd.getValue().categoryId()).isEqualTo(2L);
    }

    @Test
    void createWithoutIdempotencyKeyIs400AndNothingRuns() throws Exception {
        mvc.perform(
                        auth(post("/api/v1/tasks"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
        verifyNoInteractions(service, idempotency);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1-1-1-1-1",
                "00000000-0000-0000-0000-00000000000",
                "{00000000-0000-0000-0000-000000000001}",
                "00000000000000000000000000000001",
                "not-a-uuid"
            })
    void createWithNonCanonicalIdempotencyKeyIs400(String value) throws Exception {
        mvc.perform(
                        auth(post("/api/v1/tasks"))
                                .header("Idempotency-Key", value)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        verifyNoInteractions(service, idempotency);
    }

    @Test
    void createWithTwoIdempotencyKeyHeadersIs400() throws Exception {
        mvc.perform(
                        auth(post("/api/v1/tasks"))
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .header("Idempotency-Key", UUID.randomUUID().toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        verifyNoInteractions(service, idempotency);
    }

    @Test
    void replayReturnsStoredStatusHeadersAndBodyWithReplayHeader() throws Exception {
        UUID key = UUID.randomUUID();
        doReturn(
                        new IdempotentResponse(
                                201,
                                Map.of("Location", "/api/v1/tasks/abc", "ETag", "\"7\""),
                                "{\"id\":\"abc\"}",
                                true))
                .when(idempotency)
                .execute(any(), any(), any(), any());

        mvc.perform(
                        auth(post("/api/v1/tasks"))
                                .header("Idempotency-Key", key.toString())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"x\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/v1/tasks/abc"))
                .andExpect(header().string(HttpHeaders.ETAG, "\"7\""))
                .andExpect(content().json("{\"id\":\"abc\"}"));
        verify(idempotency).execute(eq("alice"), eq(key), any(), any());
        verifyNoInteractions(service);
    }

    @Test
    void ownerInBodyIsIgnored() throws Exception {
        when(service.create(any(), any())).thenReturn(view(UUID.randomUUID(), TaskStatus.TODO, 0));

        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"x\",\"ownerId\":\"mallory\"}"))
                .andExpect(status().isCreated());

        ArgumentCaptor<OwnerContext> owner = ArgumentCaptor.forClass(OwnerContext.class);
        verify(service).create(owner.capture(), any());
        org.assertj.core.api.Assertions.assertThat(owner.getValue().ownerId()).isEqualTo("alice");
    }

    @Test
    void createValidationListsEveryViolatedField() throws Exception {
        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"title\":\"  \",\"description\":\""
                                                + "d".repeat(2001)
                                                + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[?(@.field=='title')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field=='description')]").exists());
        verifyNoInteractions(service);
    }

    @Test
    void titleLongerThan120IsRejected() throws Exception {
        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"" + "t".repeat(121) + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("title"));
    }

    @Test
    void descriptionOfExactly2000IsAcceptedAnd2001IsRejected() throws Exception {
        when(service.create(any(), any())).thenReturn(view(UUID.randomUUID(), TaskStatus.TODO, 0));

        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"title\":\"t\",\"description\":\""
                                                + "d".repeat(2000)
                                                + "\"}"))
                .andExpect(status().isCreated());
        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"title\":\"t\",\"description\":\""
                                                + "d".repeat(2001)
                                                + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("description"));
    }

    @Test
    void nulCharacterInTitleOrDescriptionIsValidationFailed() throws Exception {
        // \u0000 in JSON decodes to a real NUL, which PostgreSQL text rejects
        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"a\\u0000b\",\"description\":\"c\\u0000d\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[?(@.field=='title')]").exists())
                .andExpect(jsonPath("$.errors[?(@.field=='description')]").exists());
        verifyNoInteractions(service);
    }

    @Test
    void fractionalCategoryIdIsMalformedNotTruncated() throws Exception {
        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"title\":\"t\",\"categoryId\":1.5}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        verifyNoInteractions(service);
    }

    @Test
    void numericEpochDueDateIsMalformed() throws Exception {
        for (String number : List.of("1893456000", "1893456000.5")) {
            mvc.perform(
                            auth(postTask())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"title\":\"t\",\"dueDate\":" + number + "}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void isoDueDateAndIntegerCategoryIdStillWork() throws Exception {
        when(service.create(any(), any())).thenReturn(view(UUID.randomUUID(), TaskStatus.TODO, 0));

        mvc.perform(
                        auth(postTask())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"title\":\"t\",\"dueDate\":\"2099-01-01T00:00:00Z\",\"categoryId\":2}"))
                .andExpect(status().isCreated());
        ArgumentCaptor<CreateTaskCommand> cmd = ArgumentCaptor.forClass(CreateTaskCommand.class);
        verify(service).create(any(), cmd.capture());
        org.assertj.core.api.Assertions.assertThat(cmd.getValue().dueDate())
                .isEqualTo(Instant.parse("2099-01-01T00:00:00Z"));
    }

    // ---- list ----

    @Test
    void listMapsRowsToSummariesAndPassesParameters() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.list(any(), eq(TaskStatus.TODO), eq(3L), eq(1), eq(5), eq("dueDate,asc")))
                .thenReturn(
                        new PageResponse<>(
                                List.of(
                                        new TaskListView(
                                                id,
                                                "A",
                                                TaskStatus.TODO,
                                                null,
                                                "Work",
                                                FIXED_TIME)),
                                1,
                                5,
                                11,
                                3));

        mvc.perform(
                        auth(get("/api/v1/tasks"))
                                .param("status", "TODO")
                                .param("categoryId", "3")
                                .param("page", "1")
                                .param("size", "5")
                                .param("sort", "dueDate,asc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].id").value(id.toString()))
                .andExpect(jsonPath("$.items[0].categoryName").value("Work"))
                .andExpect(jsonPath("$.items[0].description").doesNotExist())
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(11))
                .andExpect(jsonPath("$.totalPages").value(3));
    }

    @Test
    void unknownStatusFilterIs400() throws Exception {
        mvc.perform(auth(get("/api/v1/tasks")).param("status", "BOGUS"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("status"));
    }

    // ---- get / ETag ----

    @Test
    void getReturnsEtagAndPrivateNoCache() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.get(any(), eq(id))).thenReturn(view(id, TaskStatus.TODO, 7));

        mvc.perform(auth(get("/api/v1/tasks/" + id)))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"7\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "private, no-cache"))
                .andExpect(jsonPath("$.categoryName").value((Object) null));
    }

    @Test
    void matchingIfNoneMatchIs304WithoutBody() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.get(any(), eq(id))).thenReturn(view(id, TaskStatus.TODO, 7));

        mvc.perform(auth(get("/api/v1/tasks/" + id)).header(HttpHeaders.IF_NONE_MATCH, "\"7\""))
                .andExpect(status().isNotModified())
                .andExpect(header().string(HttpHeaders.ETAG, "\"7\""))
                .andExpect(content().string(""));
    }

    // ---- patch ----

    @Test
    void patchPassesIfMatchAndReturnsNewEtag() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.updateStatus(
                        any(),
                        eq(id),
                        eq(TaskStatus.IN_PROGRESS),
                        eq(new VersionPrecondition.Exactly(3))))
                .thenReturn(view(id, TaskStatus.IN_PROGRESS, 4));

        mvc.perform(
                        auth(patch("/api/v1/tasks/" + id + "/status"))
                                .header(HttpHeaders.IF_MATCH, "\"3\"")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"IN_PROGRESS\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"4\""))
                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
    }

    @Test
    void patchWithoutIfMatchPassesNull() throws Exception {
        UUID id = UUID.randomUUID();
        when(service.updateStatus(
                        any(), eq(id), eq(TaskStatus.DONE), eq(new VersionPrecondition.Any())))
                .thenReturn(view(id, TaskStatus.DONE, 2));

        mvc.perform(
                        auth(patch("/api/v1/tasks/" + id + "/status"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"DONE\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void patchUnknownOrMissingStatusIs400() throws Exception {
        UUID id = UUID.randomUUID();

        mvc.perform(
                        auth(patch("/api/v1/tasks/" + id + "/status"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"BOGUS\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mvc.perform(
                        auth(patch("/api/v1/tasks/" + id + "/status"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[0].field").value("status"));
        verifyNoInteractions(service);
    }

    // ---- delete ----

    @Test
    void deleteReturns204() throws Exception {
        UUID id = UUID.randomUUID();

        mvc.perform(auth(delete("/api/v1/tasks/" + id)))
                .andExpect(status().isNoContent())
                .andExpect(content().string(""));
        verify(service).delete(any(), eq(id));
    }
}
