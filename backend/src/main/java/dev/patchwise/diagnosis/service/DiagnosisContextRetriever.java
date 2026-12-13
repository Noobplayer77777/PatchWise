package dev.patchwise.diagnosis.service;

import dev.patchwise.diagnosis.service.StackTraceParser.ParsedStackTrace;
import dev.patchwise.diagnosis.service.StackTraceParser.StackFrame;
import dev.patchwise.graph.model.AffectedSymbol;
import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.model.TraversalDirection;
import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.graph.service.GraphTraversalService;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.SourceFileEntity;
import dev.patchwise.ingestion.persistence.SourceFileJpaRepository;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import dev.patchwise.tests.persistence.TestRunRecordEntity;
import dev.patchwise.tests.persistence.TestRunRecordJpaRepository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * Retrieves bounded, evidence-backed source and history fragments for failure diagnosis.
 */
@Service
public class DiagnosisContextRetriever {

    public static final int DEFAULT_MAX_FRAGMENTS = 8;
    public static final int DEFAULT_MAX_CHARS_PER_FRAGMENT = 1200;
    public static final int DEFAULT_MAX_TOTAL_CHARS = 6000;
    private static final int LINE_WINDOW = 12;

    private final SourceFileJpaRepository sourceFileJpaRepository;
    private final TestCaseJpaRepository testCaseJpaRepository;
    private final TestRunRecordJpaRepository testRunRecordJpaRepository;
    private final DependencyGraphService graphService;
    private final GraphTraversalService traversalService;
    private final SecretRedactor redactor;

    public DiagnosisContextRetriever(
            SourceFileJpaRepository sourceFileJpaRepository,
            TestCaseJpaRepository testCaseJpaRepository,
            TestRunRecordJpaRepository testRunRecordJpaRepository,
            DependencyGraphService graphService,
            GraphTraversalService traversalService,
            SecretRedactor redactor) {
        this.sourceFileJpaRepository = sourceFileJpaRepository;
        this.testCaseJpaRepository = testCaseJpaRepository;
        this.testRunRecordJpaRepository = testRunRecordJpaRepository;
        this.graphService = graphService;
        this.traversalService = traversalService;
        this.redactor = redactor;
    }

