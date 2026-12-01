package com.example.tasks.task.api;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record CreateTaskRequest(
        @Schema(example = "Write the quarterly report")
                @NotBlank
                @Size(max = 120)
                @Pattern(regexp = NO_NUL, message = NO_NUL_MESSAGE)
                String title,
        @Schema(example = "Collect numbers from all teams")
                @Size(max = 2000)
                @Pattern(regexp = NO_NUL, message = NO_NUL_MESSAGE)
                String description,
        @Schema(
                        description = "Must be in the future; omit for none",
                        example = "2030-01-31T17:00:00Z")
                Instant dueDate,
        @Schema(description = "Id from GET /categories; omit for none", example = "1")
                Long categoryId) {

    // PostgreSQL text cannot store U+0000; without this the insert would fail as a 500
    private static final String NO_NUL = "[^\\u0000]*";
    private static final String NO_NUL_MESSAGE = "must not contain NUL characters";
}
