package dev.patchwise.benchmark;

import dev.patchwise.diagnosis.service.FailureDiagnosisService;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.CreateDiagnosisCommand;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.DiagnosisReport;
import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.graph.service.ImpactAnalysisService;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactQuery;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactReport;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryIngestionService;
import dev.patchwise.ingestion.service.RepositoryIngestionService.RepositoryView;
import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.service.TestComparisonService;
import dev.patchwise.tests.service.TestComparisonService.ComparisonReport;
import dev.patchwise.tests.service.TestDiscoveryService;
import dev.patchwise.tests.service.TestDiscoveryService.TestDiscoveryResult;
import dev.patchwise.tests.service.TestSelectionService;
import dev.patchwise.tests.service.TestSelectionService.SelectedTest;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionQuery;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

/**
 * Executes reproducible benchmarks over versioned fixture repositories and measures actual metrics.
 */
@Service
public class BenchmarkService {

    private final RepositoryIngestionService ingestionService;
    private final DependencyGraphService graphService;
    private final ImpactAnalysisService impactService;
    private final TestDiscoveryService discoveryService;
    private final TestSelectionService selectionService;
    private final TestComparisonService comparisonService;
    private final FailureDiagnosisService diagnosisService;
    private final RepositoryJpaRepository repositoryJpaRepository;
    private final ObjectMapper objectMapper;

    private volatile BenchmarkReport lastReport;

    public BenchmarkService(
            RepositoryIngestionService ingestionService,
            DependencyGraphService graphService,
            ImpactAnalysisService impactService,
            TestDiscoveryService discoveryService,
            TestSelectionService selectionService,
            TestComparisonService comparisonService,
            FailureDiagnosisService diagnosisService,
            RepositoryJpaRepository repositoryJpaRepository,
            ObjectMapper objectMapper) {
        this.ingestionService = ingestionService;
        this.graphService = graphService;
        this.impactService = impactService;
        this.discoveryService = discoveryService;
        this.selectionService = selectionService;
        this.comparisonService = comparisonService;
        this.diagnosisService = diagnosisService;
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.objectMapper = objectMapper;
    }

    public BenchmarkReport runBenchmarks(Path configPath, boolean runMavenExecution) throws IOException {
        Path normalizedConfig = configPath.toAbsolutePath().normalize();
        BenchmarkConfig config = objectMapper.readValue(Files.readString(normalizedConfig), BenchmarkConfig.class);

        List<BenchmarkCaseResult> caseResults = new ArrayList<>();
        for (BenchmarkCaseSpec spec : config.cases()) {
            Path repoPath = Path.of(spec.repoPath()).toAbsolutePath().normalize();
            caseResults.add(runSingleCase(spec, repoPath, runMavenExecution));
        }

        BenchmarkReport report = new BenchmarkReport(
                config.benchmarkVersion(),
                Instant.now(),
                runMavenExecution,
                caseResults);
        this.lastReport = report;
        return report;
    }

    public BenchmarkReport getLastReport() {
        return lastReport;
    }

