CREATE TABLE repositories (
    id BIGSERIAL PRIMARY KEY,
    root_path VARCHAR(1024) NOT NULL UNIQUE,
    name VARCHAR(255) NOT NULL,
    last_ingested_at TIMESTAMPTZ NOT NULL,
    total_files INT NOT NULL,
    parsed_files INT NOT NULL,
    failed_files INT NOT NULL,
    total_types INT NOT NULL,
    total_methods INT NOT NULL,
    total_fields INT NOT NULL,
    total_imports INT NOT NULL
);

CREATE TABLE source_files (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    relative_path VARCHAR(1024) NOT NULL,
    package_name VARCHAR(512) NOT NULL DEFAULT '',
    parse_status VARCHAR(32) NOT NULL,
    error_message TEXT,
    CONSTRAINT uq_source_files_repo_path UNIQUE (repository_id, relative_path)
);

CREATE INDEX idx_source_files_repo_id ON source_files(repository_id);

CREATE TABLE file_imports (
    id BIGSERIAL PRIMARY KEY,
    source_file_id BIGINT NOT NULL REFERENCES source_files(id) ON DELETE CASCADE,
    import_name VARCHAR(512) NOT NULL,
    is_static BOOLEAN NOT NULL DEFAULT FALSE,
    is_wildcard BOOLEAN NOT NULL DEFAULT FALSE,
    start_line INT,
    end_line INT
);

CREATE INDEX idx_file_imports_file_id ON file_imports(source_file_id);

CREATE TABLE code_types (
    id BIGSERIAL PRIMARY KEY,
    source_file_id BIGINT NOT NULL REFERENCES source_files(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    qualified_name VARCHAR(512) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    start_line INT,
    start_column INT,
    end_line INT,
    end_column INT
);

CREATE INDEX idx_code_types_file_id ON code_types(source_file_id);

CREATE TABLE code_methods (
    id BIGSERIAL PRIMARY KEY,
    code_type_id BIGINT NOT NULL REFERENCES code_types(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    signature VARCHAR(1024) NOT NULL,
    return_type VARCHAR(512) NOT NULL,
    visibility VARCHAR(32) NOT NULL,
    is_static BOOLEAN NOT NULL DEFAULT FALSE,
    start_line INT,
    start_column INT,
    end_line INT,
    end_column INT
);

CREATE INDEX idx_code_methods_type_id ON code_methods(code_type_id);

CREATE TABLE code_fields (
    id BIGSERIAL PRIMARY KEY,
    code_type_id BIGINT NOT NULL REFERENCES code_types(id) ON DELETE CASCADE,
    name VARCHAR(255) NOT NULL,
    field_type VARCHAR(512) NOT NULL,
    visibility VARCHAR(32) NOT NULL,
    is_static BOOLEAN NOT NULL DEFAULT FALSE,
    is_final BOOLEAN NOT NULL DEFAULT FALSE,
    start_line INT,
    start_column INT,
    end_line INT,
    end_column INT
);

CREATE INDEX idx_code_fields_type_id ON code_fields(code_type_id);
