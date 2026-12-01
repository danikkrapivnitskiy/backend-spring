package com.example.tasks.task.service;

import java.time.Instant;

/** Input of {@link TaskService#create}; keeps API DTOs out of the service. */
public record CreateTaskCommand(
        String title, String description, Instant dueDate, Long categoryId) {}
