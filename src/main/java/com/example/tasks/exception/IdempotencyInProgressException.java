package com.example.tasks.exception;

/**
 * Waiting for a concurrent first request with the same Idempotency-Key exceeded the query timeout.
 */
public final class IdempotencyInProgressException extends ApplicationException {

    private static final long serialVersionUID = 1L;

    public static final String CODE = "IDEMPOTENCY_IN_PROGRESS";

    public IdempotencyInProgressException(Throwable cause) {
        super(CODE, "A request with this Idempotency-Key is still being processed; retry shortly");
        initCause(cause);
    }
}
