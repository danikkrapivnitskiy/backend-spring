package com.example.tasks.exception;

/** Waiting for a concurrent first request with the same Idempotency-Key exceeded the query timeout. */
public class IdempotencyInProgressException extends ApplicationException {

    public static final String CODE = "IDEMPOTENCY_IN_PROGRESS";

    public IdempotencyInProgressException(Throwable cause) {
        super(CODE, "A request with this Idempotency-Key is still being processed; retry shortly");
        initCause(cause);
    }
}
