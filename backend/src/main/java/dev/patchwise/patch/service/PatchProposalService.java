package dev.patchwise.patch.service;

import dev.patchwise.diagnosis.persistence.DiagnosisEntity;
import dev.patchwise.diagnosis.persistence.DiagnosisJpaRepository;
import dev.patchwise.diagnosis.persistence.FailureRecordEntity;
import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import dev.patchwise.diagnosis.service.DiagnosisNotFoundException;
import dev.patchwise.diagnosis.service.DiagnosisResponseValidator.ValidatedDiagnosis;
import dev.patchwise.patch.model.PatchVerdict;
import dev.patchwise.patch.persistence.PatchProposalEntity;
import dev.patchwise.patch.persistence.PatchProposalJpaRepository;
import dev.patchwise.patch.persistence.PatchVerificationEntity;
import dev.patchwise.patch.persistence.PatchVerificationJpaRepository;
import dev.patchwise.patch.provider.PatchGenerationProvider;
import dev.patchwise.patch.provider.PatchGenerationProvider.GeneratedPatch;
import dev.patchwise.patch.provider.PatchGenerationProvider.PatchPrompt;
import dev.patchwise.patch.provider.PatchProviderRegistry;
import dev.patchwise.patch.service.UnifiedDiffParser.ParsedDiff;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Generates, validates, stores, and manages unified-diff patch proposals without modifying the original repo.
 */
@Service
public class PatchProposalService {

    private final DiagnosisJpaRepository diagnosisJpaRepository;
    private final PatchProposalJpaRepository patchProposalJpaRepository;
    private final PatchVerificationJpaRepository patchVerificationJpaRepository;
    private final PatchProviderRegistry providerRegistry;
    private final UnifiedDiffParser diffParser;
    private final ObjectMapper objectMapper;