    private BenchmarkCaseResult runSingleCase(BenchmarkCaseSpec spec, Path repoPath, boolean runMavenExecution)
            throws IOException {
        long memBefore = usedMemoryMb();

        long ingestStart = System.nanoTime();
        RepositoryView repo = ingestionService.ingest(repoPath);
        long parseDurationMs = Math.max(1L, (System.nanoTime() - ingestStart) / 1_000_000L);
        double throughputFilesPerSec = round2((repo.stats().totalFiles() * 1000.0) / parseDurationMs);

        try {
            long graphStart = System.nanoTime();
            DependencyGraph graph = graphService.analyzeAndPersist(repo.id());
            long graphDurationMs = Math.max(1L, (System.nanoTime() - graphStart) / 1_000_000L);

            ImpactReport impact = impactService.analyzeImpact(
                    repo.id(),
                    new ImpactQuery(spec.changedFiles(), null, null, null, null,
                            TraversalAlgorithm.BFS, null, null));
            PrecisionRecall impactPr = computePrecisionRecall(
                    new HashSet<>(impact.affectedFiles()),
                    new HashSet<>(spec.expectedAffectedFiles()));

            TestDiscoveryResult discovered = discoveryService.discoverAndPersist(repo.id());
            TestSelectionResult selection = selectionService.selectTests(
                    repo.id(),
                    new TestSelectionQuery(spec.changedFiles(), List.of(), SelectionMode.TRANSITIVE, null, null));

            Set<String> selectedNames = new HashSet<>();
            for (SelectedTest st : selection.selectedTests()) {
                selectedNames.add(st.className() + "#" + st.methodName());
            }
            PrecisionRecall selectionPr = computePrecisionRecall(
                    selectedNames,
                    new HashSet<>(spec.expectedSelectedTests()));
            double testReductionPercent = discovered.discoveredTestCount() == 0
                    ? 0.0
                    : round2(((discovered.discoveredTestCount() - selection.selectedCount()) * 100.0)
                    / discovered.discoveredTestCount());

            Long selectedExecMs = null;
            Long fullExecMs = null;
            if (runMavenExecution && spec.hasMavenTests() && discovered.discoveredTestCount() > 0) {
                ComparisonReport cmp = comparisonService.compare(
                        repo.id(),
                        new TestSelectionQuery(spec.changedFiles(), List.of(), SelectionMode.TRANSITIVE, null, null));
                selectedExecMs = cmp.selectedRun().durationMs();
                fullExecMs = cmp.fullSuiteRun().durationMs();
            }

            Long diagnosisLatencyMs = null;
            if (spec.injectedFailure() != null) {
                long diagStart = System.nanoTime();
                DiagnosisReport diag = diagnosisService.createDiagnosis(new CreateDiagnosisCommand(
                        repo.id(),
                        spec.injectedFailure().failedTestName(),
                        spec.injectedFailure().exceptionType(),
                        spec.injectedFailure().errorMessage(),
                        spec.injectedFailure().stackTrace(),
                        "", "", 10L, null,
                        spec.changedFiles(), List.of(), "mock", null));
                diagnosisLatencyMs = Math.max(1L, (System.nanoTime() - diagStart) / 1_000_000L);
            }

            long memAfter = usedMemoryMb();

            return new BenchmarkCaseResult(
                    spec.id(),
                    repo.stats().totalFiles(),
                    graph.stats().nodeCount(),
                    graph.stats().edgeCount(),
                    parseDurationMs,
                    throughputFilesPerSec,
                    graphDurationMs,
                    impactPr.precision(),
                    impactPr.recall(),
                    selectionPr.precision(),
                    selectionPr.recall(),
                    testReductionPercent,
                    selectedExecMs,
                    fullExecMs,
                    diagnosisLatencyMs,
                    Math.max(0L, memAfter - memBefore),
                    memAfter);
        } finally {
            repositoryJpaRepository.deleteById(repo.id());
        }
    }

    private PrecisionRecall computePrecisionRecall(Set<String> predicted, Set<String> expected) {
        if (expected.isEmpty() && predicted.isEmpty()) {
            return new PrecisionRecall(1.0, 1.0);
        }
        int tp = 0;
        for (String item : predicted) {
            if (expected.contains(item)) {
                tp++;
            }
        }
        double precision = predicted.isEmpty() ? 1.0 : round4((double) tp / predicted.size());
        double recall = expected.isEmpty() ? 1.0 : round4((double) tp / expected.size());
        return new PrecisionRecall(precision, recall);
    }

    private long usedMemoryMb() {
        Runtime rt = Runtime.getRuntime();
        return (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private record PrecisionRecall(double precision, double recall) {
    }

    public record BenchmarkConfig(
            String benchmarkVersion,
            List<BenchmarkCaseSpec> cases) {
    }

    public record BenchmarkCaseSpec(
            String id,
            String repoPath,
            boolean hasMavenTests,
            int expectedFiles,
            int expectedTypes,
            List<String> changedFiles,
            List<String> expectedAffectedFiles,
            List<String> expectedSelectedTests,
            InjectedFailureSpec injectedFailure) {
    }

    public record InjectedFailureSpec(
            String failedTestName,
            String exceptionType,
            String errorMessage,
            String stackTrace) {
    }

    public record BenchmarkCaseResult(
            String id,
            int totalFiles,
            int graphNodes,
            int graphEdges,
            long parsingTimeMs,
            double parsingThroughputFilesPerSec,
            long graphConstructionTimeMs,
            double impactPrecision,
            double impactRecall,
            double testSelectionPrecision,
            double testSelectionRecall,
            double testReductionPercent,
            Long selectedSuiteDurationMs,
            Long fullSuiteDurationMs,
            Long diagnosisLatencyMs,
            long memoryDeltaMb,
            long heapUsedMb) {
    }

    public record BenchmarkReport(
            String benchmarkVersion,
            Instant executedAt,
            boolean mavenExecutionIncluded,
            List<BenchmarkCaseResult> cases) {
    }
}
