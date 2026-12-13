package dev.patchwise.ingestion.service;

public class RepositoryNotFoundException extends RuntimeException {

    public RepositoryNotFoundException(Long id) {
        super("Repository not found: " + id);
    }
}
