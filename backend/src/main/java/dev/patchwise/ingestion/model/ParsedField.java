package dev.patchwise.ingestion.model;

public record ParsedField(
        String name,
        String fieldType,
        String visibility,
        boolean isStatic,
        boolean isFinal,
        SourceLocation location) {
}
