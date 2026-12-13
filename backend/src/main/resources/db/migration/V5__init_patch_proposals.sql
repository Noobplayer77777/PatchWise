CREATE TABLE patch_proposals (
    id BIGSERIAL PRIMARY KEY,
    diagnosis_id BIGINT NOT NULL REFERENCES diagnoses(id) ON DELETE CASCADE,
    patch_text TEXT NOT NULL,
    changed_files_json TEXT NOT NULL,
    lines_added INT NOT NULL,
    lines_removed INT NOT NULL,
    hunk_count INT NOT NULL,
    provider_name VARCHAR(64) NOT NULL,
    model_name VARCHAR(128) NOT NULL,
    verification_status VARCHAR(32) NOT NULL,
    base_identity VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_patch_proposals_diagnosis_id ON patch_proposals(diagnosis_id);

CREATE TABLE patch_verifications (
    id BIGSERIAL PRIMARY KEY,
    patch_id BIGINT NOT NULL REFERENCES patch_proposals(id) ON DELETE CASCADE,
    verdict VARCHAR(32) NOT NULL,
    base_identity VARCHAR(255) NOT NULL,
    isolation_mode VARCHAR(32) NOT NULL,
    compile_exit_code INT,
    compile_duration_ms BIGINT,
    compile_stdout TEXT,
    compile_stderr TEXT,
    test_exit_code INT,
    test_duration_ms BIGINT,
    selected_tests_total INT NOT NULL DEFAULT 0,
    selected_tests_passed INT NOT NULL DEFAULT 0,
    selected_tests_failed INT NOT NULL DEFAULT 0,
    full_suite_ran BOOLEAN NOT NULL DEFAULT FALSE,
    regression_detected BOOLEAN NOT NULL DEFAULT FALSE,
    baseline_summary TEXT,
    patched_summary TEXT,
    failure_details TEXT,
    verified_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX idx_patch_verifications_patch_id ON patch_verifications(patch_id);
