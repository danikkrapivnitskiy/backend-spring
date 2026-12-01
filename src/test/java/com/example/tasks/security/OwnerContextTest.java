package com.example.tasks.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class OwnerContextTest {

    private static Jwt jwt(Map<String, Object> extra) {
        Map<String, Object> claims = new HashMap<>(extra);
        claims.put("sub", "user-1");
        return new Jwt(
                "t", Instant.now(), Instant.now().plusSeconds(60), Map.of("alg", "RS256"), claims);
    }

    @Test
    void nameWinsOverPreferredUsername() {
        OwnerContext context =
                OwnerContext.from(jwt(Map.of("name", "Alice", "preferred_username", "alice")));
        assertThat(context).isEqualTo(new OwnerContext("user-1", "Alice"));
    }

    @Test
    void preferredUsernameWhenNameMissingOrBlank() {
        assertThat(OwnerContext.from(jwt(Map.of("preferred_username", "alice"))).displayName())
                .isEqualTo("alice");
        assertThat(
                        OwnerContext.from(jwt(Map.of("name", "  ", "preferred_username", "alice")))
                                .displayName())
                .isEqualTo("alice");
    }

    @Test
    void nonStringNameClaimFallsBackInsteadOfThrowing() {
        assertThat(
                        OwnerContext.from(jwt(Map.of("name", 42, "preferred_username", "alice")))
                                .displayName())
                .isEqualTo("alice");
        assertThat(OwnerContext.from(jwt(Map.of("name", Map.of("first", "A")))).displayName())
                .isEqualTo("user-1");
    }

    @Test
    void subWhenNoNameClaims() {
        assertThat(OwnerContext.from(jwt(Map.of())).displayName()).isEqualTo("user-1");
    }

    @Test
    void nameContainingNulIsTreatedAsAbsent() {
        assertThat(
                        OwnerContext.from(
                                        jwt(
                                                Map.of(
                                                        "name",
                                                        "Al\u0000ice",
                                                        "preferred_username",
                                                        "alice")))
                                .displayName())
                .isEqualTo("alice");
        assertThat(OwnerContext.from(jwt(Map.of("name", "Al\u0000ice"))).displayName())
                .isEqualTo("user-1");
    }
}
