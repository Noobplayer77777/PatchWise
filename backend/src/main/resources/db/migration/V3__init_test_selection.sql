CREATE TABLE test_cases (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    class_name VARCHAR(512) NOT NULL,
    method_name VARCHAR(255) NOT NULL,
    file_path VARCHAR(1024) NOT NULL,
    framework VARCHAR(32) NOT NULL,
    start_line INT,
    end_line INT,
    historical_failure_count INT NOT NULL DEFAULT 0,
    last_status VARCHAR(32),
    last_duration_ms BIGINT,
    CONSTRAINT uq_test_cases_repo_class_method UNIQUE (repository_id, class_name, method_name)
);

CREATE INDEX idx_test_cases_repo_id ON test_cases(repository_id);

CREATE TABLE test_symbol_mappings (
    id BIGSERIAL PRIMARY KEY,
    test_case_id BIGINT NOT NULL REFERENCES test_cases(id) ON DELETE CASCADE,
    symbol_key VARCHAR(1024) NOT NULL,
    symbol_qualified_name VARCHAR(1024) NOT NULL,
    mapping_source VARCHAR(32) NOT NULL,
    CONSTRAINT uq_test_symbol_mappings_unique UNIQUE (test_case_id, symbol_key)
);

CREATE INDEX idx_test_symbol_mappings_test_id ON test_symbol_mappings(test_case_id);

CREATE TABLE test_run_records (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    executed_at TIMESTAMPTZ NOT NULL,
    selection_mode VARCHAR(32) NOT NULL,
    total_tests INT NOT NULL,
    passed_tests INT NOT NULL,
    failed_tests INT NOT NULL,
    duration_ms BIGINT NOT NULL,
    exit_code INT NOT NULL
);

CREATE INDEX idx_test_run_records_repo_id ON test_run_records(repository_id);
