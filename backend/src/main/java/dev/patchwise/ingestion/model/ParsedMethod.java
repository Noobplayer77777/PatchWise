package dev.patchwise.ingestion.model;

public record ParsedMethod(
        String name,
        String signature,
        String returnType,
        String visibility,
        boolean isStatic,
        SourceLocation location) {
}
