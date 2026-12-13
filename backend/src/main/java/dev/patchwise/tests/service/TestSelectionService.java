package dev.patchwise.tests.service;

import dev.patchwise.graph.model.AffectedSymbol;
import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.model.TraversalDirection;
import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.graph.service.GraphTraversalService;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.model.TestFramework;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import dev.patchwise.tests.persistence.TestSymbolMappingEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Selects and ranks tests for a set of changed files or symbols using DIRECT, TRANSITIVE, or FULL_SUITE modes.
 */
@Service
public class TestSelectionService {

    private static final int DEFAULT_MAX_DEPTH = 10;

    private final TestCaseJpaRepository testCaseJpaRepository;
    private final TestDiscoveryService testDiscoveryService;
    private final DependencyGraphService graphService;
    private final GraphTraversalService traversalService;
    private final TestRankingProperties defaultWeights;

    public TestSelectionService(
            TestCaseJpaRepository testCaseJpaRepository,
            TestDiscoveryService testDiscoveryService,
            DependencyGraphService graphService,
            GraphTraversalService traversalService,
            TestRankingProperties defaultWeights) {
        this.testCaseJpaRepository = testCaseJpaRepository;
        this.testDiscoveryService = testDiscoveryService;
        this.graphService = graphService;
        this.traversalService = traversalService;
        this.defaultWeights = defaultWeights;
    }

