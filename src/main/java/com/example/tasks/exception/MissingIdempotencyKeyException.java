package com.example.tasks.exception;

public class MissingIdempotencyKeyException extends ApplicationException {

    private static final long serialVersionUID = 1L;

    public static final String CODE = "IDEMPOTENCY_KEY_REQUIRED";

    public MissingIdempotencyKeyException() {
        super(CODE, "Header Idempotency-Key is required");
    }
}
