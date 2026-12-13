package dev.patchwise.diagnosis.service;

import dev.patchwise.diagnosis.persistence.DiagnosisEntity;
import dev.patchwise.diagnosis.persistence.DiagnosisJpaRepository;
import dev.patchwise.diagnosis.persistence.EvidenceFragmentEntity;
import dev.patchwise.diagnosis.persistence.FailureRecordEntity;
import dev.patchwise.diagnosis.persistence.FailureRecordJpaRepository;
import dev.patchwise.diagnosis.persistence.ProviderRunEntity;
import dev.patchwise.diagnosis.persistence.ProviderRunJpaRepository;
import dev.patchwise.diagnosis.provider.DiagnosisAiProvider;
import dev.patchwise.diagnosis.provider.DiagnosisAiProvider.DiagnosisPrompt;
import dev.patchwise.diagnosis.provider.DiagnosisAiProvider.ProviderResponse;
import dev.patchwise.diagnosis.provider.DiagnosisProviderRegistry;
import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.ContextBudget;
import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import dev.patchwise.diagnosis.service.DiagnosisResponseValidator.EvidenceClaim;
import dev.patchwise.diagnosis.service.DiagnosisResponseValidator.ValidatedDiagnosis;
import dev.patchwise.diagnosis.service.StackTraceParser.ParsedStackTrace;
import dev.patchwise.diagnosis.service.StackTraceParser.StackFrame;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.persistence.SourceFileEntity;
import dev.patchwise.ingestion.persistence.SourceFileJpaRepository;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

/**
 * Orchestrates failure recording, evidence retrieval, AI provider execution, schema validation, and persistence.
 */
@Service
public class FailureDiagnosisService {

    public static final String VERIFICATION_STATUS_UNVERIFIED = "UNVERIFIED_HYPOTHESIS";

    private final RepositoryJpaRepository repositoryJpaRepository;
    private final SourceFileJpaRepository sourceFileJpaRepository;
    private final FailureRecordJpaRepository failureRecordJpaRepository;
    private final DiagnosisJpaRepository diagnosisJpaRepository;
    private final ProviderRunJpaRepository providerRunJpaRepository;
    private final StackTraceParser stackTraceParser;
    private final DiagnosisContextRetriever contextRetriever;
    private final DiagnosisProviderRegistry providerRegistry;
    private final DiagnosisResponseValidator responseValidator;
    private final SecretRedactor secretRedactor;
    private final ObjectMapper objectMapper;

