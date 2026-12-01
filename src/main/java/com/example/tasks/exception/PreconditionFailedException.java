package com.example.tasks.exception;

public class PreconditionFailedException extends ApplicationException {

    private static final long serialVersionUID = 1L;

    public static final String CODE = "PRECONDITION_FAILED";

    public PreconditionFailedException() {
        super(CODE, "If-Match does not match the current version of the resource");
    }
}
