package com.example.tasks.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.TaskFixtures;
import com.example.tasks.support.TestTokens;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Full context under the dev profile; the datasource still comes from Testcontainers. */
@AutoConfigureMockMvc
@ActiveProfiles(profiles = "dev", inheritProfiles = false)
class SecurityDevProfileTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    @Test
    void tokenSignedWithTheDemoKeyIsAccepted() throws Exception {
        String token =
                TestTokens.signedWithDevKey(
                        TestTokens.claims("alice", Duration.ofHours(1)).build());
        mvc.perform(get("/api/v1/categories").header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/categories")).andExpect(status().isUnauthorized());
    }

    @Test
    void tokenSignedWithTheTestKeyIsRejected() throws Exception {
        mvc.perform(
                        get("/api/v1/categories")
                                .header(HttpHeaders.AUTHORIZATION, TaskFixtures.bearer("alice")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void openApiAndSwaggerUiArePublicInDev() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk());
        mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
    }
}
