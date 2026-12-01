package com.example.tasks.security;

import io.swagger.v3.oas.annotations.Hidden;
import org.springframework.security.oauth2.jwt.Jwt;

/** The authenticated owner, derived only from the JWT; never from request input. */
@Hidden // resolved from the JWT, not a request parameter
public record OwnerContext(String ownerId, String displayName) {

    public static OwnerContext from(Jwt jwt) {
        String sub = jwt.getSubject();
        return new OwnerContext(
                sub,
                firstNonBlank(
                        stringClaim(jwt, "name"), stringClaim(jwt, "preferred_username"), sub));
    }

    // Claims are attacker-shaped JSON: a non-string value must not throw, just be ignored
    private static String stringClaim(Jwt jwt, String name) {
        return jwt.getClaim(name) instanceof String value ? value : null;
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            // NUL cannot be stored in a PostgreSQL text column; a name with one is treated as
            // absent
            if (candidate != null && !candidate.isBlank() && candidate.indexOf('\u0000') < 0) {
                return candidate;
            }
        }
        throw new IllegalArgumentException("No usable display name");
    }
}
