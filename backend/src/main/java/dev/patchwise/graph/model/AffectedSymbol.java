package dev.patchwise.graph.model;

import dev.patchwise.ingestion.model.SourceLocation;
import java.util.List;

public record AffectedSymbol(
        String nodeKey,
        NodeKind kind,
        String label,
        String filePath,
        int depth,
        EdgeRelationship relationshipType,
        List<String> relationshipPath,
        SourceLocation location) {
}
