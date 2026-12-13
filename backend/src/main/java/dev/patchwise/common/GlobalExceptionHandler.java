package dev.patchwise.common;

import dev.patchwise.diagnosis.service.SecretRedactor;
import java.time.Instant;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private final SecretRedactor secretRedactor;

    public GlobalExceptionHandler(SecretRedactor secretRedactor) {
        this.secretRedactor = secretRedactor;
    }

    @ExceptionHandler(ConcurrentAnalysisException.class)
    public ResponseEntity<ActionableErrorResponse> handleConcurrent(ConcurrentAnalysisException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage(),
                "Wait for the active repository job to complete before retrying.");
    }

    @ExceptionHandler(PathSecurityException.class)
    public ResponseEntity<ActionableErrorResponse> handlePathSecurity(PathSecurityException ex) {
        return build(HttpStatus.BAD_REQUEST, ex.getMessage(),
                "Provide a valid local directory path without traversal or symlink escapes.");
    }

    @ExceptionHandler(PayloadLimitExceededException.class)
    public ResponseEntity<ActionableErrorResponse> handlePayloadLimit(PayloadLimitExceededException ex) {
        return build(HttpStatus.PAYLOAD_TOO_LARGE, ex.getMessage(),
                "Reduce the input size or split the request into smaller batches.");
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<ActionableErrorResponse> handleResponseStatus(ResponseStatusException ex) {
        HttpStatus status = HttpStatus.resolve(ex.getStatusCode().value());
        HttpStatus safeStatus = status != null ? status : HttpStatus.INTERNAL_SERVER_ERROR;
        String msg = ex.getReason() != null ? ex.getReason() : safeStatus.getReasonPhrase();
        return build(safeStatus, msg, "Check the request parameters and server logs for correlationId.");
    }

    private ResponseEntity<ActionableErrorResponse> build(HttpStatus status, String message, String action) {
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        ActionableErrorResponse body = new ActionableErrorResponse(
                Instant.now(),
                correlationId,
                status.value(),
                status.getReasonPhrase(),
                secretRedactor.redact(message),
                action);
        return ResponseEntity.status(status).body(body);
    }

    public record ActionableErrorResponse(
            Instant timestamp,
            String correlationId,
            int status,
            String error,
            String message,
            String action) {
    }
}
