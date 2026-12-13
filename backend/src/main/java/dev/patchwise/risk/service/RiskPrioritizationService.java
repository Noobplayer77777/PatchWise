package dev.patchwise.risk.service;

import dev.patchwise.graph.service.ImpactAnalysisService;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactQuery;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactReport;
import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import dev.patchwise.tests.service.TestSelectionService;
import dev.patchwise.tests.service.TestSelectionService.SelectedTest;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionQuery;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionResult;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Prioritizes tests using change risk, dependency distance, historical failures, and execution cost,
 * supports feature ablation, and evaluates against the Phase 3 baseline.
 */
@Service
public class RiskPrioritizationService {

    private final TestSelectionService baselineSelectionService;
    private final ImpactAnalysisService impactAnalysisService;
    private final TestCaseJpaRepository testCaseJpaRepository;

    public RiskPrioritizationService(
            TestSelectionService baselineSelectionService,
            ImpactAnalysisService impactAnalysisService,
            TestCaseJpaRepository testCaseJpaRepository) {
        this.baselineSelectionService = baselineSelectionService;
        this.impactAnalysisService = impactAnalysisService;
        this.testCaseJpaRepository = testCaseJpaRepository;
    }

    @Transactional(readOnly = true)
    public PrioritizedTestResult prioritize(
            Long repositoryId,
            List<String> changedFiles,
            List<String> changedSymbols,
            String ablateFeature) throws java.io.IOException {

        long startNanos = System.nanoTime();
        TestSelectionResult baseline = baselineSelectionService.selectTests(
                repositoryId,
                new TestSelectionQuery(changedFiles, changedSymbols, SelectionMode.TRANSITIVE, null, null));

        List<String> seeds = new ArrayList<>();
        if (changedFiles != null) seeds.addAll(changedFiles);
        if (changedSymbols != null) seeds.addAll(changedSymbols);

        ImpactReport impact = impactAnalysisService.analyzeImpact(
                repositoryId,
                new ImpactQuery(seeds, null, null, null, null, null, null, null));

        Map<Long, TestCaseEntity> entityById = new HashMap<>();
        for (TestCaseEntity tc : testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repositoryId)) {
            entityById.put(tc.getId(), tc);
        }

        double normalizedRisk = impact.riskScore().totalScore() / 100.0;
        List<PrioritizedTest> ranked = new ArrayList<>();

        for (SelectedTest st : baseline.selectedTests()) {
            TestCaseEntity entity = entityById.get(st.testId());
            long durationMs = (entity != null && entity.getLastDurationMs() != null)
                    ? entity.getLastDurationMs()
                    : 100L;

            double riskComponent = "risk".equalsIgnoreCase(ablateFeature) ? 0.0 : normalizedRisk * 30.0;
            double distanceComponent = "distance".equalsIgnoreCase(ablateFeature)
                    ? 0.0
                    : (1.0 / (1.0 + Math.max(0, st.graphDistance()))) * 35.0;
            double failureComponent = "historicalFailure".equalsIgnoreCase(ablateFeature)
                    ? 0.0
                    : Math.min(1.0, st.historicalFailureCount() / 3.0) * 25.0;
            double costPenalty = "executionCost".equalsIgnoreCase(ablateFeature)
                    ? 0.0
                    : Math.min(1.0, durationMs / 5000.0) * 10.0;

            double priorityScore = round2(Math.max(0.0, riskComponent + distanceComponent + failureComponent - costPenalty));
            ranked.add(new PrioritizedTest(
                    st.testId(),
                    st.className(),
                    st.methodName(),
                    st.filePath(),
                    st.score(),
                    priorityScore,
                    st.graphDistance(),
                    st.historicalFailureCount(),
                    durationMs,
                    st.reasons()));
        }

        ranked.sort(Comparator
                .comparingDouble(PrioritizedTest::priorityScore).reversed()
                .thenComparingInt(PrioritizedTest::graphDistance)
                .thenComparing(PrioritizedTest::className)
                .thenComparing(PrioritizedTest::methodName));

