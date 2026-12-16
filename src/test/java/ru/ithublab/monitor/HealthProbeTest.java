package ru.ithublab.monitor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static ru.ithublab.monitor.MonitorStore.Reason.*;
import static ru.ithublab.monitor.MonitorStore.Status.*;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class HealthProbeTest {
    private HttpServer server;
    private String base;

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.start();
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void understandsActuatorUpAndDown() {
        assertThat(check("/up", 200, "{\"status\":\"UP\"}").status()).isEqualTo(UP);
        var down = check("/down", 503, "{\"status\":\"DOWN\"}");
        assertThat(down.status()).isEqualTo(DOWN);
        assertThat(down.reason()).isEqualTo(STATUS_DOWN);
        assertThat(down.httpStatus()).isEqualTo(503);
    }

    @Test
    void recordsHttpErrorsAndMalformedPayloads() {
        assertThat(check("/error", 502, "").reason()).isEqualTo(HTTP_ERROR);
        assertThat(check("/bad", 200, "not json").reason()).isEqualTo(INVALID_RESPONSE);
        assertThat(check("/missing", 200, "{}").reason()).isEqualTo(INVALID_RESPONSE);
        assertThat(check("/oversized", 200, "x".repeat(16500)).reason()).isEqualTo(INVALID_RESPONSE);
    }

    @Test
    void refusesToFollowRedirectsAndEnforcesConfiguredUrls() {
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().set("Location", base + "/up");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        var probe = probe(base + "/redirect");
        assertThat(probe.check(base + "/redirect").reason()).isEqualTo(HTTP_ERROR);
        assertThat(probe.check(base + "/up").reason()).isEqualTo(TARGET_NOT_ALLOWED);
        assertThatThrownBy(() -> probe.requireAllowed("file:///sample.json"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private MonitorStore.Result check(String path, int code, String json) {
        server.createContext(path, exchange -> {
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
            try (var output = exchange.getResponseBody()) {
                output.write(body);
            }
        });
        return probe(base + path).check(base + path);
    }

    private HealthProbe probe(String target) {
        var settings = new MonitorApplication.Settings(Duration.ofMinutes(3), List.of(target),
                "admin", "", "reader", "");
        return new HealthProbe(new ObjectMapper(), settings);
    }
}
