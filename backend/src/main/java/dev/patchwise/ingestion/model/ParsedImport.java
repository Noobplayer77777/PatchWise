package dev.patchwise.ingestion.model;

public record ParsedImport(
        String name,
        boolean isStatic,
        boolean isWildcard,
        SourceLocation location) {
}
