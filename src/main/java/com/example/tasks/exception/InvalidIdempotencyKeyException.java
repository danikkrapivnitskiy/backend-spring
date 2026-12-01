package com.example.tasks.exception;

/**
 * Idempotency-Key header is not exactly one canonical UUID; reported as a field-level validation
 * error.
 */
public class InvalidIdempotencyKeyException extends ApplicationException {

    private static final long serialVersionUID = 1L;

    public InvalidIdempotencyKeyException(String message) {
        super("VALIDATION_FAILED", message);
    }
}
