package dev.patchwise.patch.service;

public class PatchNotFoundException extends RuntimeException {

    public PatchNotFoundException(Long id) {
        super("Patch proposal not found: " + id);
    }
}
