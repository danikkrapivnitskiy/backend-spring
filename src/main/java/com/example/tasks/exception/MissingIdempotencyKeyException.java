package com.example.tasks.exception;

public class MissingIdempotencyKeyException extends ApplicationException {

    public static final String CODE = "IDEMPOTENCY_KEY_REQUIRED";

    public MissingIdempotencyKeyException() {
        super(CODE, "Header Idempotency-Key is required");
    }
}
