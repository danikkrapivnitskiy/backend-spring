package com.example.tasks.logging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

import com.example.tasks.support.AbstractIntegrationTest;
import com.example.tasks.support.TestTokens;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.health.actuate.endpoint.HealthEndpointGroups;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;

/**
 * RANDOM_PORT starts the separate management server (a MOCK context would serve actuator on the
 * main one).
 */
// Random management port: several Spring contexts may run in one JVM
@Epic("Task service")
@Feature("Observability")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1"})
class ActuatorTest extends AbstractIntegrationTest {

    @LocalServerPort int port;

    @LocalManagementPort int managementPort;

    @Autowired HealthEndpointGroups groups;

    @Value("${management.server.address}")
    String managementAddress;

    private HttpResponse<String> get(int onPort, String path, String bearer) throws Exception {
        HttpRequest.Builder req =
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + onPort + path));
        if (bearer != null) {
            req.header("Authorization", "Bearer " + bearer);
        }
        return HttpClient.newHttpClient().send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void livenessAndReadinessAreServedOnTheMainPortWithoutToken() throws Exception {
        assertThat(get(port, "/actuator/health/liveness", null).statusCode()).isEqualTo(200);
        HttpResponse<String> readiness = get(port, "/actuator/health/readiness", null);
        assertThat(readiness.statusCode()).isEqualTo(200);
        assertThat(readiness.body()).contains("\"status\":\"UP\"");
    }

    @Test
    void healthGroupsAlsoWorkOnTheManagementPort() throws Exception {
        assertThat(get(managementPort, "/actuator/health/liveness", null).body()).contains("UP");
        // readiness includes the database
        assertThat(get(managementPort, "/actuator/health/readiness", null).body()).contains("UP");
        assertThat(groups.get("readiness").isMember("db")).isTrue();
        assertThat(groups.get("liveness").isMember("db")).isFalse();
    }

    @Test
    void prometheusIsOnTheManagementPortWithStandardMetrics() throws Exception {
        HttpResponse<String> response = get(managementPort, "/actuator/prometheus", null);

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains(
                        "jvm_memory_used_bytes",
                        "hikaricp_connections_active",
                        "process_uptime_seconds",
                        "application_started_time_seconds");
        // http_server_requests appears once a request was served
        get(port, "/actuator/health/liveness", null);
        assertThat(get(managementPort, "/actuator/prometheus", null).body())
                .contains("http_server_requests_seconds");
    }

    @Test
    void mainPortDoesNotServePrometheusOrInfo() throws Exception {
        assertThat(get(port, "/actuator/prometheus", null).statusCode()).isEqualTo(401);
        assertThat(get(port, "/actuator/prometheus", TestTokens.valid("alice")).statusCode())
                .isEqualTo(404);
        assertThat(get(port, "/actuator/info", TestTokens.valid("alice")).statusCode())
                .isEqualTo(404);
        assertThat(get(port, "/actuator/health", TestTokens.valid("alice")).statusCode())
                .isEqualTo(404);
    }

    @Test
    void infoShowsBuildInformation() throws Exception {
        HttpResponse<String> info = get(managementPort, "/actuator/info", null);

        assertThat(info.statusCode()).isEqualTo(200);
        assertThat(info.body()).contains("\"build\"", "\"version\"", "\"name\":\"task-service\"");
    }

    // Skipped (not failed) on hosts without a non-loopback IPv4 address, e.g. an isolated CI
    // container:
    // without such an address there is no external interface to probe, so the check cannot be made.
    @Test
    void managementPortIsBoundToLoopbackOnly() throws Exception {
        assertThat(managementAddress).isEqualTo("127.0.0.1");
        Optional<InetAddress> external =
                Collections.list(NetworkInterface.getNetworkInterfaces()).stream()
                        .flatMap(networkInterface ->
                                Collections.list(networkInterface.getInetAddresses()).stream())
                        .filter(address ->
                                !address.isLoopbackAddress()
                                        && !address.isLinkLocalAddress()
                                        && address instanceof java.net.Inet4Address)
                        .findFirst();
        assumeThat(external)
                .as("SKIPPED: host has no non-loopback IPv4 address to probe")
                .isPresent();

        try (Socket socket = new Socket()) {
            org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                            socket.connect(
                                    new InetSocketAddress(external.get(), managementPort), 1000))
                    .isInstanceOf(java.io.IOException.class);
        }
    }
}
