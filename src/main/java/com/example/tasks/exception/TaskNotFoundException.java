package com.example.tasks.exception;

import java.util.UUID;

public class TaskNotFoundException extends ApplicationException {

    public static final String CODE = "TASK_NOT_FOUND";

    public TaskNotFoundException(UUID id) {
        super(CODE, "Task " + id + " was not found");
    }
}
