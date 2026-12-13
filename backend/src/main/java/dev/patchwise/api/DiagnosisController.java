package dev.patchwise.api;

import dev.patchwise.common.PayloadLimitExceededException;
import dev.patchwise.diagnosis.provider.ProviderUnavailableException;
import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.ContextBudget;
import dev.patchwise.diagnosis.service.DiagnosisNotFoundException;
import dev.patchwise.diagnosis.service.DiagnosisValidationException;
import dev.patchwise.diagnosis.service.FailureDiagnosisService;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.CreateDiagnosisCommand;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.DiagnosisReport;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/diagnoses")
@CrossOrigin(origins = "http://localhost:5173")
public class DiagnosisController {

    private final FailureDiagnosisService diagnosisService;

    public DiagnosisController(FailureDiagnosisService diagnosisService) {
        this.diagnosisService = diagnosisService;
    }

    @PostMapping
    public DiagnosisReport createDiagnosis(@RequestBody(required = false) CreateDiagnosisRequest request) {
        if (request == null || request.repositoryId() == null
                || request.failedTestName() == null || request.failedTestName().isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "repositoryId and failedTestName are required");
        }
        enforceMaxLength("stackTrace", request.stackTrace(), 100_000);
        enforceMaxLength("stdout", request.stdout(), 100_000);
        enforceMaxLength("stderr", request.stderr(), 100_000);

        CreateDiagnosisCommand command = new CreateDiagnosisCommand(
                request.repositoryId(),
                request.failedTestName().trim(),
                request.exceptionType(),
                request.errorMessage(),
                request.stackTrace(),
                request.stdout(),
                request.stderr(),
                request.durationMs(),
                request.failedAt(),
                request.changedFiles(),
                request.changedSymbols(),
                request.provider(),
                request.budget());

        try {
            return diagnosisService.createDiagnosis(command);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (ProviderUnavailableException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), ex);
        } catch (DiagnosisValidationException ex) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(), ex);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    @GetMapping("/{id}")
    public DiagnosisReport getDiagnosis(@PathVariable Long id) {
        try {
            return diagnosisService.getDiagnosis(id);
        } catch (DiagnosisNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @PostMapping("/{id}/rerun")
    public DiagnosisReport rerunDiagnosis(
            @PathVariable Long id,
            @RequestBody(required = false) RerunDiagnosisRequest request) {
        String provider = request != null ? request.provider() : null;
        try {
            return diagnosisService.rerunDiagnosis(id, provider);
        } catch (DiagnosisNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (ProviderUnavailableException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ex.getMessage(), ex);
        } catch (DiagnosisValidationException ex) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(), ex);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    public record CreateDiagnosisRequest(
            Long repositoryId,
            String failedTestName,
            String exceptionType,
            String errorMessage,
            String stackTrace,
            String stdout,
            String stderr,
            Long durationMs,
            Instant failedAt,
            List<String> changedFiles,
            List<String> changedSymbols,
            String provider,
            ContextBudget budget) {
    }

    public record RerunDiagnosisRequest(String provider) {
    }

    private void enforceMaxLength(String field, String value, int maxChars) {
        if (value != null && value.length() > maxChars) {
            throw new PayloadLimitExceededException(
                    "Field '" + field + "' exceeds maximum allowed length of " + maxChars + " characters");
        }
    }
}
