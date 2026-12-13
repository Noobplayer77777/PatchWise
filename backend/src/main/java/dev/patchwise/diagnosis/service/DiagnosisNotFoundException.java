package dev.patchwise.diagnosis.service;

public class DiagnosisNotFoundException extends RuntimeException {

    public DiagnosisNotFoundException(Long id) {
        super("Diagnosis not found: " + id);
    }
}
