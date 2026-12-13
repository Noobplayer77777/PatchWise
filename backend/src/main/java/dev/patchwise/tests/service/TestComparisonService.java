package dev.patchwise.tests.service;

import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.service.TestExecutionService.TestRunReport;
import dev.patchwise.tests.service.TestRunner.ExecutedTestCase;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionQuery;
import java.util.HashSet;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Compares selected-test execution against full-suite execution and computes reduction, recall, and precision.
 */
@Service
public class TestComparisonService {

    private final TestExecutionService executionService;

    public TestComparisonService(TestExecutionService executionService) {
        this.executionService = executionService;
    }

    @Transactional
    public ComparisonReport compare(Long repositoryId, TestSelectionQuery selectionQuery) {
        SelectionMode selectedMode = selectionQuery.mode() == null || selectionQuery.mode() == SelectionMode.FULL_SUITE
                ? SelectionMode.TRANSITIVE
                : selectionQuery.mode();

        TestSelectionQuery selectedQuery = new TestSelectionQuery(
                selectionQuery.changedFiles(),
                selectionQuery.changedSymbols(),
                selectedMode,
                selectionQuery.weights(),
                selectionQuery.maxDepth());

        TestSelectionQuery fullQuery = new TestSelectionQuery(
                selectionQuery.changedFiles(),
                selectionQuery.changedSymbols(),
                SelectionMode.FULL_SUITE,
                selectionQuery.weights(),
                selectionQuery.maxDepth());

        TestRunReport selectedRun = executionService.runTests(repositoryId, selectedQuery);
        TestRunReport fullRun = executionService.runTests(repositoryId, fullQuery);

        ComparisonMetrics metrics = computeMetrics(selectedRun, fullRun);
        return new ComparisonReport(repositoryId, selectedMode, selectedRun, fullRun, metrics);
    }

    public ComparisonMetrics computeMetrics(TestRunReport selectedRun, TestRunReport fullRun) {
        int fullTotal = fullRun.totalTests();
        int selectedTotal = selectedRun.totalTests();

        double testReductionPercent = fullTotal == 0
                ? 0.0
                : round2(((fullTotal - selectedTotal) * 100.0) / fullTotal);

        double executionTimeReductionPercent = fullRun.durationMs() <= 0
                ? 0.0
                : round2(((fullRun.durationMs() - selectedRun.durationMs()) * 100.0) / fullRun.durationMs());

        Set<String> fullFailures = extractFailures(fullRun);
        Set<String> selectedFailures = extractFailures(selectedRun);

        int truePositiveFailures = 0;
        int missedFailureCount = 0;
        for (String fullFailure : fullFailures) {
            if (selectedFailures.contains(fullFailure)) {
                truePositiveFailures++;
            } else {
                missedFailureCount++;
            }
        }

        double selectionRecall = fullFailures.isEmpty()
                ? 1.0
                : round4((double) truePositiveFailures / fullFailures.size());

        double precision;
        if (selectedTotal == 0) {
            precision = fullFailures.isEmpty() ? 1.0 : 0.0;
        } else {
            precision = round4((double) truePositiveFailures / selectedTotal);
        }

        return new ComparisonMetrics(
                fullTotal,
                selectedTotal,
                fullRun.durationMs(),
                selectedRun.durationMs(),
                testReductionPercent,
                executionTimeReductionPercent,
                missedFailureCount,
                selectionRecall,
                precision);
    }

    private Set<String> extractFailures(TestRunReport run) {
        Set<String> failures = new HashSet<>();
        for (ExecutedTestCase tc : run.testCases()) {
            if ("FAILED".equals(tc.status()) || "ERROR".equals(tc.status())) {
                failures.add(tc.className() + "#" + tc.methodName());
            }
        }
        return failures;
    }

    private double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    public record ComparisonReport(
            Long repositoryId,
            SelectionMode selectedMode,
            TestRunReport selectedRun,
            TestRunReport fullSuiteRun,
            ComparisonMetrics metrics) {
    }

    public record ComparisonMetrics(
            int fullSuiteTestCount,
            int selectedTestCount,
            long fullSuiteDurationMs,
            long selectedDurationMs,
            double testReductionPercent,
            double executionTimeReductionPercent,
            int missedFailureCount,
            double selectionRecall,
            double precision) {
    }
}
