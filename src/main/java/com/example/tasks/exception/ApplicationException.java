package com.example.tasks.exception;

/** Base for exceptions that carry a stable, client-facing error code. */
public abstract class ApplicationException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String code;

    protected ApplicationException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
