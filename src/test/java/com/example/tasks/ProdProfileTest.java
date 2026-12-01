package com.example.tasks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.TaskFixtures;
import com.example.tasks.support.TestTokens;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The real prod profile; its env-only placeholders are filled with the Testcontainers DB and the
 * test key.
 */
@Epic("Task service")
@Feature("Security")
@Story("Prod profile")
@AutoConfigureMockMvc
@ActiveProfiles(profiles = "prod", inheritProfiles = false)
class ProdProfileTest extends AbstractIntegrationTest {

    private static final String ISSUER = "https://issuer.test";

    private static String issuedBearer(String sub, String issuer) {
        return "Bearer "
                + TestTokens.signedWithTestKey(
                        TestTokens.claims(sub, Duration.ofHours(1)).issuer(issuer).build());
    }

    @DynamicPropertySource
    static void prodEnvironment(DynamicPropertyRegistry registry) {
        registry.add("DB_URL", () -> POSTGRES.getJdbcUrl() + "&sslmode=disable");
        registry.add("DB_USER", POSTGRES::getUsername);
        registry.add("DB_PASSWORD", POSTGRES::getPassword);
        registry.add("APP_PUBLIC_KEY_LOCATION", () -> "classpath:test/test-public.pem");
        registry.add("APP_ISSUER", () -> ISSUER);
    }

    @Autowired MockMvc mvc;

    @Autowired ApplicationContext context;

    @Autowired Environment env;

    @Test
    void devSurfacesAreAbsentUnderProd() throws Exception {
        String auth = issuedBearer("alice", ISSUER);
        for (String path : new String[] {"/v3/api-docs", "/swagger-ui/index.html"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, auth))
                    .andExpect(status().isNotFound());
        }
        mvc.perform(get("/v3/api-docs").header(HttpHeaders.AUTHORIZATION, auth))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void healthIsPublicAndTokenProtectsTheRest() throws Exception {
        // Actuator runs on the management port (see ActuatorTest); on the main chain health is
        // public
        // (404, not 401) and everything else, actuator paths included, needs a token
        mvc.perform(get("/actuator/health")).andExpect(status().isNotFound());
        mvc.perform(get("/actuator/info")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/categories")).andExpect(status().isUnauthorized());
        mvc.perform(
                        get("/api/v1/categories")
                                .header(HttpHeaders.AUTHORIZATION, issuedBearer("alice", ISSUER)))
                .andExpect(status().isOk());
        mvc.perform(
                        get("/api/v1/categories")
                                .header(
                                        HttpHeaders.AUTHORIZATION,
                                        issuedBearer("alice", "https://other.test")))
                .andExpect(status().isUnauthorized());
        mvc.perform(
                        get("/api/v1/categories")
                                .header(HttpHeaders.AUTHORIZATION, TaskFixtures.bearer("alice")))
                .andExpect(status().isUnauthorized());
    }

    // The printed JSON is not asserted: the console appender is process-global and shared by cached
    // contexts.
    // A real run of the packaged jar is the recorded evidence (docs/06-observability.md).
    @Test
    void consoleLoggingIsEcsStructuredWithoutPatternOverride() {
        assertThat(env.getProperty("logging.structured.format.console")).isEqualTo("ecs");
        assertThat(env.getProperty("logging.pattern.console")).isNull();
    }
}
