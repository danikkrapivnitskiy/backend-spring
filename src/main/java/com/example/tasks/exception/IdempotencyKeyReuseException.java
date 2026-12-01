package com.example.tasks.exception;

public class IdempotencyKeyReuseException extends ApplicationException {

    public static final String CODE = "IDEMPOTENCY_KEY_REUSED";

    public IdempotencyKeyReuseException() {
        super(CODE, "Idempotency-Key was already used with a different request body");
    }
}
