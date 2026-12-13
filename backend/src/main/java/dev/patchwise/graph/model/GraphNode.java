package dev.patchwise.graph.model;

import dev.patchwise.ingestion.model.SourceLocation;

public record GraphNode(
        String id,
        NodeKind kind,
        String label,
        String qualifiedName,
        String filePath,
        SourceLocation location) {
}
