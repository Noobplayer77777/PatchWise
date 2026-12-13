package dev.patchwise.ingestion.model;

import java.util.List;

public record RepoAnalysisResult(
        String rootPath,
        String name,
        int totalFiles,
        int parsedFiles,
        int failedFiles,
        int totalTypes,
        int totalMethods,
        int totalFields,
        int totalImports,
        List<ParsedFile> files) {
}
