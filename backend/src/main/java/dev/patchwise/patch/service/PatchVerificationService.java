package dev.patchwise.patch.service;

import dev.patchwise.diagnosis.persistence.FailureRecordEntity;
import dev.patchwise.diagnosis.service.SecretRedactor;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.patch.model.PatchVerdict;
import dev.patchwise.patch.persistence.PatchProposalEntity;
import dev.patchwise.patch.persistence.PatchProposalJpaRepository;
import dev.patchwise.patch.persistence.PatchVerificationEntity;
import dev.patchwise.patch.persistence.PatchVerificationJpaRepository;
import dev.patchwise.patch.service.IsolatedWorkspaceManager.IsolatedWorkspace;
import dev.patchwise.patch.service.PatchProposalService.PatchProposalView;
import dev.patchwise.patch.service.UnifiedDiffParser.ParsedDiff;
import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.service.TestRunner;
import dev.patchwise.tests.service.TestRunner.ExecutedTestCase;
import dev.patchwise.tests.service.TestRunner.RunnerExecutionResult;
import dev.patchwise.tests.service.TestSelectionService;
import dev.patchwise.tests.service.TestSelectionService.SelectedTest;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionQuery;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionResult;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Verifies proposed patches in an isolated workspace: compile -> selected tests -> optional full suite -> verdict.
 */
@Service
public class PatchVerificationService {

    private final PatchProposalJpaRepository patchProposalJpaRepository;
    private final PatchVerificationJpaRepository patchVerificationJpaRepository;
    private final PatchProposalService patchProposalService;
    private final UnifiedDiffParser diffParser;
    private final IsolatedWorkspaceManager workspaceManager;
    private final TestSelectionService testSelectionService;
    private final TestRunner testRunner;
    private final SecretRedactor secretRedactor;

    public PatchVerificationService(
            PatchProposalJpaRepository patchProposalJpaRepository,
            PatchVerificationJpaRepository patchVerificationJpaRepository,
            PatchProposalService patchProposalService,
            UnifiedDiffParser diffParser,
            IsolatedWorkspaceManager workspaceManager,
            TestSelectionService testSelectionService,
            TestRunner testRunner,
            SecretRedactor secretRedactor) {
        this.patchProposalJpaRepository = patchProposalJpaRepository;
        this.patchVerificationJpaRepository = patchVerificationJpaRepository;
        this.patchProposalService = patchProposalService;
        this.diffParser = diffParser;
        this.workspaceManager = workspaceManager;
        this.testSelectionService = testSelectionService;
        this.testRunner = testRunner;
        this.secretRedactor = secretRedactor;
    }

