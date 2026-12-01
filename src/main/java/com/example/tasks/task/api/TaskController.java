package com.example.tasks.task.api;

import com.example.tasks.exception.InvalidIdempotencyKeyException;
import com.example.tasks.exception.MissingIdempotencyKeyException;
import com.example.tasks.idempotency.service.IdempotencyService;
import com.example.tasks.idempotency.service.IdempotentResponse;
import com.example.tasks.idempotency.service.IdempotentResult;
import com.example.tasks.security.OwnerContext;
import com.example.tasks.task.PageResponse;
import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskStatus;
import com.example.tasks.task.service.CreateTaskCommand;
import com.example.tasks.task.service.TaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** HTTP mapping only: owner comes from the JWT, rules live in the service, errors in the advice. */
@RestController
@RequestMapping("/api/v1/tasks")
@Tag(
        name = "Tasks",
        description = "The authenticated user's own tasks; other users' tasks answer 404")
public class TaskController {

    static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final Pattern CANONICAL_UUID =
            Pattern.compile(
                    "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    static final String IDEMPOTENT_REPLAYED = "Idempotent-Replayed";

    private final TaskService service;
    private final IdempotencyService idempotency;

    TaskController(TaskService service, IdempotencyService idempotency) {
        this.service = service;
        this.idempotency = idempotency;
    }

    @PostMapping
    @Operation(
            summary = "Create a task",
            description =
                    "Status starts as TODO. Repeating the same key and body replays the stored response "
                            + "with `Idempotent-Replayed: true`; the same key with another body is 422.")
    @ApiResponse(
            responseCode = "201",
            description = "Created",
            headers = {
                @Header(name = "Location", description = "/api/v1/tasks/{id}"),
                @Header(name = "ETag", description = "Strong version tag, e.g. \"0\"")
            },
            content = @Content(schema = @Schema(implementation = TaskResponse.class)))
    ResponseEntity<String> create(
            OwnerContext owner,
            @Parameter(
                            name = IDEMPOTENCY_KEY,
                            required = true,
                            description = "Client-generated UUID, unique per logical create",
                            schema = @Schema(type = "string", format = "uuid"))
                    @RequestHeader(value = IDEMPOTENCY_KEY, required = false)
                    List<String> idempotencyKeyValues,
            @Valid @RequestBody CreateTaskRequest request) {
        UUID idempotencyKey = parseIdempotencyKey(idempotencyKeyValues);
        IdempotentResponse response =
                idempotency.execute(
                        owner.ownerId(),
                        idempotencyKey,
                        request,
                        () -> {
                            TaskDetailView created =
                                    service.create(
                                            owner,
                                            new CreateTaskCommand(
                                                    request.title(),
                                                    request.description(),
                                                    request.dueDate(),
                                                    request.categoryId()));
                            return new IdempotentResult(
                                    HttpStatus.CREATED.value(),
                                    Map.of(
                                            HttpHeaders.LOCATION,
                                            "/api/v1/tasks/" + created.id(),
                                            HttpHeaders.ETAG,
                                            ETags.format(created.version())),
                                    TaskResponse.from(created),
                                    created.id());
                        });
        // The body is already JSON text (stored verbatim for replays), so it is returned as a
        // string
        ResponseEntity.BodyBuilder out =
                ResponseEntity.status(response.status()).contentType(MediaType.APPLICATION_JSON);
        response.headers().forEach(out::header);
        if (response.replayed()) {
            out.header(IDEMPOTENT_REPLAYED, "true");
        }
        return out.body(response.body());
    }

    // Strict: exactly one value in the canonical 8-4-4-4-12 hex form (UUID.fromString alone accepts
    // "1-1-1-1-1")
    private static UUID parseIdempotencyKey(List<String> values) {
        if (values == null || values.isEmpty()) {
            throw new MissingIdempotencyKeyException();
        }
        if (values.size() > 1) {
            throw new InvalidIdempotencyKeyException("must be sent exactly once");
        }
        String value = values.getFirst().trim();
        if (!CANONICAL_UUID.matcher(value).matches()) {
            throw new InvalidIdempotencyKeyException("must be a valid UUID");
        }
        return UUID.fromString(value);
    }

    @GetMapping
    @Operation(
            summary = "List own tasks",
            description =
                    "`sort` is `createdAt` or `dueDate` plus `,asc` or `,desc` (default `createdAt,desc`); "
                            + "`id` is always the tie-breaker. `page` is 0-based, `size` 1..100 (default 20).")
    PageResponse<TaskSummary> list(
            OwnerContext owner,
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) Long categoryId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size,
            @RequestParam(required = false) String sort) {
        return service.list(owner, status, categoryId, page, size, sort).map(TaskSummary::from);
    }

    @GetMapping("/{id}")
    @Operation(
            summary = "Get one task",
            description =
                    "Send the last ETag as `If-None-Match` to get `304` without a body when nothing changed.")
    @ApiResponse(
            responseCode = "200",
            description = "OK",
            headers = @Header(name = "ETag", description = "Strong version tag, e.g. \"3\""))
    @ApiResponse(
            responseCode = "304",
            description = "Not modified (If-None-Match matched), no body",
            content = @Content)
    TaskResponse get(
            OwnerContext owner,
            @PathVariable UUID id,
            @Parameter(
                            description =
                                    "Single strong ETag (`\"3\"`) or `*`; weak tags and lists never match",
                            example = "\"3\"")
                    @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false)
                    String ifNoneMatch,
            HttpServletResponse response) {
        TaskDetailView task = service.get(owner, id);
        // Headers go on the servlet response and the body is returned bare, not as ResponseEntity:
        // Spring's ResponseEntity handling would re-run If-None-Match with weak/list matching,
        // contradicting the strict rule here (single strong value or *)
        response.setHeader(HttpHeaders.ETAG, ETags.format(task.version()));
        response.setHeader(HttpHeaders.CACHE_CONTROL, "private, no-cache");
        if (ETags.matches(ifNoneMatch, task.version())) {
            response.setStatus(HttpStatus.NOT_MODIFIED.value());
            return null;
        }
        return TaskResponse.from(task);
    }

    @PatchMapping("/{id}/status")
    @Operation(
            summary = "Change task status",
            description =
                    "Allowed: TODO to IN_PROGRESS, IN_PROGRESS to DONE, TODO or IN_PROGRESS to CANCELLED. "
                            + "A stale `If-Match` is 412; a lost race without it is 409 CONCURRENT_MODIFICATION.")
    @ApiResponse(
            responseCode = "200",
            description = "Updated",
            headers = @Header(name = "ETag", description = "New version tag"))
    ResponseEntity<TaskResponse> updateStatus(
            OwnerContext owner,
            @PathVariable UUID id,
            @Parameter(
                            description = "Optional optimistic-lock guard: the ETag you last read",
                            example = "\"3\"")
                    @RequestHeader(value = HttpHeaders.IF_MATCH, required = false)
                    String ifMatch,
            @Valid @RequestBody UpdateStatusRequest request) {
        TaskDetailView updated =
                service.updateStatus(owner, id, request.status(), ETags.ifMatch(ifMatch));
        return ResponseEntity.ok()
                .eTag(ETags.format(updated.version()))
                .body(TaskResponse.from(updated));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a task", description = "Hard delete; `If-Match` is not supported.")
    @ApiResponse(responseCode = "204", description = "Deleted")
    ResponseEntity<Void> delete(OwnerContext owner, @PathVariable UUID id) {
        service.delete(owner, id);
        return ResponseEntity.noContent().build();
    }
}
