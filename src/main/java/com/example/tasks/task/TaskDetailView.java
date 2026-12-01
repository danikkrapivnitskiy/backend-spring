package com.example.tasks.task;

import java.time.Instant;
import java.util.UUID;

/** Read model of one task including owner and category names. */
public record TaskDetailView(
        UUID id,
        String title,
        String description,
        TaskStatus status,
        Instant dueDate,
        String ownerId,
        String ownerName,
        Long categoryId,
        String categoryName,
        long version,
        Instant createdAt,
        Instant updatedAt) {}