    @Transactional
    public PatchProposalView verifyPatch(Long patchId, VerifyPatchCommand command) throws IOException {
        PatchProposalEntity patch = patchProposalJpaRepository.findById(patchId)
                .orElseThrow(() -> new PatchNotFoundException(patchId));

        if (patch.getVerificationStatus() == PatchVerdict.REJECTED) {
            throw new IllegalStateException("Cannot verify a rejected patch proposal (id=" + patchId + ")");
        }

        FailureRecordEntity failure = patch.getDiagnosis().getFailure();
        RepositoryEntity repository = failure.getRepository();
        Path repoRoot = Path.of(repository.getRootPath());

        ParsedDiff parsedDiff = diffParser.parseAndValidate(patch.getPatchText(), repoRoot);

        boolean runFullSuite = command != null && command.runFullSuite();
        boolean skipTests = command != null && command.skipTests();

        try (IsolatedWorkspace workspace = workspaceManager.openIsolatedWorkspace(repoRoot)) {
            patch.setBaseIdentity(workspace.baseIdentity());

            PatchVerificationEntity verification = new PatchVerificationEntity();
            verification.setPatch(patch);
            verification.setBaseIdentity(workspace.baseIdentity());
            verification.setIsolationMode(workspace.isolationMode());
            verification.setVerifiedAt(Instant.now());
            verification.setBaselineSummary("Failed test: " + failure.getFailedTestName()
                    + " (" + failure.getExceptionType() + ")");

            // 1. Apply diff in isolation
            try {
                workspaceManager.applyDiff(workspace, parsedDiff);
            } catch (PatchApplicationException | InvalidPatchException ex) {
                verification.setVerdict(PatchVerdict.NOT_APPLIED);
                verification.setFailureDetails(ex.getMessage());
                verification.setPatchedSummary("Patch failed to apply cleanly in isolated workspace");
                return saveResult(patch, verification);
            }

            // 2. Compile first
            RunnerExecutionResult compileResult = testRunner.compile(workspace.isolatedRoot());
            verification.setCompileExitCode(compileResult.exitCode());
            verification.setCompileDurationMs(compileResult.durationMs());
            verification.setCompileStdout(secretRedactor.redact(compileResult.stdout()));
            verification.setCompileStderr(secretRedactor.redact(compileResult.stderr()));

            if (compileResult.exitCode() != 0) {
                verification.setVerdict(PatchVerdict.DOES_NOT_COMPILE);
                verification.setPatchedSummary("Compilation failed (exitCode=" + compileResult.exitCode() + ")");
                verification.setFailureDetails(secretRedactor.redact(
                        !compileResult.stderr().isBlank() ? compileResult.stderr() : compileResult.stdout()));
                return saveResult(patch, verification);
            }

            if (skipTests) {
                verification.setVerdict(PatchVerdict.COMPILES_ONLY);
                verification.setPatchedSummary("Compiled cleanly; test execution skipped");
                return saveResult(patch, verification);
            }

            // 3. Run selected tests (plus the original failing test)
            Set<String> selectors = resolveSelectors(repository.getId(), parsedDiff.changedFiles(), failure.getFailedTestName());
            if (selectors.isEmpty() && !runFullSuite) {
                verification.setVerdict(PatchVerdict.COMPILES_ONLY);
                verification.setPatchedSummary("Compiled cleanly; no matching tests selected");
                return saveResult(patch, verification);
            }

            RunnerExecutionResult selectedRun = testRunner.runTests(workspace.isolatedRoot(), List.copyOf(selectors));
            int selTotal = selectedRun.testCases().size();
            int selPassed = (int) selectedRun.testCases().stream().filter(t -> "PASSED".equals(t.status())).count();
            int selFailed = (int) selectedRun.testCases().stream()
                    .filter(t -> "FAILED".equals(t.status()) || "ERROR".equals(t.status())).count();

            verification.setTestExitCode(selectedRun.exitCode());
            verification.setTestDurationMs(selectedRun.durationMs());
            verification.setSelectedTestsTotal(selTotal);
            verification.setSelectedTestsPassed(selPassed);
            verification.setSelectedTestsFailed(selFailed);

            if (selectedRun.exitCode() != 0 || selFailed > 0) {
                verification.setVerdict(PatchVerdict.TEST_FAILURE);
                verification.setPatchedSummary("Selected tests failed (" + selPassed + "/" + selTotal + " passed)");
                verification.setFailureDetails(formatFailures(selectedRun.testCases()));
                return saveResult(patch, verification);
            }

            // 4. Optionally run full suite to check for regressions
            if (runFullSuite) {
                verification.setFullSuiteRan(true);
                RunnerExecutionResult fullRun = testRunner.runTests(workspace.isolatedRoot(), List.of());
                int fullFailed = (int) fullRun.testCases().stream()
                        .filter(t -> "FAILED".equals(t.status()) || "ERROR".equals(t.status())).count();
                if (fullRun.exitCode() != 0 || fullFailed > 0) {
                    verification.setRegressionDetected(true);
                    verification.setVerdict(PatchVerdict.TEST_FAILURE);
                    verification.setPatchedSummary("Regression detected in full suite (" + fullFailed + " failed)");
                    verification.setFailureDetails(formatFailures(fullRun.testCases()));
                    return saveResult(patch, verification);
                }
            }

            verification.setVerdict(PatchVerdict.VERIFIED);
            verification.setPatchedSummary("Verified: compiled and passed " + selPassed + "/" + selTotal
                    + " selected tests" + (runFullSuite ? " + full suite" : ""));
            return saveResult(patch, verification);
        }
    }

    private Set<String> resolveSelectors(Long repositoryId, List<String> changedFiles, String failedTestName) {
        Set<String> selectors = new LinkedHashSet<>();
        if (failedTestName != null && !failedTestName.isBlank()) {
            selectors.add(failedTestName.trim());
        }
        TestSelectionResult selection = testSelectionService.selectTests(
                repositoryId,
                new TestSelectionQuery(changedFiles, List.of(), SelectionMode.TRANSITIVE, null, null));
        for (SelectedTest st : selection.selectedTests()) {
            selectors.add(st.className() + "#" + st.methodName());
        }
        return selectors;
    }

    private String formatFailures(List<ExecutedTestCase> cases) {
        return cases.stream()
                .filter(t -> "FAILED".equals(t.status()) || "ERROR".equals(t.status()))
                .map(t -> t.className() + "#" + t.methodName() + ": " + t.failureMessage())
                .collect(Collectors.joining("\n"));
    }

    private PatchProposalView saveResult(PatchProposalEntity patch, PatchVerificationEntity verification) {
        patch.setVerificationStatus(verification.getVerdict());
        patchProposalJpaRepository.save(patch);
        patchVerificationJpaRepository.save(verification);
        List<PatchVerificationEntity> all = patchVerificationJpaRepository
                .findByPatchIdOrderByVerifiedAtDesc(patch.getId());
        return patchProposalService.toView(patch, all);
    }

    public record VerifyPatchCommand(
            boolean runFullSuite,
            boolean skipTests) {
    }
}
