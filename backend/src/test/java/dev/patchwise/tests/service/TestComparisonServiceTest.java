package dev.patchwise.tests.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.service.TestComparisonService.ComparisonMetrics;
import dev.patchwise.tests.service.TestExecutionService.TestRunReport;
import dev.patchwise.tests.service.TestRunner.ExecutedTestCase;
import java.util.List;
import org.junit.jupiter.api.Test;

class TestComparisonServiceTest {

    private final TestComparisonService comparisonService = new TestComparisonService(null);

    @Test
    void computesReductionRecallAndPrecisionWhenFailureIsCaught() {
        TestRunReport selected = new TestRunReport(
                1L, 1L, SelectionMode.TRANSITIVE, 2, 1, 1, 200L, 1, "", "",
                List.of(
                        new ExecutedTestCase("com.example.A", "ok", "PASSED", 80L, null, null),
                        new ExecutedTestCase("com.example.B", "broken", "FAILED", 120L, "boom", "trace")));

        TestRunReport full = new TestRunReport(
                2L, 1L, SelectionMode.FULL_SUITE, 4, 3, 1, 500L, 1, "", "",
                List.of(
                        new ExecutedTestCase("com.example.A", "ok", "PASSED", 80L, null, null),
                        new ExecutedTestCase("com.example.B", "broken", "FAILED", 120L, "boom", "trace"),
                        new ExecutedTestCase("com.example.C", "ok2", "PASSED", 150L, null, null),
                        new ExecutedTestCase("com.example.D", "ok3", "PASSED", 150L, null, null)));

        ComparisonMetrics metrics = comparisonService.computeMetrics(selected, full);

        assertThat(metrics.fullSuiteTestCount()).isEqualTo(4);
        assertThat(metrics.selectedTestCount()).isEqualTo(2);
        assertThat(metrics.testReductionPercent()).isEqualTo(50.0);
        assertThat(metrics.executionTimeReductionPercent()).isEqualTo(60.0);
        assertThat(metrics.missedFailureCount()).isZero();
        assertThat(metrics.selectionRecall()).isEqualTo(1.0);
        assertThat(metrics.precision()).isEqualTo(0.5);
    }

    @Test
    void computesMissedFailuresAndReducedRecall() {
        TestRunReport selected = new TestRunReport(
                1L, 1L, SelectionMode.DIRECT, 1, 1, 0, 100L, 0, "", "",
                List.of(new ExecutedTestCase("com.example.A", "ok", "PASSED", 100L, null, null)));

        TestRunReport full = new TestRunReport(
                2L, 1L, SelectionMode.FULL_SUITE, 2, 1, 1, 200L, 1, "", "",
                List.of(
                        new ExecutedTestCase("com.example.A", "ok", "PASSED", 100L, null, null),
                        new ExecutedTestCase("com.example.B", "missed", "FAILED", 100L, "err", "trace")));

        ComparisonMetrics metrics = comparisonService.computeMetrics(selected, full);

        assertThat(metrics.missedFailureCount()).isEqualTo(1);
        assertThat(metrics.selectionRecall()).isEqualTo(0.0);
        assertThat(metrics.precision()).isEqualTo(0.0);
    }
}
