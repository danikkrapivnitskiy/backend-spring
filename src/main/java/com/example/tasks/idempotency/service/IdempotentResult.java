package com.example.tasks.idempotency.service;

import java.util.Map;
import java.util.UUID;

/** What a first execution produced; stored verbatim and replayed for repeats of the same key. */
public record IdempotentResult(
        int status, Map<String, String> headers, Object body, UUID resourceId) {}
