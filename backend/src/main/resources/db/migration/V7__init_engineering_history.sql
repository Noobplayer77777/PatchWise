CREATE TABLE engineering_history_events (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    event_type VARCHAR(64) NOT NULL,
    changed_symbols_json TEXT NOT NULL,
    selected_tests_json TEXT NOT NULL,
    failure_count INT NOT NULL DEFAULT 0,
    verification_failed BOOLEAN NOT NULL DEFAULT FALSE,
    risk_score DOUBLE PRECISION,
    duration_ms BIGINT NOT NULL DEFAULT 0,
    synthetic BOOLEAN NOT NULL DEFAULT FALSE,
    recorded_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_eng_history_repo_recorded ON engineering_history_events(repository_id, recorded_at DESC);
