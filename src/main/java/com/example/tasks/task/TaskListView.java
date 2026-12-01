package com.example.tasks.task;

import java.time.Instant;
import java.util.UUID;

/** Read model of one row in a task list. */
public record TaskListView(
        UUID id,
        String title,
        TaskStatus status,
        Instant dueDate,
        String categoryName,
        Instant createdAt) {}
