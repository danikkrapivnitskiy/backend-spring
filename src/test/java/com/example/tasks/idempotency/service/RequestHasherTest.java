package com.example.tasks.idempotency.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.tasks.task.api.CreateTaskRequest;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class RequestHasherTest {

    private final JsonMapper wire = JsonMapper.builder().build();

    private CreateTaskRequest parse(String json) {
        return wire.readValue(json, CreateTaskRequest.class);
    }

    @Test
    void hashIgnoresKeyOrderWhitespaceAndInstantSpelling() {
        CreateTaskRequest firstRequest =
                parse("{\"title\":\"t\",\"dueDate\":\"2099-01-01T00:00:00Z\",\"categoryId\":1}");
        CreateTaskRequest secondRequest =
                parse(
                        "{ \"categoryId\": 1,\n \"dueDate\": \"2099-01-01T00:00:00.000Z\", \"title\": \"t\" }");

        assertThat(RequestHasher.hash(firstRequest)).isEqualTo(RequestHasher.hash(secondRequest));
    }

    @Test
    void hashChangesWithAnyField() {
        String base = RequestHasher.hash(new CreateTaskRequest("t", "d", null, 1L));

        assertThat(RequestHasher.hash(new CreateTaskRequest("t2", "d", null, 1L)))
                .isNotEqualTo(base);
        assertThat(RequestHasher.hash(new CreateTaskRequest("t", "d2", null, 1L)))
                .isNotEqualTo(base);
        assertThat(RequestHasher.hash(new CreateTaskRequest("t", "d", null, 2L)))
                .isNotEqualTo(base);
        assertThat(
                        RequestHasher.hash(
                                new CreateTaskRequest(
                                        "t",
                                        "d",
                                        java.time.Instant.parse("2099-01-01T00:00:00Z"),
                                        1L)))
                .isNotEqualTo(base);
    }

    @Test
    void hashIsLowerHexSha256() {
        assertThat(RequestHasher.hash(new CreateTaskRequest("t", null, null, null)))
                .matches("[0-9a-f]{64}");
    }
}
