package dev.patchwise.ingestion.model;

import java.util.List;

public record ParsedFile(
        String relativePath,
        String packageName,
        ParseStatus status,
        String errorMessage,
        List<ParsedImport> imports,
        List<ParsedType> types) {
}
