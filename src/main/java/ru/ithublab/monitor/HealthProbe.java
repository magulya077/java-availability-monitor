package ru.ithublab.monitor;

import static ru.ithublab.monitor.MonitorStore.Reason.*;
import static ru.ithublab.monitor.MonitorStore.Status.*;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
class HealthProbe {
    private static final int TIMEOUT_MS = 2500;
    private static final int BODY_LIMIT = 16384;

    private final ObjectMapper json;
    private final Set<String> allowedUrls;

    HealthProbe(ObjectMapper json, MonitorApplication.Settings settings) {
        this.json = json;
        this.allowedUrls = settings.allowedUrls().stream()
                .map(HealthProbe::normalize)
                .collect(Collectors.toUnmodifiableSet());
    }

    String requireAllowed(String value) {
        String normalized = normalize(value);
        if (!allowedUrls.contains(normalized)) {
            throw new IllegalArgumentException("Endpoint is not included in MONITOR_ALLOWED_URLS");
        }
        return normalized;
    }

    MonitorStore.Result check(String value) {
        long started = System.nanoTime();
        URI uri;
        try {
            uri = URI.create(requireAllowed(value));
        } catch (IllegalArgumentException ex) {
            return result(DOWN, TARGET_NOT_ALLOWED, null, started);
        }

        HttpURLConnection conn = null;
        Integer status = null;
        try {
            conn = (HttpURLConnection) uri.toURL().openConnection(java.net.Proxy.NO_PROXY);
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(TIMEOUT_MS);
            conn.setReadTimeout(TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/json");
            status = conn.getResponseCode();
            if ((status < 200 || status >= 300) && status != 503) {
                return result(DOWN, HTTP_ERROR, status, started);
            }

            try (InputStream body = status == 503 ? conn.getErrorStream() : conn.getInputStream()) {
                if (body == null) return result(DOWN, HTTP_ERROR, status, started);
                byte[] raw = body.readNBytes(BODY_LIMIT + 1);
                if (raw.length > BODY_LIMIT) return result(DOWN, INVALID_RESPONSE, status, started);
                JsonNode payload = json.reader().with(com.fasterxml.jackson.databind.DeserializationFeature
                        .FAIL_ON_TRAILING_TOKENS).readTree(raw);
                String state = payload == null ? "" : payload.path("status").asText("");
                if ("DOWN".equals(state)) return result(DOWN, STATUS_DOWN, status, started);
                if ("UP".equals(state) && status < 300) return result(UP, OK, status, started);
                return result(DOWN, status == 503 ? HTTP_ERROR : INVALID_RESPONSE, status, started);
            } catch (com.fasterxml.jackson.core.JacksonException ex) {
                return result(DOWN, status == 503 ? HTTP_ERROR : INVALID_RESPONSE, status, started);
            }
        } catch (SocketTimeoutException ex) {
            return result(DOWN, TIMEOUT, status, started);
        } catch (UnknownHostException ex) {
            return result(DOWN, DNS_ERROR, status, started);
        } catch (IOException ex) {
            return result(DOWN, CONNECTION_ERROR, status, started);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String normalize(String value) {
        if (value == null) throw new IllegalArgumentException("Health URL is required");
        URI uri = URI.create(value.trim());
        if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
                || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null
                || uri.getRawQuery() != null || uri.getPort() > 65535) {
            throw new IllegalArgumentException("Use an explicit HTTP(S) health URL without parameters or credentials");
        }
        return uri.normalize().toASCIIString();
    }

    private static MonitorStore.Result result(MonitorStore.Status status, MonitorStore.Reason reason,
                                              Integer code, long started) {
        return new MonitorStore.Result(status, reason, code, (int) Duration.ofNanos(System.nanoTime() - started).toMillis());
    }
}
