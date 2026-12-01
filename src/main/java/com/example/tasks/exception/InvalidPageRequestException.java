package com.example.tasks.exception;

/**
 * Paging or sorting parameter outside the allowed bounds; reported as a field-level validation
 * error.
 */
public class InvalidPageRequestException extends ApplicationException {

    private static final long serialVersionUID = 1L;

    private final String field;

    public InvalidPageRequestException(String field, String message) {
        super("VALIDATION_FAILED", message);
        this.field = field;
    }

    public String field() {
        return field;
    }
}
