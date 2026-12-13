package dev.patchwise.diagnosis.service;

public class DiagnosisValidationException extends RuntimeException {

    public DiagnosisValidationException(String message) {
        super(message);
    }

    public DiagnosisValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}