    public List<EvidenceFragment> retrieve(
            RepositoryEntity repository,
            String failedTestName,
            ParsedStackTrace parsedStackTrace,
            List<String> changedFiles,
            List<String> changedSymbols,
            ContextBudget budget) {

        ContextBudget effectiveBudget = budget != null
                ? budget
                : new ContextBudget(DEFAULT_MAX_FRAGMENTS, DEFAULT_MAX_CHARS_PER_FRAGMENT, DEFAULT_MAX_TOTAL_CHARS);

        List<SourceFileEntity> repoFiles = sourceFileJpaRepository
                .findByRepositoryIdOrderByRelativePathAsc(repository.getId());
        Path repoRoot = Path.of(repository.getRootPath());

        List<EvidenceCandidate> candidates = new ArrayList<>();
        Set<String> seenLocations = new LinkedHashSet<>();

        // 1. Resolved stack-trace locations (highest priority)
        for (StackFrame frame : parsedStackTrace.frames()) {
            if (frame.resolved() && frame.resolvedFilePath() != null && frame.lineNumber() != null) {
                int start = Math.max(1, frame.lineNumber() - LINE_WINDOW);
                int end = frame.lineNumber() + LINE_WINDOW;
                addFileWindowCandidate(
                        candidates, seenLocations, repoRoot,
                        "STACK_FRAME", frame.resolvedFilePath(), start, end);
            }
        }

        // 2. Failed test source
        if (failedTestName != null && !failedTestName.isBlank()) {
            String testClass = failedTestName.contains("#")
                    ? failedTestName.substring(0, failedTestName.indexOf('#'))
                    : failedTestName;
            String testMethod = failedTestName.contains("#")
                    ? failedTestName.substring(failedTestName.indexOf('#') + 1)
                    : null;

            List<TestCaseEntity> tests = testCaseJpaRepository
                    .findByRepositoryIdOrderByClassNameAscMethodNameAsc(repository.getId());
            for (TestCaseEntity tc : tests) {
                if (tc.getClassName().equals(testClass)
                        && (testMethod == null || tc.getMethodName().equals(testMethod))) {
                    int start = tc.getStartLine() != null ? tc.getStartLine() : 1;
                    int end = tc.getEndLine() != null ? tc.getEndLine() : start + 30;
                    addFileWindowCandidate(
                            candidates, seenLocations, repoRoot,
                            "FAILED_TEST_SOURCE", tc.getFilePath(), start, end);
                    break;
                }
            }
        }

        // 3. Changed files / symbols
        if (changedFiles != null) {
            for (String changedFile : changedFiles) {
                if (changedFile != null && !changedFile.isBlank()) {
                    addFileWindowCandidate(
                            candidates, seenLocations, repoRoot,
                            "CHANGED_SYMBOL", changedFile.trim().replace('\\', '/'), 1, 60);
                }
            }
        }

        // 4. Dependency-graph 1-hop forward neighbors of failed test / changed symbols
        DependencyGraph graph = graphService.getGraph(repository.getId());
        Set<String> seedKeys = new LinkedHashSet<>();
        for (GraphNode node : graph.nodes()) {
            if (failedTestName != null && (node.qualifiedName().equals(failedTestName)
                    || (failedTestName.contains("#")
                    && node.qualifiedName().startsWith(failedTestName.substring(0, failedTestName.indexOf('#')))))) {
                seedKeys.add(node.id());
            }
            if (changedSymbols != null && changedSymbols.contains(node.qualifiedName())) {
                seedKeys.add(node.id());
            }
        }
        if (!seedKeys.isEmpty()) {
            List<AffectedSymbol> neighbors = traversalService.traverse(
                    graph.nodes(), graph.edges(), seedKeys,
                    TraversalDirection.FORWARD, TraversalAlgorithm.BFS, 2);
            for (AffectedSymbol neighbor : neighbors) {
                if (neighbor.filePath() != null && neighbor.location() != null) {
                    addFileWindowCandidate(
                            candidates, seenLocations, repoRoot,
                            "GRAPH_NEIGHBOR", neighbor.filePath(),
                            neighbor.location().startLine(), neighbor.location().endLine());
                }
            }
        }

        // 5. Recent test history
        List<TestRunRecordEntity> recentRuns = testRunRecordJpaRepository
                .findByRepositoryIdOrderByExecutedAtDesc(repository.getId());
        if (!recentRuns.isEmpty()) {
            StringBuilder history = new StringBuilder();
            int limit = Math.min(5, recentRuns.size());
            for (int i = 0; i < limit; i++) {
                TestRunRecordEntity run = recentRuns.get(i);
                history.append("Run #").append(run.getId())
                        .append(" mode=").append(run.getSelectionMode())
                        .append(" passed=").append(run.getPassedTests())
                        .append(" failed=").append(run.getFailedTests())
                        .append(" durationMs=").append(run.getDurationMs())
                        .append('\n');
            }
            candidates.add(new EvidenceCandidate("TEST_HISTORY", null, null, null, history.toString().trim()));
        }

        // Enforce strict size limits
        List<EvidenceFragment> fragments = new ArrayList<>();
        int totalChars = 0;
        int index = 1;

        for (EvidenceCandidate candidate : candidates) {
            if (fragments.size() >= effectiveBudget.maxFragments() || totalChars >= effectiveBudget.maxTotalChars()) {
                break;
            }
            String redacted = redactor.redact(candidate.content());
            int remainingTotal = effectiveBudget.maxTotalChars() - totalChars;
            int allowed = Math.min(effectiveBudget.maxCharsPerFragment(), remainingTotal);
            String suffix = "\n...[TRUNCATED]";
            boolean truncated = redacted.length() > allowed;
            String finalContent = truncated
                    ? redacted.substring(0, Math.max(0, allowed - suffix.length())) + suffix
                    : redacted;

            fragments.add(new EvidenceFragment(
                    "EV-" + index++,
                    candidate.sourceKind(),
                    candidate.filePath(),
                    candidate.startLine(),
                    candidate.endLine(),
                    finalContent,
                    truncated));
            totalChars += finalContent.length();
        }

        return fragments;
    }

    private void addFileWindowCandidate(
            List<EvidenceCandidate> candidates,
            Set<String> seenLocations,
            Path repoRoot,
            String sourceKind,
            String relativePath,
            int requestedStart,
            int requestedEnd) {
        String normalizedPath = relativePath.replace('\\', '/');
        String dedupKey = normalizedPath + ":" + requestedStart + "-" + requestedEnd;
        if (!seenLocations.add(dedupKey)) {
            return;
        }
        Path diskFile = repoRoot.resolve(normalizedPath).normalize();
        if (!diskFile.startsWith(repoRoot.normalize()) || !Files.isRegularFile(diskFile)) {
            return;
        }
        try {
            List<String> lines = Files.readAllLines(diskFile, StandardCharsets.UTF_8);
            if (lines.isEmpty()) {
                return;
            }
            int start = Math.max(1, requestedStart);
            int end = Math.min(lines.size(), Math.max(start, requestedEnd));
            StringBuilder snippet = new StringBuilder();
            for (int i = start; i <= end; i++) {
                snippet.append(i).append(": ").append(lines.get(i - 1)).append('\n');
            }
            candidates.add(new EvidenceCandidate(
                    sourceKind, normalizedPath, start, end, snippet.toString().trim()));
        } catch (IOException ignored) {
            // Skip unreadable file safely
        }
    }

    private record EvidenceCandidate(
            String sourceKind,
            String filePath,
            Integer startLine,
            Integer endLine,
            String content) {
    }

    public record ContextBudget(
            int maxFragments,
            int maxCharsPerFragment,
            int maxTotalChars) {
    }

    public record EvidenceFragment(
            String evidenceId,
            String sourceKind,
            String filePath,
            Integer startLine,
            Integer endLine,
            String content,
            boolean truncated) {
    }
}
