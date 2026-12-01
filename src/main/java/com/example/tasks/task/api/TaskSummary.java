package com.example.tasks.task.api;

import com.example.tasks.task.TaskListView;
import com.example.tasks.task.TaskStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

public record TaskSummary(
        @Schema(example = "3f1c2b9e-5a4d-4c1e-9a77-0b6d2f8e1a10") UUID id,
        @Schema(example = "Write the quarterly report") String title,
        @Schema(example = "TODO") TaskStatus status,
        @Schema(example = "2030-01-31T17:00:00Z") Instant dueDate,
        @Schema(example = "Work") String categoryName,
        @Schema(example = "2026-12-01T09:00:00Z") Instant createdAt) {

    static TaskSummary from(TaskListView view) {
        return new TaskSummary(
                view.id(),
                view.title(),
                view.status(),
                view.dueDate(),
                view.categoryName(),
                view.createdAt());
    }
}
