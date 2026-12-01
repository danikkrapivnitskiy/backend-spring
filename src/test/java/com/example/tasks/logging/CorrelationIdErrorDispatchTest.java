package com.example.tasks.logging;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.TestTokens;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Needs a real servlet container: MockMvc never performs the ERROR dispatch. A path the firewall
 * rejects ends in sendError, Tomcat re-dispatches to /error, and security answers 401 there.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CorrelationIdErrorDispatchTest extends AbstractIntegrationTest {

    @LocalServerPort int port;

    private HttpResponse<String> get(String path, String bearer) throws Exception {
        HttpRequest.Builder req =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (bearer != null) {
            req.header("Authorization", "Bearer " + bearer);
        }
        return HttpClient.newHttpClient().send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void errorDispatch401CarriesCorrelationIdInBodyAndHeader() throws Exception {
        // ';' in the path is rejected by the strict firewall -> sendError -> ERROR dispatch
        HttpResponse<String> response = get("/tasks;x=1", "not-a-valid-token");

        assertThat(response.statusCode()).isEqualTo(401);
        JsonNode body = JsonMapper.builder().build().readTree(response.body());
        assertThat(body.get("code").asString()).isEqualTo("UNAUTHORIZED");
        assertThat(body.get("correlationId").isNull()).isFalse();
        // One id for the whole request: the ERROR dispatch must not generate a second one
        assertThat(response.headers().firstValue("X-Correlation-Id"))
                .contains(body.get("correlationId").asString());
    }

    @Test
    void normalRequestStillGetsASingleCorrelationId() throws Exception {
        HttpResponse<String> response = get("/no/such/route", TestTokens.valid("alice"));

        assertThat(response.statusCode()).isEqualTo(404);
        assertThat(response.headers().allValues("X-Correlation-Id")).hasSize(1);
    }
}
