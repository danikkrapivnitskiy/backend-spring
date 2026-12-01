package com.example.tasks.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI metadata and the Bearer JWT scheme. Springdoc itself is switched on only in dev. Error
 * codes: docs/04.
 */
@Configuration
class OpenApiConfig {

    private static final String BEARER = "bearerAuth";

    @Bean
    OpenAPI openApi() {
        return new OpenAPI()
                .info(
                        new Info()
                                .title("Task Service API")
                                .version("v1")
                                .description(
                                        "Tasks owned by the authenticated user. Errors are RFC 9457 problem+json."))
                .components(
                        new Components()
                                .addSecuritySchemes(
                                        BEARER,
                                        new SecurityScheme()
                                                .type(SecurityScheme.Type.HTTP)
                                                .scheme("bearer")
                                                .bearerFormat("JWT")
                                                .description(
                                                        "RS256 JWT. In dev mint one with scripts/mint-token.sh and paste it here.")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER));
    }
}
