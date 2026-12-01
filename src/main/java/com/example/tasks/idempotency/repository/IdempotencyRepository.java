package com.example.tasks.idempotency.repository;

import com.example.tasks.exception.IdempotencyInProgressException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** SQL for the {@code idempotency_key} table; takes part in the caller's transaction. */
@Component
public class IdempotencyRepository {

    public record StoredKey(String requestHash, int status, String headersJson, String body) {}

    private final JdbcClient jdbc;

    IdempotencyRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Claims the key: inserts the row, or takes over a row whose TTL has passed. Returns false when
     * a live row exists. On a conflict with an uncommitted row this blocks until that transaction
     * commits (the live row then fails the WHERE, nothing is returned, false) or rolls back (the
     * insert succeeds, true). RETURNING yields a row only when this statement inserted or updated,
     * so it tells "I own the claim" apart from "conflict with a live row". The response columns are
     * NOT NULL in V1, so a placeholder status is written and {@link #complete} fills it in before
     * commit; the placeholder is never visible to other transactions.
     *
     * @throws IdempotencyInProgressException when the wait exceeds the JDBC query timeout
     */
    public boolean claim(
            String userId, UUID key, String requestHash, Instant now, Instant expiresAt) {
        try {
            return !jdbc.sql(
                            """
                            INSERT INTO idempotency_key (user_id, key, request_hash, response_status, created_at, expires_at)
                            VALUES (:userId, :key, :hash, 0, :now, :expiresAt)
                            ON CONFLICT (user_id, key) DO UPDATE SET
                                request_hash = EXCLUDED.request_hash,
                                response_status = 0,
                                response_headers = NULL,
                                response_body = NULL,
                                resource_id = NULL,
                                created_at = EXCLUDED.created_at,
                                expires_at = EXCLUDED.expires_at
                            WHERE idempotency_key.expires_at < :now
                            RETURNING key
                            """)
                    .param("userId", userId)
                    .param("key", key)
                    .param("hash", requestHash)
                    .param("now", now.atOffset(ZoneOffset.UTC))
                    .param("expiresAt", expiresAt.atOffset(ZoneOffset.UTC))
                    .query((resultSet, rowNumber) -> resultSet.getObject("key", UUID.class))
                    .list()
                    .isEmpty();
        } catch (QueryTimeoutException ex) {
            // Only this statement waits on another transaction; list-query timeouts are not mapped
            // here
            throw new IdempotencyInProgressException(ex);
        }
    }

    public void complete(
            String userId, UUID key, int status, String headersJson, String body, UUID resourceId) {
        jdbc.sql(
                        """
                        UPDATE idempotency_key
                        SET response_status = :status, response_headers = :headers, response_body = :body,
                            resource_id = :resourceId
                        WHERE user_id = :userId AND key = :key
                        """)
                .param("status", status)
                .param("headers", headersJson)
                .param("body", body)
                .param("resourceId", resourceId)
                .param("userId", userId)
                .param("key", key)
                .update();
    }

    public Optional<StoredKey> find(String userId, UUID key) {
        return jdbc.sql(
                        """
                        SELECT request_hash, response_status, response_headers, response_body
                        FROM idempotency_key WHERE user_id = :userId AND key = :key
                        """)
                .param("userId", userId)
                .param("key", key)
                .query((resultSet, rowNumber) ->
                        new StoredKey(
                                resultSet.getString("request_hash"),
                                resultSet.getInt("response_status"),
                                resultSet.getString("response_headers"),
                                resultSet.getString("response_body")))
                .optional();
    }

    public int deleteExpired(Instant now) {
        return jdbc.sql("DELETE FROM idempotency_key WHERE expires_at < :now")
                .param("now", now.atOffset(ZoneOffset.UTC))
                .update();
    }
}
