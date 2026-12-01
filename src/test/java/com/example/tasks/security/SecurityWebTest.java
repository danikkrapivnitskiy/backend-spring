package com.example.tasks.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.config.AppConfig;
import com.example.tasks.support.SecurityTestController;
import com.example.tasks.support.TestTokens;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@Epic("Task service")
@Feature("Security")
@Story("JWT validation")
@WebMvcTest(controllers = SecurityTestController.class)
@Import({
    SecurityTestController.class,
    AppConfig.class,
    SecurityConfig.class,
    OwnerContextWebConfig.class
})
@ActiveProfiles("test")
class SecurityWebTest {

    private static final String URL = "/secured/owner";

    @Autowired MockMvc mvc;

    private ResultActions getWith(String token) throws Exception {
        return mvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private void assertUnauthorized(ResultActions result) throws Exception {
        result.andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().exists("WWW-Authenticate"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.correlationId").isNotEmpty());
    }

    @Test
    void validTokenIsAcceptedAndOwnerResolved() throws Exception {
        getWith(TestTokens.valid("alice"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerId").value("alice"))
                .andExpect(jsonPath("$.displayName").value("alice"));
    }

    @Test
    void nameClaimBecomesDisplayName() throws Exception {
        String token =
                TestTokens.signedWithTestKey(
                        TestTokens.claims("alice", Duration.ofHours(1))
                                .claim("name", "Alice A.")
                                .build());
        getWith(token).andExpect(jsonPath("$.displayName").value("Alice A."));
    }

    @Test
    void missingTokenIs401Problem() throws Exception {
        assertUnauthorized(mvc.perform(get(URL)));
    }

    @Test
    void correlationIdFromRequestHeaderIsInThe401Body() throws Exception {
        mvc.perform(get(URL).header("X-Correlation-Id", "abc-12345678"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.correlationId").value("abc-12345678"))
                .andExpect(header().string("X-Correlation-Id", "abc-12345678"));
    }

    @Test
    void tokenSignedWithDifferentKeyIs401() throws Exception {
        assertUnauthorized(
                getWith(
                        TestTokens.signedWithOtherKey(
                                TestTokens.claims("mallory", Duration.ofHours(1)).build())));
    }

    @Test
    void expiredTokenIs401() throws Exception {
        // Well past the validator's default 60 s clock skew
        assertUnauthorized(
                getWith(
                        TestTokens.signedWithTestKey(
                                TestTokens.claims("alice", Duration.ofHours(-1)).build())));
    }

    @Test
    void hs256TokenIs401() throws Exception {
        assertUnauthorized(getWith(TestTokens.hs256("alice")));
    }

    @Test
    void algNoneTokenIs401() throws Exception {
        assertUnauthorized(getWith(TestTokens.algNone("alice")));
    }

    @Test
    void tokenWithoutSubIs401() throws Exception {
        assertUnauthorized(
                getWith(
                        TestTokens.signedWithTestKey(
                                TestTokens.claims(null, Duration.ofHours(1))
                                        .claim("name", "x")
                                        .build())));
    }

    @Test
    void tokenWithNulInSubIs401() throws Exception {
        assertUnauthorized(getWith(TestTokens.valid("al\u0000ice")));
    }

    @Test
    void tokenWithoutExpIs401() throws Exception {
        JwtClaimsSet noExp = JwtClaimsSet.builder().subject("alice").claim("name", "x").build();
        assertUnauthorized(getWith(TestTokens.signedWithTestKey(noExp)));
    }

    @Test
    void garbageBearerIs401() throws Exception {
        assertUnauthorized(getWith("not-a-jwt"));
    }
}
