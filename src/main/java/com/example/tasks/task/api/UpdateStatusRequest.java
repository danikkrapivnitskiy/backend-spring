package com.example.tasks.task.api;

import com.example.tasks.task.TaskStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

public record UpdateStatusRequest(@Schema(example = "IN_PROGRESS") @NotNull TaskStatus status) {}
