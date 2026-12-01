package com.example.tasks.task.repository;

import com.example.tasks.task.TaskStatus;
import java.time.Instant;

/** Command: everything needed to insert a task; all values are already decided by the service. */
public record NewTask(
        String ownerId,
        String title,
        String description,
        TaskStatus status,
        Instant dueDate,
        Long categoryId) {}
