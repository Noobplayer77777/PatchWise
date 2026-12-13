package dev.patchwise.patch.service;

public class InvalidPatchException extends RuntimeException {

    public InvalidPatchException(String message) {
        super(message);
    }
}
