package com.example.tasks.idempotency.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.tasks.config.AppProperties;
import com.example.tasks.exception.IdempotencyKeyReuseException;
import com.example.tasks.idempotency.repository.IdempotencyRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class IdempotencyServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-01T10:00:00Z");
    private static final UUID KEY = UUID.randomUUID();
    private static final UUID RESOURCE = UUID.randomUUID();

    private final IdempotencyRepository repository = mock(IdempotencyRepository.class);
    private final AppProperties props =
            new AppProperties(
                    new AppProperties.Pagination(20, 100),
                    new AppProperties.Idempotency(Duration.ofHours(24), false, "0 0 * * * *"),
                    new AppProperties.Observability(200, "X-Correlation-Id"),
                    new AppProperties.OpenApi(false),
                    new AppProperties.Security("classpath:x", null));
    private final IdempotencyService service =
            new IdempotencyService(
                    repository,
                    JsonMapper.builder().build(),
                    props,
                    Clock.fixed(NOW, ZoneOffset.UTC));

    private final AtomicInteger actionRuns = new AtomicInteger();

    private IdempotentResult action() {
        actionRuns.incrementAndGet();
        return new IdempotentResult(201, Map.of("Location", "/x"), Map.of("id", "1"), RESOURCE);
    }

    private record Req(String title) {}

    @Test
    void firstExecutionClaimsRunsActionAndStoresTheSerialisedResponse() {
        when(repository.claim(
                        eq("alice"),
                        eq(KEY),
                        anyString(),
                        eq(NOW),
                        eq(NOW.plus(Duration.ofHours(24)))))
                .thenReturn(true);

        IdempotentResponse result = service.execute("alice", KEY, new Req("a"), this::action);

        assertThat(result.replayed()).isFalse();
        assertThat(result.status()).isEqualTo(201);
        assertThat(result.body()).isEqualTo("{\"id\":\"1\"}");
        assertThat(actionRuns).hasValue(1);
        verify(repository)
                .complete("alice", KEY, 201, "{\"Location\":\"/x\"}", "{\"id\":\"1\"}", RESOURCE);
    }

    @Test
    void conflictWithSameHashReplaysStoredResponseWithoutRunningTheAction() {
        String hash = RequestHasher.hash(new Req("a"));
        when(repository.claim(any(), any(), any(), any(), any())).thenReturn(false);
        when(repository.find("alice", KEY))
                .thenReturn(
                        Optional.of(
                                new IdempotencyRepository.StoredKey(
                                        hash,
                                        201,
                                        "{\"Location\":\"/stored\"}",
                                        "{\"id\":\"stored\"}")));

        IdempotentResponse result = service.execute("alice", KEY, new Req("a"), this::action);

        assertThat(result.replayed()).isTrue();
        assertThat(result.status()).isEqualTo(201);
        assertThat(result.headers()).containsEntry("Location", "/stored");
        assertThat(result.body()).isEqualTo("{\"id\":\"stored\"}");
        assertThat(actionRuns).hasValue(0);
        verify(repository, never()).complete(any(), any(), anyInt(), any(), any(), any());
    }

    @Test
    void conflictWithDifferentHashIsKeyReuseAndRunsNothing() {
        when(repository.claim(any(), any(), any(), any(), any())).thenReturn(false);
        when(repository.find("alice", KEY))
                .thenReturn(
                        Optional.of(
                                new IdempotencyRepository.StoredKey(
                                        RequestHasher.hash(new Req("a")), 201, "{}", "{}")));

        assertThatThrownBy(() -> service.execute("alice", KEY, new Req("other"), this::action))
                .isInstanceOf(IdempotencyKeyReuseException.class);
        assertThat(actionRuns).hasValue(0);
    }

    @Test
    void rowVanishingAfterConflictRetriesTheClaimOnceAndRunsTheAction() {
        when(repository.claim(any(), any(), any(), any(), any())).thenReturn(false, true);
        when(repository.find("alice", KEY)).thenReturn(Optional.empty());

        IdempotentResponse result = service.execute("alice", KEY, new Req("a"), this::action);

        assertThat(result.replayed()).isFalse();
        assertThat(actionRuns).hasValue(1);
        verify(repository, org.mockito.Mockito.times(2)).claim(any(), any(), any(), any(), any());
    }

    @Test
    void rowVanishingTwiceFailsInsteadOfLooping() {
        when(repository.claim(any(), any(), any(), any(), any())).thenReturn(false);
        when(repository.find("alice", KEY)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.execute("alice", KEY, new Req("a"), this::action))
                .isInstanceOf(IllegalStateException.class);
        verify(repository, org.mockito.Mockito.times(2)).claim(any(), any(), any(), any(), any());
    }

    @Test
    void actionFailurePropagatesAndStoresNothing() {
        when(repository.claim(any(), any(), any(), any(), any())).thenReturn(true);

        assertThatThrownBy(() ->
                        service.execute(
                                "alice",
                                KEY,
                                new Req("a"),
                                () -> {
                                    throw new IllegalStateException("boom");
                                }))
                .isInstanceOf(IllegalStateException.class);
        verify(repository, never()).complete(any(), any(), anyInt(), any(), any(), any());
    }
}
