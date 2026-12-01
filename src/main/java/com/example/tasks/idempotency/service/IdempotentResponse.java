package com.example.tasks.idempotency.service;

import java.util.Map;

/**
 * Serialised response, identical for the first execution and every replay; {@code replayed} marks a
 * repeat.
 */
public record IdempotentResponse(
        int status, Map<String, String> headers, String body, boolean replayed) {}
