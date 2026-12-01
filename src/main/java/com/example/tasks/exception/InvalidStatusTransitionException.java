package com.example.tasks.exception;

public class InvalidStatusTransitionException extends ApplicationException {

    public static final String CODE = "INVALID_STATUS_TRANSITION";

    public InvalidStatusTransitionException(String from, String to) {
        super(CODE, "Transition from " + from + " to " + to + " is not allowed");
    }
}
