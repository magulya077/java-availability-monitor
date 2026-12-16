package ru.ithublab.monitor;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
class MonitorStore {
    enum Status { UP, DOWN }
    enum Reason { OK, STATUS_DOWN, HTTP_ERROR, TIMEOUT, DNS_ERROR, CONNECTION_ERROR, INVALID_RESPONSE, TARGET_NOT_ALLOWED }

    record Service(long id, String name, String healthUrl, Instant createdAt) {}
    record Result(Status status, Reason reason, Integer httpStatus, int latencyMs) {}
    record Sample(Instant checkedAt, Status status, Reason reason) {}

    private final JdbcClient jdbc;

    MonitorStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    Service add(String name, String url) {
        return jdbc.sql("""
                INSERT INTO monitored_service(name, health_url) VALUES (:name, :url)
                RETURNING id, name, health_url, created_at
                """)
                .param("name", name).param("url", url)
                .query((row, i) -> new Service(row.getLong("id"), row.getString("name"),
                        row.getString("health_url"), row.getObject("created_at", OffsetDateTime.class).toInstant()))
                .single();
    }

    List<Service> services() {
        return jdbc.sql("SELECT id, name, health_url, created_at FROM monitored_service ORDER BY id")
                .query((row, i) -> new Service(row.getLong("id"), row.getString("name"),
                        row.getString("health_url"), row.getObject("created_at", OffsetDateTime.class).toInstant()))
                .list();
    }

    boolean exists(long id) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM monitored_service WHERE id = :id)")
                .param("id", id).query(Boolean.class).single();
    }

    Optional<Service> service(long id) {
        return jdbc.sql("SELECT id, name, health_url, created_at FROM monitored_service WHERE id = :id")
                .param("id", id)
                .query((row, i) -> new Service(row.getLong("id"), row.getString("name"),
                        row.getString("health_url"), row.getObject("created_at", OffsetDateTime.class).toInstant()))
                .optional();
    }

    void save(long id, Instant time, Result result) {
        jdbc.sql("""
                INSERT INTO health_check(service_id, checked_at, status, reason, http_status, latency_ms)
                VALUES (:id, :time, :status, :reason, :http, :latency)
                """)
                .param("id", id).param("time", time.atOffset(ZoneOffset.UTC))
                .param("status", result.status().name()).param("reason", result.reason().name())
                .param("http", result.httpStatus()).param("latency", result.latencyMs())
                .update();
    }

    List<Sample> samples(long id, Instant from, Instant to) {
        return jdbc.sql("""
                SELECT checked_at, status, reason FROM (
                    (SELECT id, checked_at, status, reason FROM health_check
                     WHERE service_id = :service AND checked_at < :from
                     ORDER BY checked_at DESC, id DESC LIMIT 1)
                    UNION ALL
                    (SELECT id, checked_at, status, reason FROM health_check
                     WHERE service_id = :service AND checked_at >= :from AND checked_at < :to)
                ) timeline ORDER BY checked_at, id
                """)
                .param("service", id)
                .param("from", from.atOffset(ZoneOffset.UTC)).param("to", to.atOffset(ZoneOffset.UTC))
                .query((row, i) -> new Sample(row.getObject("checked_at", OffsetDateTime.class).toInstant(),
                        Status.valueOf(row.getString("status")), Reason.valueOf(row.getString("reason"))))
                .list();
    }
}
