package dev.patchwise.patch.persistence;

import dev.patchwise.patch.model.PatchVerdict;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "patch_verifications")
public class PatchVerificationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "patch_id", nullable = false)
    private PatchProposalEntity patch;

    @Enumerated(EnumType.STRING)
    @Column(name = "verdict", nullable = false, length = 32)
    private PatchVerdict verdict;

    @Column(name = "base_identity", nullable = false, length = 255)
    private String baseIdentity;

    @Column(name = "isolation_mode", nullable = false, length = 32)
    private String isolationMode;

    @Column(name = "compile_exit_code")
    private Integer compileExitCode;

    @Column(name = "compile_duration_ms")
    private Long compileDurationMs;

    @Column(name = "compile_stdout", columnDefinition = "TEXT")
    private String compileStdout;

    @Column(name = "compile_stderr", columnDefinition = "TEXT")
    private String compileStderr;

    @Column(name = "test_exit_code")
    private Integer testExitCode;

    @Column(name = "test_duration_ms")
    private Long testDurationMs;

    @Column(name = "selected_tests_total", nullable = false)
    private int selectedTestsTotal;

    @Column(name = "selected_tests_passed", nullable = false)
    private int selectedTestsPassed;

    @Column(name = "selected_tests_failed", nullable = false)
    private int selectedTestsFailed;

    @Column(name = "full_suite_ran", nullable = false)
    private boolean fullSuiteRan;

    @Column(name = "regression_detected", nullable = false)
    private boolean regressionDetected;

    @Column(name = "baseline_summary", columnDefinition = "TEXT")
    private String baselineSummary;

    @Column(name = "patched_summary", columnDefinition = "TEXT")
    private String patchedSummary;

    @Column(name = "failure_details", columnDefinition = "TEXT")
    private String failureDetails;

    @Column(name = "verified_at", nullable = false)
    private Instant verifiedAt;

    public Long getId() {
        return id;
    }

    public PatchProposalEntity getPatch() {
        return patch;
    }

    public void setPatch(PatchProposalEntity patch) {
        this.patch = patch;
    }

    public PatchVerdict getVerdict() {
        return verdict;
    }

    public void setVerdict(PatchVerdict verdict) {
        this.verdict = verdict;
    }

    public String getBaseIdentity() {
        return baseIdentity;
    }

    public void setBaseIdentity(String baseIdentity) {
        this.baseIdentity = baseIdentity;
    }

    public String getIsolationMode() {
        return isolationMode;
    }

    public void setIsolationMode(String isolationMode) {
        this.isolationMode = isolationMode;
    }

    public Integer getCompileExitCode() {
        return compileExitCode;
    }

    public void setCompileExitCode(Integer compileExitCode) {
        this.compileExitCode = compileExitCode;
    }

    public Long getCompileDurationMs() {
        return compileDurationMs;
    }

    public void setCompileDurationMs(Long compileDurationMs) {
        this.compileDurationMs = compileDurationMs;
    }

    public String getCompileStdout() {
        return compileStdout;
    }

    public void setCompileStdout(String compileStdout) {
        this.compileStdout = compileStdout;
    }

    public String getCompileStderr() {
        return compileStderr;
    }

    public void setCompileStderr(String compileStderr) {
        this.compileStderr = compileStderr;
    }

    public Integer getTestExitCode() {
        return testExitCode;
    }

    public void setTestExitCode(Integer testExitCode) {
        this.testExitCode = testExitCode;
    }

    public Long getTestDurationMs() {
        return testDurationMs;
    }

    public void setTestDurationMs(Long testDurationMs) {
        this.testDurationMs = testDurationMs;
    }

    public int getSelectedTestsTotal() {
        return selectedTestsTotal;
    }

    public void setSelectedTestsTotal(int selectedTestsTotal) {
        this.selectedTestsTotal = selectedTestsTotal;
    }

    public int getSelectedTestsPassed() {
        return selectedTestsPassed;
    }

    public void setSelectedTestsPassed(int selectedTestsPassed) {
        this.selectedTestsPassed = selectedTestsPassed;
    }

    public int getSelectedTestsFailed() {
        return selectedTestsFailed;
    }

    public void setSelectedTestsFailed(int selectedTestsFailed) {
        this.selectedTestsFailed = selectedTestsFailed;
    }

    public boolean isFullSuiteRan() {
        return fullSuiteRan;
    }

    public void setFullSuiteRan(boolean fullSuiteRan) {
        this.fullSuiteRan = fullSuiteRan;
    }

    public boolean isRegressionDetected() {
        return regressionDetected;
    }

    public void setRegressionDetected(boolean regressionDetected) {
        this.regressionDetected = regressionDetected;
    }

    public String getBaselineSummary() {
        return baselineSummary;
    }

    public void setBaselineSummary(String baselineSummary) {
        this.baselineSummary = baselineSummary;
    }

    public String getPatchedSummary() {
        return patchedSummary;
    }

    public void setPatchedSummary(String patchedSummary) {
        this.patchedSummary = patchedSummary;
    }

    public String getFailureDetails() {
        return failureDetails;
    }

    public void setFailureDetails(String failureDetails) {
        this.failureDetails = failureDetails;
    }

    public Instant getVerifiedAt() {
        return verifiedAt;
    }

    public void setVerifiedAt(Instant verifiedAt) {
        this.verifiedAt = verifiedAt;
    }
}
