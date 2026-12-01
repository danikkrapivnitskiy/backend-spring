package com.example.tasks.idempotency.service;

import com.example.tasks.config.AppProperties;
import com.example.tasks.exception.IdempotencyKeyReuseException;
import com.example.tasks.idempotency.repository.IdempotencyRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exactly-once execution of a create request per (user, Idempotency-Key). It knows nothing about
 * tasks: the caller passes the work as {@code action}, which joins the transaction opened here, so
 * the key row and the created resource commit or roll back together (READ COMMITTED, the Postgres
 * default).
 */
@Service
public class IdempotencyService {

    private static final TypeReference<Map<String, String>> HEADERS = new TypeReference<>() {};

    private final IdempotencyRepository repository;
    private final JsonMapper mapper;
    private final AppProperties props;
    private final Clock clock;

    IdempotencyService(
            IdempotencyRepository repository, JsonMapper mapper, AppProperties props, Clock clock) {
        this.repository = repository;
        this.mapper = mapper;
        this.props = props;
        this.clock = clock;
    }

    @Transactional
    public IdempotentResponse execute(
            String userId, UUID key, Object request, Supplier<IdempotentResult> action) {
        String hash = RequestHasher.hash(request);
        Instant now = Instant.now(clock);
        // Two attempts: the row seen as a conflict may be gone (cleanup) before find; then claim
        // again
        for (int attempt = 0; attempt < 2; attempt++) {
            if (repository.claim(userId, key, hash, now, now.plus(props.idempotency().ttl()))) {
                // A failure here (validation, unknown category, ...) rolls the claim back: a
                // corrected retry works
                IdempotentResult result = action.get();
                String body = mapper.writeValueAsString(result.body());
                repository.complete(
                        userId,
                        key,
                        result.status(),
                        mapper.writeValueAsString(result.headers()),
                        body,
                        result.resourceId());
                return new IdempotentResponse(result.status(), result.headers(), body, false);
            }
            // The claim only reports a conflict after the other transaction committed, so the row
            // is complete
            Optional<IdempotencyRepository.StoredKey> stored = repository.find(userId, key);
            if (stored.isPresent()) {
                if (!stored.get().requestHash().equals(hash)) {
                    throw new IdempotencyKeyReuseException();
                }
                return new IdempotentResponse(
                        stored.get().status(),
                        mapper.readValue(stored.get().headersJson(), HEADERS),
                        stored.get().body(),
                        true);
            }
        }
        throw new IllegalStateException("Idempotency key row vanished twice during claim");
    }

    /** Deletes expired keys; a key reused after this runs creates a new resource. */
    @Transactional
    public int deleteExpired() {
        return repository.deleteExpired(Instant.now(clock));
    }
}
