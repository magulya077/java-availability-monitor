CREATE TABLE IF NOT EXISTS app_user (
    username VARCHAR(80) PRIMARY KEY,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(10) NOT NULL CHECK (role IN ('ADMIN', 'VIEWER'))
);

CREATE TABLE IF NOT EXISTS monitored_service (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(120) NOT NULL UNIQUE,
    health_url VARCHAR(1000) NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS health_check (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    service_id BIGINT NOT NULL REFERENCES monitored_service(id) ON DELETE CASCADE,
    checked_at TIMESTAMPTZ NOT NULL,
    status VARCHAR(4) NOT NULL CHECK (status IN ('UP', 'DOWN')),
    reason VARCHAR(30) NOT NULL,
    http_status INTEGER,
    latency_ms INTEGER NOT NULL CHECK (latency_ms >= 0)
);

CREATE INDEX IF NOT EXISTS health_check_service_time_idx
    ON health_check(service_id, checked_at, id);
