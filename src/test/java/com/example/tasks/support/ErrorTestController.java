package com.example.tasks.support;

import com.example.tasks.exception.CategoryNotFoundException;
import com.example.tasks.exception.IdempotencyInProgressException;
import com.example.tasks.exception.IdempotencyKeyReuseException;
import com.example.tasks.exception.InvalidDueDateException;
import com.example.tasks.exception.InvalidStatusTransitionException;
import com.example.tasks.exception.MissingIdempotencyKeyException;
import com.example.tasks.exception.PreconditionFailedException;
import com.example.tasks.exception.TaskNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.util.UUID;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Test-only: throws every exception so the advice can be driven without real controllers. */
@TestComponent
@RestController
public class ErrorTestController {

    record Body(@NotBlank String title) {}

    enum Color {
        RED
    }

    record EnumBody(Color color) {}

    @GetMapping("/test/throw/{kind}")
    String throwKind(@PathVariable String kind) {
        switch (kind) {
            case "task-not-found" ->
                    throw new TaskNotFoundException(
                            UUID.fromString("00000000-0000-0000-0000-000000000001"));
            case "category-not-found" -> throw new CategoryNotFoundException(42);
            case "invalid-transition" -> throw new InvalidStatusTransitionException("DONE", "TODO");
            case "invalid-due-date" -> throw new InvalidDueDateException();
            case "missing-key" -> throw new MissingIdempotencyKeyException();
            case "key-reuse" -> throw new IdempotencyKeyReuseException();
            case "in-progress" ->
                    throw new IdempotencyInProgressException(
                            new RuntimeException("wait timed out"));
            case "precondition" -> throw new PreconditionFailedException();
            case "optimistic" ->
                    throw new OptimisticLockingFailureException(
                            "jdbc: update task set secret_column=?");
            default -> throw new IllegalStateException("select * from task -- internal detail");
        }
    }

    @PostMapping("/test/body")
    String body(@Valid @RequestBody Body body) {
        return body.title();
    }

    @PostMapping(path = "/test/enum", consumes = MediaType.APPLICATION_JSON_VALUE)
    String enumBody(@RequestBody EnumBody body) {
        return String.valueOf(body.color());
    }

    @GetMapping("/test/param")
    String param(@RequestParam @Min(1) int size) {
        return "ok";
    }

    @GetMapping("/test/uuid/{id}")
    String uuid(@PathVariable UUID id) {
        return "ok";
    }

    @GetMapping(path = "/test/json", produces = MediaType.APPLICATION_JSON_VALUE)
    String json() {
        return "ok";
    }
}
