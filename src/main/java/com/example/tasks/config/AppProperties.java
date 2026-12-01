package com.example.tasks.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** All application-specific settings; defaults live only in application.yml. */
@Validated
@ConfigurationProperties("app")
public record AppProperties(
        @Valid @NotNull Pagination pagination,
        @Valid @NotNull Idempotency idempotency,
        @Valid @NotNull Observability observability,
        @Valid @NotNull OpenApi openapi,
        @Valid @NotNull Security security) {

    public record Pagination(@Min(1) int defaultSize, @Min(1) int maxSize) {

        // Cross-field rule: the default page size must never exceed the cap
        @AssertTrue(message = "app.pagination.default-size must not exceed app.pagination.max-size")
        boolean isDefaultSizeWithinMax() {
            return defaultSize <= maxSize;
        }
    }

    public record Idempotency(
            @NotNull Duration ttl, @NotNull Boolean cleanupEnabled, @NotBlank String cleanupCron) {}

    public record Observability(@Min(1) int slowSqlMs, @NotBlank String correlationHeader) {}

    public record OpenApi(@NotNull Boolean enabled) {}

    /** {@code issuer} is optional: validated only when set. */
    public record Security(@NotBlank String publicKeyLocation, String issuer) {}
}