    @Transactional
    public TestSelectionResult selectTests(Long repositoryId, TestSelectionQuery query) {
        List<TestCaseEntity> allTests = testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repositoryId);
        if (allTests.isEmpty()) {
            // Attempt discovery if tests have not been discovered yet
            testDiscoveryService.discoverAndPersist(repositoryId);
            allTests = testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repositoryId);
        }

        SelectionMode mode = query.mode() != null ? query.mode() : SelectionMode.TRANSITIVE;
        RankingWeights weights = resolveWeights(query.weights());
        DependencyGraph graph = graphService.getGraph(repositoryId);

        Set<String> normalizedChangedFiles = normalizePaths(query.changedFiles());
        Set<String> changedInputs = new TreeSet<>(normalizedChangedFiles);
        if (query.changedSymbols() != null) {
            for (String s : query.changedSymbols()) {
                if (s != null && !s.isBlank()) {
                    changedInputs.add(s.trim());
                }
            }
        }

        Set<String> seedKeys = resolveSeedKeys(graph, changedInputs);
        Map<String, AffectedSymbol> transitiveAffectedByKey = new HashMap<>();
        if (mode == SelectionMode.TRANSITIVE && !seedKeys.isEmpty()) {
            int maxDepth = query.maxDepth() != null && query.maxDepth() > 0 ? query.maxDepth() : DEFAULT_MAX_DEPTH;
            List<AffectedSymbol> affected = traversalService.traverse(
                    graph.nodes(),
                    graph.edges(),
                    seedKeys,
                    TraversalDirection.REVERSE,
                    TraversalAlgorithm.BFS,
                    maxDepth);
            for (AffectedSymbol sym : affected) {
                transitiveAffectedByKey.put(sym.nodeKey(), sym);
            }
        }

        List<SelectedTest> selected = new ArrayList<>();
        List<ExcludedTest> excluded = new ArrayList<>();

        for (TestCaseEntity test : allTests) {
            if (mode == SelectionMode.FULL_SUITE) {
                double score = scoreTest(0.0, 0, 0, test.getHistoricalFailureCount(), weights);
                selected.add(new SelectedTest(
                        test.getId(),
                        test.getClassName(),
                        test.getMethodName(),
                        test.getFilePath(),
                        test.getFramework(),
                        score,
                        0,
                        0,
                        test.getHistoricalFailureCount(),
                        List.of("FULL_SUITE mode selected all discovered tests"),
                        List.of()));
                continue;
            }

            SelectionMatch match = evaluateTestMatch(
                    test,
                    mode,
                    normalizedChangedFiles,
                    changedInputs,
                    seedKeys,
                    transitiveAffectedByKey);

            if (match.selected()) {
                double score = scoreTest(
                        match.directStrength(),
                        match.minDistance(),
                        match.matchedSymbolCount(),
                        test.getHistoricalFailureCount(),
                        weights);
                selected.add(new SelectedTest(
                        test.getId(),
                        test.getClassName(),
                        test.getMethodName(),
                        test.getFilePath(),
                        test.getFramework(),
                        score,
                        match.minDistance(),
                        match.matchedSymbolCount(),
                        test.getHistoricalFailureCount(),
                        match.reasons(),
                        match.dependencyPaths()));
            } else {
                excluded.add(new ExcludedTest(
                        test.getId(),
                        test.getClassName(),
                        test.getMethodName(),
                        test.getFilePath(),
                        mode == SelectionMode.DIRECT
                                ? "No direct dependency on changed files or symbols"
                                : "Not reachable from changed files or symbols in dependency graph"));
            }
        }

        selected.sort(Comparator
                .comparingDouble(SelectedTest::score).reversed()
                .thenComparingInt(SelectedTest::graphDistance)
                .thenComparing(SelectedTest::className)
                .thenComparing(SelectedTest::methodName));

        excluded.sort(Comparator
                .comparing(ExcludedTest::className)
                .thenComparing(ExcludedTest::methodName));

        return new TestSelectionResult(
                repositoryId,
                mode,
                allTests.size(),
                selected.size(),
                excluded.size(),
                weights,
                selected,
                excluded);
    }

    private SelectionMatch evaluateTestMatch(
            TestCaseEntity test,
            SelectionMode mode,
            Set<String> changedFiles,
            Set<String> changedInputs,
            Set<String> seedKeys,
            Map<String, AffectedSymbol> transitiveAffectedByKey) {

        Set<String> reasons = new LinkedHashSet<>();
        Set<List<String>> paths = new LinkedHashSet<>();
        double directStrength = 0.0;
        int minDistance = Integer.MAX_VALUE;
        Set<String> matchedSymbols = new TreeSet<>();

        String normalizedTestFile = test.getFilePath().replace('\\', '/');
        if (changedFiles.contains(normalizedTestFile) || changedInputs.contains(test.getClassName())) {
            directStrength = 1.0;
            minDistance = 0;
            matchedSymbols.add(normalizedTestFile);
            reasons.add("Test file or class was directly modified");
            paths.add(List.of("file:" + normalizedTestFile));
        }

        // Direct symbol mappings from TestDiscoveryService
        for (TestSymbolMappingEntity mapping : test.getSymbolMappings()) {
            boolean matchesSeed = seedKeys.contains(mapping.getSymbolKey())
                    || changedInputs.contains(mapping.getSymbolQualifiedName());
            if (matchesSeed) {
                directStrength = 1.0;
                minDistance = Math.min(minDistance, 1);
                matchedSymbols.add(mapping.getSymbolQualifiedName());
                reasons.add("Directly references changed symbol " + mapping.getSymbolQualifiedName());
                paths.add(List.of(mapping.getSymbolKey(), "test:" + test.getClassName()));
            }
        }

        if (mode == SelectionMode.TRANSITIVE) {
            String testClassKey = "test:" + test.getClassName();
            String testFileKey = "file:" + normalizedTestFile;

            AffectedSymbol classHit = transitiveAffectedByKey.get(testClassKey);
            if (classHit != null) {
                minDistance = Math.min(minDistance, classHit.depth());
                matchedSymbols.add(classHit.nodeKey());
                reasons.add("Transitively affected via " + classHit.relationshipType() + " at depth " + classHit.depth());
                paths.add(classHit.relationshipPath());
            }

            AffectedSymbol fileHit = transitiveAffectedByKey.get(testFileKey);
            if (fileHit != null) {
                minDistance = Math.min(minDistance, fileHit.depth());
                matchedSymbols.add(fileHit.nodeKey());
                reasons.add("Test file transitively affected via " + fileHit.relationshipType() + " at depth " + fileHit.depth());
                paths.add(fileHit.relationshipPath());
            }

            for (TestSymbolMappingEntity mapping : test.getSymbolMappings()) {
                AffectedSymbol symHit = transitiveAffectedByKey.get(mapping.getSymbolKey());
                if (symHit != null) {
                    minDistance = Math.min(minDistance, symHit.depth() + 1);
                    matchedSymbols.add(mapping.getSymbolQualifiedName());
                    reasons.add("Uses transitively affected symbol " + mapping.getSymbolQualifiedName()
                            + " (depth " + (symHit.depth() + 1) + ")");
                    List<String> extendedPath = new ArrayList<>(symHit.relationshipPath());
                    extendedPath.add("test:" + test.getClassName());
                    paths.add(extendedPath);
                }
            }
        }

        boolean isSelected = !reasons.isEmpty();
        return new SelectionMatch(
                isSelected,
                directStrength,
                isSelected ? minDistance : Integer.MAX_VALUE,
                matchedSymbols.size(),
                new ArrayList<>(reasons),
                new ArrayList<>(paths));
    }

    private double scoreTest(
            double directStrength,
            int minDistance,
            int matchedSymbolCount,
            int historicalFailureCount,
            RankingWeights weights) {
        double distanceScore = weights.graphDistanceWeight() / (1.0 + Math.max(0, minDistance));
        double raw = (directStrength * weights.directDependencyWeight())
                + distanceScore
                + (matchedSymbolCount * weights.changedSymbolCountWeight())
                + (historicalFailureCount * weights.historicalFailureWeight());
        return Math.round(raw * 100.0) / 100.0;
    }

    private Set<String> resolveSeedKeys(DependencyGraph graph, Set<String> changedInputs) {
        Set<String> seeds = new TreeSet<>();
        for (GraphNode node : graph.nodes()) {
            if (changedInputs.contains(node.id())
                    || changedInputs.contains(node.qualifiedName())
                    || (node.filePath() != null && changedInputs.contains(node.filePath().replace('\\', '/')))) {
                seeds.add(node.id());
            }
        }
        return seeds;
    }

    private Set<String> normalizePaths(List<String> paths) {
        Set<String> result = new TreeSet<>();
        if (paths != null) {
            for (String p : paths) {
                if (p != null && !p.isBlank()) {
                    result.add(p.trim().replace('\\', '/'));
                }
            }
        }
        return result;
    }

    private RankingWeights resolveWeights(RankingWeights override) {
        if (override == null) {
            return new RankingWeights(
                    defaultWeights.getDirectDependencyWeight(),
                    defaultWeights.getGraphDistanceWeight(),
                    defaultWeights.getChangedSymbolCountWeight(),
                    defaultWeights.getHistoricalFailureWeight());
        }
        return new RankingWeights(
                override.directDependencyWeight(),
                override.graphDistanceWeight(),
                override.changedSymbolCountWeight(),
                override.historicalFailureWeight());
    }

    private record SelectionMatch(
            boolean selected,
            double directStrength,
            int minDistance,
            int matchedSymbolCount,
            List<String> reasons,
            List<List<String>> dependencyPaths) {
    }

    public record RankingWeights(
            double directDependencyWeight,
            double graphDistanceWeight,
            double changedSymbolCountWeight,
            double historicalFailureWeight) {
    }

    public record TestSelectionQuery(
            List<String> changedFiles,
            List<String> changedSymbols,
            SelectionMode mode,
            RankingWeights weights,
            Integer maxDepth) {
    }

    public record TestSelectionResult(
            Long repositoryId,
            SelectionMode mode,
            int totalDiscoveredTests,
            int selectedCount,
            int excludedCount,
            RankingWeights weightsUsed,
            List<SelectedTest> selectedTests,
            List<ExcludedTest> excludedTests) {
    }

    public record SelectedTest(
            Long testId,
            String className,
            String methodName,
            String filePath,
            TestFramework framework,
            double score,
            int graphDistance,
            int matchedChangedSymbolCount,
            int historicalFailureCount,
            List<String> reasons,
            List<List<String>> dependencyPaths) {
    }

    public record ExcludedTest(
            Long testId,
            String className,
            String methodName,
            String filePath,
            String reason) {
    }
}
