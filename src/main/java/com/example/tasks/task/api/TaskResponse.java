package com.example.tasks.task.api;

import com.example.tasks.task.TaskDetailView;
import com.example.tasks.task.TaskStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record TaskResponse(
        @Schema(example = "3f1c2b9e-5a4d-4c1e-9a77-0b6d2f8e1a10") UUID id,
        @Schema(example = "Write the quarterly report") String title,
        @Schema(example = "Collect numbers from all teams") String description,
        @Schema(example = "TODO") TaskStatus status,
        @Schema(example = "2030-01-31T17:00:00Z") Instant dueDate,
        @Schema(example = "alice") String ownerId,
        @Schema(example = "Alice") String ownerName,
        @Schema(example = "1") Long categoryId,
        @Schema(example = "Work") String categoryName,
        @Schema(description = "Same number as the ETag", example = "0") long version,
        @Schema(example = "2026-12-01T09:00:00Z") Instant createdAt,
        @Schema(example = "2026-12-01T09:00:00Z") Instant updatedAt) {

    static TaskResponse from(TaskDetailView view) {
        return new TaskResponse(
                view.id(),
                view.title(),
                view.description(),
                view.status(),
                view.dueDate(),
                view.ownerId(),
                view.ownerName(),
                view.categoryId(),
                view.categoryName(),
                view.version(),
                view.createdAt(),
                view.updatedAt());
    }
}