    public PatchProposalService(
            DiagnosisJpaRepository diagnosisJpaRepository,
            PatchProposalJpaRepository patchProposalJpaRepository,
            PatchVerificationJpaRepository patchVerificationJpaRepository,
            PatchProviderRegistry providerRegistry,
            UnifiedDiffParser diffParser,
            ObjectMapper objectMapper) {
        this.diagnosisJpaRepository = diagnosisJpaRepository;
        this.patchProposalJpaRepository = patchProposalJpaRepository;
        this.patchVerificationJpaRepository = patchVerificationJpaRepository;
        this.providerRegistry = providerRegistry;
        this.diffParser = diffParser;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PatchProposalView generatePatch(Long diagnosisId, GeneratePatchCommand command) {
        DiagnosisEntity diagnosis = diagnosisJpaRepository.findById(diagnosisId)
                .orElseThrow(() -> new DiagnosisNotFoundException(diagnosisId));
        FailureRecordEntity failure = diagnosis.getFailure();
        Path repoRoot = Path.of(failure.getRepository().getRootPath());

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

        ValidatedDiagnosis validatedDiag;
        try {
            validatedDiag = objectMapper.readValue(diagnosis.getDiagnosisJson(), ValidatedDiagnosis.class);
        } catch (Exception ex) {
            throw new IllegalStateException("Corrupted diagnosis JSON for id=" + diagnosisId, ex);
        }

        PatchGenerationProvider provider = providerRegistry.resolve(command.provider());
        PatchPrompt prompt = new PatchPrompt(
                diagnosisId,
                failure.getFailedTestName(),
                diagnosis.getLikelyRootCause(),
                validatedDiag.proposedFixDescription(),
                fragments,
                command.customPatchText());

        GeneratedPatch generated = provider.generatePatch(prompt);
        ParsedDiff parsedDiff = diffParser.parseAndValidate(generated.unifiedDiff(), repoRoot);

        String changedFilesJson;
        try {
            changedFilesJson = objectMapper.writeValueAsString(parsedDiff.changedFiles());
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize changed files", ex);
        }

        PatchProposalEntity entity = new PatchProposalEntity();
        entity.setDiagnosis(diagnosis);
        entity.setPatchText(generated.unifiedDiff());
        entity.setChangedFilesJson(changedFilesJson);
        entity.setLinesAdded(parsedDiff.linesAdded());
        entity.setLinesRemoved(parsedDiff.linesRemoved());
        entity.setHunkCount(parsedDiff.hunkCount());
        entity.setProviderName(provider.providerName());
        entity.setModelName(provider.modelName());
        entity.setVerificationStatus(PatchVerdict.NOT_APPLIED);
        entity.setCreatedAt(Instant.now());

        PatchProposalEntity saved = patchProposalJpaRepository.save(entity);
        return toView(saved, List.of());
    }

    @Transactional(readOnly = true)
    public PatchProposalView getPatch(Long patchId) {
        PatchProposalEntity entity = patchProposalJpaRepository.findById(patchId)
                .orElseThrow(() -> new PatchNotFoundException(patchId));
        List<PatchVerificationEntity> verifications = patchVerificationJpaRepository
                .findByPatchIdOrderByVerifiedAtDesc(patchId);
        return toView(entity, verifications);
    }

    @Transactional(readOnly = true)
    public String getPatchDiff(Long patchId) {
        PatchProposalEntity entity = patchProposalJpaRepository.findById(patchId)
                .orElseThrow(() -> new PatchNotFoundException(patchId));
        return entity.getPatchText();
    }

    @Transactional
    public PatchProposalView rejectPatch(Long patchId) {
        PatchProposalEntity entity = patchProposalJpaRepository.findById(patchId)
                .orElseThrow(() -> new PatchNotFoundException(patchId));
        entity.setVerificationStatus(PatchVerdict.REJECTED);
        entity.setManualApproved(false);
        entity.setApprovedAt(null);
        PatchProposalEntity saved = patchProposalJpaRepository.save(entity);
        List<PatchVerificationEntity> verifications = patchVerificationJpaRepository
                .findByPatchIdOrderByVerifiedAtDesc(patchId);
        return toView(saved, verifications);
    }

    @Transactional
    public PatchProposalView approvePatchManually(Long patchId) {
        PatchProposalEntity entity = patchProposalJpaRepository.findById(patchId)
                .orElseThrow(() -> new PatchNotFoundException(patchId));
        if (entity.getVerificationStatus() == PatchVerdict.REJECTED) {
            throw new IllegalStateException("Cannot approve a rejected patch proposal (id=" + patchId + ")");
        }
        entity.setManualApproved(true);
        entity.setApprovedAt(Instant.now());
        PatchProposalEntity saved = patchProposalJpaRepository.save(entity);
        List<PatchVerificationEntity> verifications = patchVerificationJpaRepository
                .findByPatchIdOrderByVerifiedAtDesc(patchId);
        return toView(saved, verifications);
    }

    public PatchProposalView toView(PatchProposalEntity entity, List<PatchVerificationEntity> verifications) {
        List<String> changedFiles;
        try {
            changedFiles = objectMapper.readValue(entity.getChangedFilesJson(), new TypeReference<>() {});
        } catch (Exception ex) {
            changedFiles = List.of();
        }

        List<VerificationSummary> verificationSummaries = verifications.stream()
                .map(v -> new VerificationSummary(
                        v.getId(),
                        v.getVerdict(),
                        v.getBaseIdentity(),
                        v.getIsolationMode(),
                        v.getCompileExitCode(),
                        v.getCompileDurationMs(),
                        v.getTestExitCode(),
                        v.getTestDurationMs(),
                        v.getSelectedTestsTotal(),
                        v.getSelectedTestsPassed(),
                        v.getSelectedTestsFailed(),
                        v.isFullSuiteRan(),
                        v.isRegressionDetected(),
                        v.getBaselineSummary(),
                        v.getPatchedSummary(),
                        v.getFailureDetails(),
                        v.getVerifiedAt()))
                .toList();

        return new PatchProposalView(
                entity.getId(),
                entity.getDiagnosis().getId(),
                changedFiles,
                new LineSummary(entity.getLinesAdded(), entity.getLinesRemoved(), entity.getHunkCount()),
                entity.getProviderName(),
                entity.getModelName(),
                entity.getVerificationStatus(),
                entity.getBaseIdentity(),
                entity.isManualApproved(),
                entity.getApprovedAt(),
                entity.getCreatedAt(),
                verificationSummaries);
    }

    public record GeneratePatchCommand(
            String provider,
            String customPatchText) {
    }

    public record PatchProposalView(
            Long id,
            Long diagnosisId,
            List<String> changedFiles,
            LineSummary changedLineSummary,
            String providerName,
            String modelName,
            PatchVerdict verificationStatus,
            String baseIdentity,
            boolean manualApproved,
            Instant approvedAt,
            Instant createdAt,
            List<VerificationSummary> verifications) {
    }

    public record LineSummary(
            int linesAdded,
            int linesRemoved,
            int hunkCount) {
    }

    public record VerificationSummary(
            Long id,
            PatchVerdict verdict,
            String baseIdentity,
            String isolationMode,
            Integer compileExitCode,
            Long compileDurationMs,
            Integer testExitCode,
            Long testDurationMs,
            int selectedTestsTotal,
            int selectedTestsPassed,
            int selectedTestsFailed,
            boolean fullSuiteRan,
            boolean regressionDetected,
            String baselineSummary,
            String patchedSummary,
            String failureDetails,
            Instant verifiedAt) {
    }
}
