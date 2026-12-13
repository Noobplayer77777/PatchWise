package dev.patchwise.ingestion.model;

import java.util.List;

public record ParsedType(
        String name,
        String qualifiedName,
        TypeKind kind,
        SourceLocation location,
        List<ParsedMethod> methods,
        List<ParsedField> fields) {
}
