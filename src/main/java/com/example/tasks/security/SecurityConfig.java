package com.example.tasks.security;

import com.example.tasks.config.AppProperties;
import java.io.IOException;
import java.io.InputStream;
import java.security.interfaces.RSAPublicKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.boot.actuate.autoconfigure.web.server.ConditionalOnManagementPort;
import org.springframework.boot.actuate.autoconfigure.web.server.ManagementPortType;
import org.springframework.boot.security.autoconfigure.actuate.web.servlet.EndpointRequest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.Resource;
import org.springframework.core.io.ResourceLoader;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.json.JsonMapper;

/** Stateless JWT resource server: RS256 only, key and issuer come from {@code app.security.*}. */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

    // The single list of unauthenticated paths; optional entries are switched by AppProperties
    private static String[] publicPaths(AppProperties props) {
        List<String> paths = new ArrayList<>(List.of("/actuator/health/**"));
        if (props.openapi().enabled()) {
            paths.addAll(
                    List.of(
                            "/v3/api-docs",
                            "/v3/api-docs/**",
                            "/swagger-ui.html",
                            "/swagger-ui/**"));
        }
        return paths.toArray(String[]::new);
    }

    /**
     * Endpoints on the separate management port need no token: that port is bound to loopback. The
     * matcher is context-aware and never matches on the main port, whose rules stay the list above.
     */
    @Bean
    @Order(1)
    @ConditionalOnManagementPort(ManagementPortType.DIFFERENT)
    SecurityFilterChain managementFilterChain(HttpSecurity http) throws Exception {
        return http.securityMatcher(EndpointRequest.toAnyEndpoint())
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .build();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AppProperties props, JsonMapper json)
            throws Exception {
        SecurityProblemHandler problems = new SecurityProblemHandler(json);
        return http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(
                        session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests ->
                        requests.requestMatchers(publicPaths(props))
                                .permitAll()
                                .anyRequest()
                                .authenticated())
                // The one place for the handlers: the resource-server configurer also registers
                // them
                // with exception handling, so anonymous and denied requests use them too
                .oauth2ResourceServer(resourceServer ->
                        resourceServer
                                .jwt(Customizer.withDefaults())
                                .authenticationEntryPoint(problems)
                                .accessDeniedHandler(problems))
                .build();
    }

    /**
     * Declaring our own decoder makes Boot's auto-configured one back off, so the key is bound only
     * from {@code app.security.public-key-location} (no spring.security.oauth2.resourceserver.*
     * property).
     */
    @Bean
    JwtDecoder jwtDecoder(AppProperties props, ResourceLoader loader) throws IOException {
        Resource location = loader.getResource(props.security().publicKeyLocation());
        RSAPublicKey key;
        try (InputStream in = location.getInputStream()) {
            key = RsaKeyConverters.x509().convert(in);
        }
        NimbusJwtDecoder decoder =
                NimbusJwtDecoder.withPublicKey(key)
                        .signatureAlgorithm(SignatureAlgorithm.RS256)
                        .build();
        decoder.setJwtValidator(validator(props.security().issuer()));
        return decoder;
    }

    static OAuth2TokenValidator<Jwt> validator(String issuer) {
        // Default validators accept a missing exp, so presence of sub and exp is enforced
        // explicitly.
        // NUL in sub is rejected here: Postgres text cannot store it and it would surface as a 500
        // later
        OAuth2TokenValidator<Jwt> base =
                issuer == null || issuer.isBlank()
                        ? JwtValidators.createDefault()
                        : JwtValidators.createDefaultWithIssuer(issuer);
        return new DelegatingOAuth2TokenValidator<>(
                base,
                new JwtClaimValidator<Object>("sub", SecurityConfig::isUsableSubject),
                new JwtClaimValidator<Object>("exp", Objects::nonNull));
    }

    private static boolean isUsableSubject(Object subject) {
        return subject instanceof String text && !text.isBlank() && text.indexOf('\0') < 0;
    }
}
