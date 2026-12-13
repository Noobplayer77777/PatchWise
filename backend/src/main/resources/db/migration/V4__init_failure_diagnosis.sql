CREATE TABLE failure_records (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    failed_test_name VARCHAR(512) NOT NULL,
    exception_type VARCHAR(512),
    error_message TEXT,
    stack_trace TEXT,
    stdout TEXT,
    stderr TEXT,
    duration_ms BIGINT NOT NULL DEFAULT 0,
    failed_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_failure_records_repo_id ON failure_records(repository_id);

CREATE TABLE evidence_fragments (
    id BIGSERIAL PRIMARY KEY,
    failure_id BIGINT NOT NULL REFERENCES failure_records(id) ON DELETE CASCADE,
    evidence_id VARCHAR(64) NOT NULL,
    source_kind VARCHAR(64) NOT NULL,
    file_path VARCHAR(1024),
    start_line INT,
    end_line INT,
    content TEXT NOT NULL,
    truncated BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_evidence_fragments_failure_ev UNIQUE (failure_id, evidence_id)
);

CREATE INDEX idx_evidence_fragments_failure_id ON evidence_fragments(failure_id);

CREATE TABLE diagnoses (
    id BIGSERIAL PRIMARY KEY,
    failure_id BIGINT NOT NULL REFERENCES failure_records(id) ON DELETE CASCADE,
    provider_name VARCHAR(64) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    verification_status VARCHAR(32) NOT NULL,
    summary TEXT NOT NULL,
    likely_root_cause TEXT NOT NULL,
    confidence DOUBLE PRECISION NOT NULL,
    diagnosis_json TEXT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_diagnoses_failure_id ON diagnoses(failure_id);

CREATE TABLE provider_runs (
    id BIGSERIAL PRIMARY KEY,
    diagnosis_id BIGINT REFERENCES diagnoses(id) ON DELETE CASCADE,
    failure_id BIGINT NOT NULL REFERENCES failure_records(id) ON DELETE CASCADE,
    provider_name VARCHAR(64) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    prompt_char_count INT NOT NULL,
    evidence_fragment_count INT NOT NULL,
    duration_ms BIGINT NOT NULL,
    status VARCHAR(32) NOT NULL,
    error_message TEXT,
    executed_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_provider_runs_failure_id ON provider_runs(failure_id);