    public FailureDiagnosisService(
            RepositoryJpaRepository repositoryJpaRepository,
            SourceFileJpaRepository sourceFileJpaRepository,
            FailureRecordJpaRepository failureRecordJpaRepository,
            DiagnosisJpaRepository diagnosisJpaRepository,
            ProviderRunJpaRepository providerRunJpaRepository,
            StackTraceParser stackTraceParser,
            DiagnosisContextRetriever contextRetriever,
            DiagnosisProviderRegistry providerRegistry,
            DiagnosisResponseValidator responseValidator,
            SecretRedactor secretRedactor,
            ObjectMapper objectMapper) {
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.sourceFileJpaRepository = sourceFileJpaRepository;
        this.failureRecordJpaRepository = failureRecordJpaRepository;
        this.diagnosisJpaRepository = diagnosisJpaRepository;
        this.providerRunJpaRepository = providerRunJpaRepository;
        this.stackTraceParser = stackTraceParser;
        this.contextRetriever = contextRetriever;
        this.providerRegistry = providerRegistry;
        this.responseValidator = responseValidator;
        this.secretRedactor = secretRedactor;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public DiagnosisReport createDiagnosis(CreateDiagnosisCommand command) {
        RepositoryEntity repository = repositoryJpaRepository.findById(command.repositoryId())
                .orElseThrow(() -> new RepositoryNotFoundException(command.repositoryId()));

        List<SourceFileEntity> repoFiles = sourceFileJpaRepository
                .findByRepositoryIdOrderByRelativePathAsc(repository.getId());

        String redactedStack = secretRedactor.redact(command.stackTrace());
        String redactedMessage = secretRedactor.redact(command.errorMessage());
        String redactedStdout = secretRedactor.redact(command.stdout());
        String redactedStderr = secretRedactor.redact(command.stderr());

        ParsedStackTrace parsedStack = stackTraceParser.parse(redactedStack, repoFiles);
        String effectiveExceptionType = command.exceptionType() != null && !command.exceptionType().isBlank()
                ? command.exceptionType().trim()
                : parsedStack.exceptionType();
        String effectiveMessage = redactedMessage != null && !redactedMessage.isBlank()
                ? redactedMessage
                : parsedStack.message();

        FailureRecordEntity failure = new FailureRecordEntity();
        failure.setRepository(repository);
        failure.setFailedTestName(command.failedTestName());
        failure.setExceptionType(effectiveExceptionType);
        failure.setErrorMessage(effectiveMessage);
        failure.setStackTrace(redactedStack);
        failure.setStdout(redactedStdout);
        failure.setStderr(redactedStderr);
        failure.setDurationMs(command.durationMs() != null ? command.durationMs() : 0L);
        failure.setFailedAt(command.failedAt() != null ? command.failedAt() : Instant.now());

        List<EvidenceFragment> fragments = contextRetriever.retrieve(
                repository,
                command.failedTestName(),
                parsedStack,
                command.changedFiles(),
                command.changedSymbols(),
                command.budget());

        for (EvidenceFragment fragment : fragments) {
            EvidenceFragmentEntity fragEntity = new EvidenceFragmentEntity();
            fragEntity.setEvidenceId(fragment.evidenceId());
            fragEntity.setSourceKind(fragment.sourceKind());
            fragEntity.setFilePath(fragment.filePath());
            fragEntity.setStartLine(fragment.startLine());
            fragEntity.setEndLine(fragment.endLine());
            fragEntity.setContent(fragment.content());
            fragEntity.setTruncated(fragment.truncated());
            failure.addEvidenceFragment(fragEntity);
        }

        FailureRecordEntity savedFailure = failureRecordJpaRepository.save(failure);
        return executeProviderAndSaveDiagnosis(savedFailure, parsedStack, fragments, command.provider());
    }

    @Transactional(readOnly = true)
    public DiagnosisReport getDiagnosis(Long diagnosisId) {
        DiagnosisEntity diagnosis = diagnosisJpaRepository.findById(diagnosisId)
                .orElseThrow(() -> new DiagnosisNotFoundException(diagnosisId));
        FailureRecordEntity failure = diagnosis.getFailure();
        List<SourceFileEntity> repoFiles = sourceFileJpaRepository
                .findByRepositoryIdOrderByRelativePathAsc(failure.getRepository().getId());
        ParsedStackTrace parsedStack = stackTraceParser.parse(failure.getStackTrace(), repoFiles);
        List<EvidenceFragment> fragments = failure.getEvidenceFragments().stream()
                .map(e -> new EvidenceFragment(
                        e.getEvidenceId(),
                        e.getSourceKind(),
                        e.getFilePath(),
                        e.getStartLine(),
                        e.getEndLine(),
                        e.getContent(),
                        e.isTruncated()))
                .toList();

        ValidatedDiagnosis validated;
        try {
            validated = objectMapper.readValue(diagnosis.getDiagnosisJson(), ValidatedDiagnosis.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Corrupted persisted diagnosis JSON for id=" + diagnosisId, ex);
        }

        return assembleReport(diagnosis, failure, parsedStack, fragments, validated);
    }

    @Transactional
    public DiagnosisReport rerunDiagnosis(Long diagnosisId, String requestedProvider) {
        DiagnosisEntity existing = diagnosisJpaRepository.findById(diagnosisId)
                .orElseThrow(() -> new DiagnosisNotFoundException(diagnosisId));
        FailureRecordEntity failure = existing.getFailure();
        List<SourceFileEntity> repoFiles = sourceFileJpaRepository
                .findByRepositoryIdOrderByRelativePathAsc(failure.getRepository().getId());
        ParsedStackTrace parsedStack = stackTraceParser.parse(failure.getStackTrace(), repoFiles);
        List<EvidenceFragment> fragments = failure.getEvidenceFragments().stream()
                .map(e -> new EvidenceFragment(
                        e.getEvidenceId(),
                        e.getSourceKind(),
                        e.getFilePath(),
                        e.getStartLine(),
                        e.getEndLine(),
                        e.getContent(),
                        e.isTruncated()))
                .toList();

        return executeProviderAndSaveDiagnosis(failure, parsedStack, fragments, requestedProvider);
    }

    private DiagnosisReport executeProviderAndSaveDiagnosis(
            FailureRecordEntity failure,
            ParsedStackTrace parsedStack,
            List<EvidenceFragment> fragments,
            String requestedProvider) {

        DiagnosisAiProvider provider = providerRegistry.resolve(requestedProvider);
        String renderedPrompt = renderPrompt(failure, fragments);
        DiagnosisPrompt prompt = new DiagnosisPrompt(
                failure.getFailedTestName(),
                failure.getExceptionType(),
                failure.getErrorMessage(),
                failure.getStackTrace(),
                fragments,
                renderedPrompt);

        ProviderRunEntity run = new ProviderRunEntity();
        run.setFailure(failure);
        run.setProviderName(provider.providerName());
        run.setModelName(provider.modelName());
        run.setPromptCharCount(renderedPrompt.length());
        run.setEvidenceFragmentCount(fragments.size());
        run.setExecutedAt(Instant.now());

        long startNanos = System.nanoTime();
        ProviderResponse response;
        try {
            response = provider.diagnose(prompt);
        } catch (RuntimeException ex) {
            run.setDurationMs((System.nanoTime() - startNanos) / 1_000_000L);
            run.setStatus("FAILED");
            run.setErrorMessage(secretRedactor.redact(ex.getMessage()));
            providerRunJpaRepository.save(run);
            throw ex;
        }

        ValidatedDiagnosis validated;
        try {
            validated = responseValidator.validate(response.rawJson(), fragments);
        } catch (DiagnosisValidationException ex) {
            run.setDurationMs(response.durationMs());
            run.setStatus("REJECTED");
            run.setErrorMessage(ex.getMessage());
            providerRunJpaRepository.save(run);
            throw ex;
        }

        String serializedValidated;
        try {
            serializedValidated = objectMapper.writeValueAsString(validated);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize validated diagnosis", ex);
        }

        DiagnosisEntity entity = new DiagnosisEntity();
        entity.setFailure(failure);
        entity.setProviderName(provider.providerName());
        entity.setModelName(provider.modelName());
        entity.setVerificationStatus(VERIFICATION_STATUS_UNVERIFIED);
        entity.setSummary(validated.summary());
        entity.setLikelyRootCause(validated.likelyRootCause());
        entity.setConfidence(validated.confidence());
        entity.setDiagnosisJson(serializedValidated);
        entity.setCreatedAt(Instant.now());

        DiagnosisEntity savedDiagnosis = diagnosisJpaRepository.save(entity);
        run.setDiagnosis(savedDiagnosis);
        run.setDurationMs(response.durationMs());
        run.setStatus("SUCCESS");
        providerRunJpaRepository.save(run);

        return assembleReport(savedDiagnosis, failure, parsedStack, fragments, validated);
    }

    private String renderPrompt(FailureRecordEntity failure, List<EvidenceFragment> fragments) {
        StringBuilder sb = new StringBuilder();
        sb.append("You are analyzing a Java test failure. Return ONLY valid JSON matching the required schema.\n");
        sb.append("Do not invent file paths or evidence IDs. Every item in evidenceItems must cite an ID from EVIDENCE.\n\n");
        sb.append("FAILED_TEST: ").append(failure.getFailedTestName()).append('\n');
        sb.append("EXCEPTION: ").append(failure.getExceptionType()).append('\n');
        sb.append("MESSAGE: ").append(failure.getErrorMessage()).append('\n');
        if (failure.getStackTrace() != null && !failure.getStackTrace().isBlank()) {
            sb.append("STACK_TRACE:\n").append(failure.getStackTrace()).append('\n');
        }
        sb.append("\nEVIDENCE:\n");
        for (EvidenceFragment fragment : fragments) {
            sb.append("[").append(fragment.evidenceId()).append("] kind=").append(fragment.sourceKind());
            if (fragment.filePath() != null) {
                sb.append(" file=").append(fragment.filePath())
                        .append(" lines=").append(fragment.startLine()).append("-").append(fragment.endLine());
            }
            sb.append('\n').append(fragment.content()).append("\n\n");
        }
        return sb.toString();
    }

    private DiagnosisReport assembleReport(
            DiagnosisEntity diagnosis,
            FailureRecordEntity failure,
            ParsedStackTrace parsedStack,
            List<EvidenceFragment> fragments,
            ValidatedDiagnosis validated) {

        ObservedFacts facts = new ObservedFacts(
                failure.getId(),
                failure.getRepository().getId(),
                failure.getFailedTestName(),
                failure.getExceptionType(),
                failure.getErrorMessage(),
                failure.getDurationMs(),
                failure.getFailedAt(),
                parsedStack.frames(),
                fragments);

        ModelHypotheses hypotheses = new ModelHypotheses(
                validated.summary(),
                validated.likelyRootCause(),
                validated.confidence(),
                validated.evidenceItems(),
                validated.affectedSymbols());

        Recommendations recommendations = new Recommendations(
                validated.suggestedNextInvestigationSteps(),
                validated.proposedFixDescription());

        return new DiagnosisReport(
                diagnosis.getId(),
                diagnosis.getProviderName(),
                diagnosis.getModelName(),
                diagnosis.getVerificationStatus(),
                diagnosis.getCreatedAt(),
                facts,
                hypotheses,
                recommendations);
    }

    public record CreateDiagnosisCommand(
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

    public record DiagnosisReport(
            Long id,
            String providerName,
            String modelName,
            String verificationStatus,
            Instant createdAt,
            ObservedFacts observedFacts,
            ModelHypotheses modelHypotheses,
            Recommendations recommendations) {
    }

    public record ObservedFacts(
            Long failureId,
            Long repositoryId,
            String failedTestName,
            String exceptionType,
            String errorMessage,
            long durationMs,
            Instant failedAt,
            List<StackFrame> parsedStackFrames,
            List<EvidenceFragment> evidenceFragments) {
    }

    public record ModelHypotheses(
            String summary,
            String likelyRootCause,
            double confidence,
            List<EvidenceClaim> evidenceItems,
            List<String> affectedSymbols) {
    }

    public record Recommendations(
            List<String> suggestedNextInvestigationSteps,
            String proposedFixDescription) {
    }
}
