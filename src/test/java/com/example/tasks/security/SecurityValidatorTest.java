package com.example.tasks.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Confirms the "issuer is validated only when set" contract documented on AppProperties.Security.
 */
class SecurityValidatorTest {

    private static Jwt jwt(String iss) {
        Instant exp = Instant.now().plusSeconds(60);
        Map<String, Object> claims = new HashMap<>(Map.of("sub", "u", "exp", exp));
        if (iss != null) {
            claims.put("iss", iss);
        }
        return new Jwt("t", Instant.now().minusSeconds(5), exp, Map.of("alg", "RS256"), claims);
    }

    @Test
    void issuerIsNotCheckedWhenNotConfigured() {
        assertThat(SecurityConfig.validator(null).validate(jwt("anything")).hasErrors()).isFalse();
        assertThat(SecurityConfig.validator("").validate(jwt(null)).hasErrors()).isFalse();
    }

    @Test
    void configuredIssuerMustMatch() {
        assertThat(SecurityConfig.validator("https://idp").validate(jwt("https://idp")).hasErrors())
                .isFalse();
        assertThat(
                        SecurityConfig.validator("https://idp")
                                .validate(jwt("https://evil"))
                                .hasErrors())
                .isTrue();
        assertThat(SecurityConfig.validator("https://idp").validate(jwt(null)).hasErrors())
                .isTrue();
    }
}
