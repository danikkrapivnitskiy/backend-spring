package com.example.tasks.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.tasks.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Generated OpenAPI document under the dev profile: Bearer scheme and the documented endpoints. */
@AutoConfigureMockMvc
@ActiveProfiles(profiles = "dev", inheritProfiles = false)
class OpenApiDocsTest extends AbstractIntegrationTest {

    @Autowired MockMvc mvc;

    @Autowired JsonMapper json;

    private JsonNode spec() throws Exception {
        String body =
                mvc.perform(get("/v3/api-docs"))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return json.readTree(body);
    }

    @Test
    void declaresBearerJwtSchemeAndGlobalRequirement() throws Exception {
        JsonNode spec = spec();
        JsonNode scheme = spec.at("/components/securitySchemes/bearerAuth");
        assertThat(scheme.get("type").asString()).isEqualTo("http");
        assertThat(scheme.get("scheme").asString()).isEqualTo("bearer");
        assertThat(scheme.get("bearerFormat").asString()).isEqualTo("JWT");
        assertThat(spec.at("/security/0/bearerAuth").isArray()).isTrue();
    }

    @Test
    void documentsEveryEndpointAndItsPreconditionHeaders() throws Exception {
        JsonNode paths = spec().get("paths");
        assertThat(paths.propertyNames())
                .containsExactlyInAnyOrder(
                        "/api/v1/tasks",
                        "/api/v1/tasks/{id}",
                        "/api/v1/tasks/{id}/status",
                        "/api/v1/categories");
        // the resolved owner is not a client-supplied parameter
        assertThat(paths.at("/~1api~1v1~1tasks/get/parameters").toString()).doesNotContain("owner");
        assertThat(headerParams(paths.at("/~1api~1v1~1tasks/post"))).contains("Idempotency-Key");
        assertThat(headerParams(paths.at("/~1api~1v1~1tasks~1{id}/get"))).contains("If-None-Match");
        assertThat(headerParams(paths.at("/~1api~1v1~1tasks~1{id}~1status/patch")))
                .contains("If-Match");
    }

    private static java.util.List<String> headerParams(JsonNode operation) {
        java.util.List<String> names = new java.util.ArrayList<>();
        operation
                .get("parameters")
                .forEach(parameter -> {
                    if ("header".equals(parameter.get("in").asString())) {
                        names.add(parameter.get("name").asString());
                    }
                });
        return names;
    }
}
