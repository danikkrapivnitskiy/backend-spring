package com.example.tasks.task.repository;

import com.example.tasks.task.TaskStatus;

/** Query command for the owner-scoped list; bounds are validated by the service. */
public record TaskListQuery(
        String ownerId,
        TaskStatus status,
        Long categoryId,
        int page,
        int size,
        TaskSortField sortField,
        boolean ascending) {}