        long overheadMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
        return new PrioritizedTestResult(
                repositoryId,
                ablateFeature,
                impact.riskScore().totalScore(),
                baseline.totalDiscoveredTests(),
                ranked.size(),
                overheadMs,
                ranked,
                baseline.selectedTests());
    }

    public EvaluationComparison evaluate(
            PrioritizedTestResult prioritized,
            Set<String> actualFailingTests,
            int totalSuiteSize) {

        List<String> phase8Order = prioritized.prioritizedTests().stream()
                .map(t -> t.className() + "#" + t.methodName())
                .toList();
        List<String> phase3Order = prioritized.baselineTests().stream()
                .map(t -> t.className() + "#" + t.methodName())
                .toList();

        Map<String, Long> durationLookup = new HashMap<>();
        for (PrioritizedTest t : prioritized.prioritizedTests()) {
            durationLookup.put(t.className() + "#" + t.methodName(), t.estimatedDurationMs());
        }

        EvaluationMetrics phase8 = computeMetrics(phase8Order, actualFailingTests, durationLookup, totalSuiteSize);
        EvaluationMetrics phase3 = computeMetrics(phase3Order, actualFailingTests, durationLookup, totalSuiteSize);

        return new EvaluationComparison(
                prioritized.ablatedFeature(),
                prioritized.scoringOverheadMs(),
                phase8,
                phase3);
    }

    private EvaluationMetrics computeMetrics(
            List<String> orderedTests,
            Set<String> failingTests,
            Map<String, Long> durationLookup,
            int totalSuiteSize) {
        int caught = 0;
        long cumulativeMs = 0L;
        Long timeToFirstFailureMs = null;
        double rankSum = 0.0;

        for (int i = 0; i < orderedTests.size(); i++) {
            String testName = orderedTests.get(i);
            cumulativeMs += durationLookup.getOrDefault(testName, 100L);
            if (failingTests.contains(testName)) {
                caught++;
                rankSum += (i + 1);
                if (timeToFirstFailureMs == null) {
                    timeToFirstFailureMs = cumulativeMs;
                }
            }
        }

        double failureDetectionRate = failingTests.isEmpty() ? 1.0 : round4((double) caught / failingTests.size());
        double reductionPercent = totalSuiteSize == 0
                ? 0.0
                : round2(((totalSuiteSize - orderedTests.size()) * 100.0) / totalSuiteSize);

        double apfd;
        if (failingTests.isEmpty() || orderedTests.isEmpty()) {
            apfd = failingTests.isEmpty() ? 1.0 : 0.0;
        } else {
            int n = orderedTests.size();
            int m = failingTests.size();
            apfd = round4(Math.max(0.0, Math.min(1.0, 1.0 - (rankSum / (n * (double) m)) + (1.0 / (2.0 * n)))));
        }

        int totalNonFailing = Math.max(0, totalSuiteSize - failingTests.size());
        int nonFailingSelected = Math.max(0, orderedTests.size() - caught);
        double falsePositiveRate = totalNonFailing == 0 ? 0.0 : round4((double) nonFailingSelected / totalNonFailing);

        return new EvaluationMetrics(
                failureDetectionRate,
                timeToFirstFailureMs,
                reductionPercent,
                apfd,
                falsePositiveRate);
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    public record PrioritizedTest(
            Long testId,
            String className,
            String methodName,
            String filePath,
            double baselineScore,
            double priorityScore,
            int graphDistance,
            int historicalFailureCount,
            long estimatedDurationMs,
            List<String> reasons) {
    }

    public record PrioritizedTestResult(
            Long repositoryId,
            String ablatedFeature,
            double repositoryRiskScore,
            int totalDiscoveredTests,
            int selectedCount,
            long scoringOverheadMs,
            List<PrioritizedTest> prioritizedTests,
            List<SelectedTest> baselineTests) {
    }

    public record EvaluationMetrics(
            double failureDetectionRate,
            Long timeToFirstFailingTestMs,
            double testSuiteReductionPercent,
            double rankingQualityApfd,
            double falsePositiveRate) {
    }

    public record EvaluationComparison(
            String ablatedFeature,
            long scoringOverheadMs,
            EvaluationMetrics phase8RiskAware,
            EvaluationMetrics phase3Baseline) {
    }
}
