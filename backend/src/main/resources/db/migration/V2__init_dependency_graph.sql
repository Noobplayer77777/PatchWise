CREATE TABLE graph_nodes (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    node_key VARCHAR(1024) NOT NULL,
    kind VARCHAR(32) NOT NULL,
    label VARCHAR(512) NOT NULL,
    qualified_name VARCHAR(1024) NOT NULL,
    file_path VARCHAR(1024),
    start_line INT,
    start_column INT,
    end_line INT,
    end_column INT,
    CONSTRAINT uq_graph_nodes_repo_key UNIQUE (repository_id, node_key)
);

CREATE INDEX idx_graph_nodes_repo_id ON graph_nodes(repository_id);

CREATE TABLE graph_edges (
    id BIGSERIAL PRIMARY KEY,
    repository_id BIGINT NOT NULL REFERENCES repositories(id) ON DELETE CASCADE,
    source_key VARCHAR(1024) NOT NULL,
    target_key VARCHAR(1024) NOT NULL,
    relationship VARCHAR(32) NOT NULL,
    start_line INT,
    CONSTRAINT uq_graph_edges_unique UNIQUE (repository_id, source_key, target_key, relationship)
);

CREATE INDEX idx_graph_edges_repo_id ON graph_edges(repository_id);
