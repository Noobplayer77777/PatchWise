package dev.patchwise.common;

public class ConcurrentAnalysisException extends RuntimeException {

    public ConcurrentAnalysisException(String key) {
        super("An ingestion or analysis job is already in progress for " + key);
    }
}
