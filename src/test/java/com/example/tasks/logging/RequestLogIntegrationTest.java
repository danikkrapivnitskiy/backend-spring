package com.example.tasks.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import ch.qos.logback.classic.spi.ILoggingEvent;
import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.LogCapture;
import com.example.tasks.support.TestTokens;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * Real container: covers ordering relative to CorrelationIdFilter/security and the ERROR dispatch.
 */
@Epic("Task service")
@Feature("Observability")
@Story("Request log")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RequestLogIntegrationTest extends AbstractIntegrationTest {

    @LocalServerPort int port;

    private HttpResponse<String> get(String path, String bearer) throws Exception {
        HttpRequest.Builder req =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                        .header("X-Correlation-Id", "it-corr-12345");
        if (bearer != null) {
            req.header("Authorization", "Bearer " + bearer);
        }
        return HttpClient.newHttpClient().send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    private static List<String> lines(LogCapture logs) {
        return logs.events(RequestLogFilter.class).stream()
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    @Test
    void authenticatedRequestLogsSubAndCorrelationIdWithoutQueryOrToken() throws Exception {
        String token = TestTokens.valid("alice");
        try (LogCapture logs = LogCapture.root()) {
            assertThat(get("/api/v1/categories?secret=Q1", token).statusCode()).isEqualTo(200);

            await().atMost(Duration.ofSeconds(3))
                    .untilAsserted(() -> assertThat(lines(logs)).hasSize(1));
            assertThat(lines(logs))
                    .first()
                    .asString()
                    .matches("GET /api/v1/categories -> 200 in \\d+ ms sub=alice");
            assertThat(logs.events(RequestLogFilter.class).getFirst().getMDCPropertyMap())
                    .containsEntry("correlationId", "it-corr-12345");
            // Nothing logged anywhere during the request may contain the JWT, header name or query
            // value
            assertThat(logs.events())
                    .allSatisfy(event -> {
                        assertThat(event.getFormattedMessage())
                                .doesNotContain(token, "Bearer", "Authorization", "Q1");
                        assertThat(event.getMDCPropertyMap().values())
                                .noneMatch(value -> value.contains(token));
                    });
        }
    }

    @Test
    void securityRejectedRequestIsLoggedOnceWithCorrelationId() throws Exception {
        try (LogCapture logs = LogCapture.root()) {
            assertThat(get("/api/v1/categories", "forged.jwt.value").statusCode()).isEqualTo(401);

            await().atMost(Duration.ofSeconds(3))
                    .untilAsserted(() -> assertThat(lines(logs)).hasSize(1));
            assertThat(lines(logs))
                    .first()
                    .asString()
                    .matches("GET /api/v1/categories -> 401 in \\d+ ms sub=-");
            assertThat(logs.events(RequestLogFilter.class).getFirst().getMDCPropertyMap())
                    .containsEntry("correlationId", "it-corr-12345");
            assertThat(logs.events())
                    .noneMatch(event -> event.getFormattedMessage().contains("forged.jwt.value"));
        }
    }

    @Test
    void errorDispatchDoesNotLogASecondLine() throws Exception {
        // ';' makes the firewall call sendError -> Tomcat ERROR dispatch to /error -> 401
        try (LogCapture logs = LogCapture.root()) {
            assertThat(get("/tasks;x=1", "not-a-valid-token").statusCode()).isEqualTo(401);

            // The line is written after the container finished the ERROR dispatch, possibly after
            // the client returned
            await().atMost(Duration.ofSeconds(3))
                    .untilAsserted(() -> assertThat(lines(logs)).hasSize(1));
            Thread.sleep(300);
            assertThat(lines(logs))
                    .hasSize(1)
                    .first()
                    .asString()
                    .matches("GET /tasks;x=1 -> 401 in \\d+ ms sub=-");
        }
    }
}
