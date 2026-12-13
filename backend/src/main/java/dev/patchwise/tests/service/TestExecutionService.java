package dev.patchwise.tests.service;

import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import dev.patchwise.tests.persistence.TestRunRecordEntity;
import dev.patchwise.tests.persistence.TestRunRecordJpaRepository;
import dev.patchwise.tests.service.TestRunner.ExecutedTestCase;
import dev.patchwise.tests.service.TestRunner.RunnerExecutionResult;
import dev.patchwise.tests.service.TestSelectionService.SelectedTest;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionQuery;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionResult;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Executes selected tests via TestRunner, records run metrics, and updates historical test failure counts.
 */
@Service
public class TestExecutionService {

    private final RepositoryJpaRepository repositoryJpaRepository;
    private final TestCaseJpaRepository testCaseJpaRepository;
    private final TestRunRecordJpaRepository testRunRecordJpaRepository;
    private final TestSelectionService selectionService;
    private final TestRunner testRunner;

    public TestExecutionService(
            RepositoryJpaRepository repositoryJpaRepository,
            TestCaseJpaRepository testCaseJpaRepository,
            TestRunRecordJpaRepository testRunRecordJpaRepository,
            TestSelectionService selectionService,
            TestRunner testRunner) {
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.testCaseJpaRepository = testCaseJpaRepository;
        this.testRunRecordJpaRepository = testRunRecordJpaRepository;
        this.selectionService = selectionService;
        this.testRunner = testRunner;
    }

    @Transactional
    public TestRunReport runTests(Long repositoryId, TestSelectionQuery selectionQuery) {
        RepositoryEntity repository = repositoryJpaRepository.findById(repositoryId)
                .orElseThrow(() -> new RepositoryNotFoundException(repositoryId));

        TestSelectionResult selection = selectionService.selectTests(repositoryId, selectionQuery);
        if (selection.selectedTests().isEmpty()) {
            TestRunRecordEntity emptyRecord = saveRunRecord(repository, selection.mode(), 0, 0, 0, 0L, 0);
            return new TestRunReport(
                    emptyRecord.getId(),
                    repositoryId,
                    selection.mode(),
                    0,
                    0,
                    0,
                    0L,
                    0,
                    "",
                    "",
                    List.of());
        }

        List<String> selectors = selection.mode() == SelectionMode.FULL_SUITE
                ? List.of()
                : selection.selectedTests().stream()
                        .map(t -> t.className() + "#" + t.methodName())
                        .distinct()
                        .toList();

        RunnerExecutionResult result = testRunner.runTests(Path.of(repository.getRootPath()), selectors);

        int passed = 0;
        int failed = 0;
        for (ExecutedTestCase tc : result.testCases()) {
            if ("PASSED".equals(tc.status())) {
                passed++;
            } else if ("FAILED".equals(tc.status()) || "ERROR".equals(tc.status())) {
                failed++;
            }
            updateTestHistory(repositoryId, tc);
        }

        int total = result.testCases().isEmpty() ? selection.selectedCount() : result.testCases().size();
        TestRunRecordEntity record = saveRunRecord(
                repository,
                selection.mode(),
                total,
                passed,
                failed,
                result.durationMs(),
                result.exitCode());

        return new TestRunReport(
                record.getId(),
                repositoryId,
                selection.mode(),
                total,
                passed,
                failed,
                result.durationMs(),
                result.exitCode(),
                result.stdout(),
                result.stderr(),
                result.testCases());
    }

    private void updateTestHistory(Long repositoryId, ExecutedTestCase tc) {
        Optional<TestCaseEntity> maybeEntity = testCaseJpaRepository
                .findByRepositoryIdAndClassNameAndMethodName(repositoryId, tc.className(), tc.methodName());
        if (maybeEntity.isPresent()) {
            TestCaseEntity entity = maybeEntity.get();
            entity.setLastStatus(tc.status());
            entity.setLastDurationMs(tc.durationMs());
            if ("FAILED".equals(tc.status()) || "ERROR".equals(tc.status())) {
                entity.setHistoricalFailureCount(entity.getHistoricalFailureCount() + 1);
            }
            testCaseJpaRepository.save(entity);
        }
    }

    private TestRunRecordEntity saveRunRecord(
            RepositoryEntity repository,
            SelectionMode mode,
            int total,
            int passed,
            int failed,
            long durationMs,
            int exitCode) {
        TestRunRecordEntity record = new TestRunRecordEntity();
        record.setRepository(repository);
        record.setExecutedAt(Instant.now());
        record.setSelectionMode(mode);
        record.setTotalTests(total);
        record.setPassedTests(passed);
        record.setFailedTests(failed);
        record.setDurationMs(durationMs);
        record.setExitCode(exitCode);
        return testRunRecordJpaRepository.save(record);
    }

    public record TestRunReport(
            Long runId,
            Long repositoryId,
            SelectionMode mode,
            int totalTests,
            int passedTests,
            int failedTests,
            long durationMs,
            int exitCode,
            String stdout,
            String stderr,
            List<ExecutedTestCase> testCases) {
    }
}
