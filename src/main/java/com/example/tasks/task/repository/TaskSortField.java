package com.example.tasks.task.repository;

import java.util.Arrays;
import java.util.Optional;

/** Whitelist of sortable fields; the API name is also the entity property name. */
public enum TaskSortField {
    CREATED_AT("createdAt"),
    DUE_DATE("dueDate");

    private final String apiName;

    TaskSortField(String apiName) {
        this.apiName = apiName;
    }

    public String apiName() {
        return apiName;
    }

    public static Optional<TaskSortField> byApiName(String name) {
        return Arrays.stream(values()).filter(field -> field.apiName.equals(name)).findFirst();
    }
}
