package com.example.tasks.exception;

public class InvalidDueDateException extends ApplicationException {

    public static final String CODE = "INVALID_DUE_DATE";

    public InvalidDueDateException() {
        this("dueDate must be strictly in the future");
    }

    public InvalidDueDateException(String message) {
        super(CODE, message);
    }
}
