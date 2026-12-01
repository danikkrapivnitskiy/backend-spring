package com.example.tasks.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskStatus;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/**
 * Small factories for what several test classes would otherwise rebuild: auth headers, POST
 * requests, views.
 */
public final class TaskFixtures {

    private TaskFixtures() {}

    /** {@code Authorization} header value with a validly signed test token for {@code sub}. */
    public static String bearer(String sub) {
        return "Bearer " + TestTokens.valid(sub);
    }

    /** Adds the bearer token of {@code sub} to a request. */
    public static MockHttpServletRequestBuilder as(
            String sub, MockHttpServletRequestBuilder request) {
        return request.header(HttpHeaders.AUTHORIZATION, bearer(sub));
    }

    /**
     * {@code POST /api/v1/tasks} with a fresh idempotency key, so independent tests never replay
     * each other.
     */
    public static MockHttpServletRequestBuilder postTask() {
        return post("/api/v1/tasks").header("Idempotency-Key", UUID.randomUUID().toString());
    }

    /**
     * A task owned by {@code alice} with the given status and version; both timestamps are {@code
     * at}.
     */
    public static TaskDetailView detail(UUID id, TaskStatus status, long version, Instant at) {
        return new TaskDetailView(
                id, "Title", "Desc", status, null, "alice", "alice", null, null, version, at, at);
    }
}
