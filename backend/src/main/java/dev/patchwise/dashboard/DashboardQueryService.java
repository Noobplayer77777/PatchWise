package dev.patchwise.dashboard;

import dev.patchwise.diagnosis.persistence.DiagnosisEntity;
import dev.patchwise.diagnosis.persistence.DiagnosisJpaRepository;
import dev.patchwise.diagnosis.persistence.FailureRecordEntity;
import dev.patchwise.diagnosis.persistence.FailureRecordJpaRepository;
import dev.patchwise.diagnosis.persistence.ProviderRunEntity;
import dev.patchwise.diagnosis.persistence.ProviderRunJpaRepository;
import dev.patchwise.diagnosis.service.FailureDiagnosisService;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.DiagnosisReport;
import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.EdgeRelationship;
import dev.patchwise.graph.model.GraphEdge;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.patch.model.PatchVerdict;
import dev.patchwise.patch.persistence.PatchProposalEntity;
import dev.patchwise.patch.persistence.PatchProposalJpaRepository;
import dev.patchwise.patch.persistence.PatchVerificationEntity;
import dev.patchwise.patch.persistence.PatchVerificationJpaRepository;
import dev.patchwise.patch.service.PatchProposalService;
import dev.patchwise.patch.service.PatchProposalService.PatchProposalView;
import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.model.TestFramework;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import dev.patchwise.tests.persistence.TestRunRecordEntity;
import dev.patchwise.tests.persistence.TestRunRecordJpaRepository;
import dev.patchwise.tests.persistence.TestSymbolMappingEntity;
import dev.patchwise.tests.service.TestDiscoveryService.TestCaseView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Provides paginated, bounded read-only queries and real-data engineering analytics for the dashboard.
 */
@Service
public class DashboardQueryService {

    private static final int MAX_PAGE_SIZE = 200;

    private final RepositoryJpaRepository repositoryJpaRepository;
    private final TestCaseJpaRepository testCaseJpaRepository;
    private final TestRunRecordJpaRepository testRunRecordJpaRepository;
    private final FailureRecordJpaRepository failureRecordJpaRepository;
    private final DiagnosisJpaRepository diagnosisJpaRepository;
    private final ProviderRunJpaRepository providerRunJpaRepository;
    private final PatchProposalJpaRepository patchProposalJpaRepository;
    private final PatchVerificationJpaRepository patchVerificationJpaRepository;
    private final DependencyGraphService graphService;
    private final FailureDiagnosisService diagnosisService;
    private final PatchProposalService patchProposalService;

    public DashboardQueryService(
            RepositoryJpaRepository repositoryJpaRepository,
            TestCaseJpaRepository testCaseJpaRepository,
            TestRunRecordJpaRepository testRunRecordJpaRepository,
            FailureRecordJpaRepository failureRecordJpaRepository,
            DiagnosisJpaRepository diagnosisJpaRepository,
            ProviderRunJpaRepository providerRunJpaRepository,
            PatchProposalJpaRepository patchProposalJpaRepository,
            PatchVerificationJpaRepository patchVerificationJpaRepository,
            DependencyGraphService graphService,
            FailureDiagnosisService diagnosisService,
            PatchProposalService patchProposalService) {
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.testCaseJpaRepository = testCaseJpaRepository;
        this.testRunRecordJpaRepository = testRunRecordJpaRepository;
        this.failureRecordJpaRepository = failureRecordJpaRepository;
        this.diagnosisJpaRepository = diagnosisJpaRepository;
        this.providerRunJpaRepository = providerRunJpaRepository;
        this.patchProposalJpaRepository = patchProposalJpaRepository;
        this.patchVerificationJpaRepository = patchVerificationJpaRepository;
        this.graphService = graphService;
        this.diagnosisService = diagnosisService;
        this.patchProposalService = patchProposalService;
    }

    @Transactional(readOnly = true)
    public PageResult<RepositoryListItem> listRepositories(int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = clampSize(size, 20);

        List<RepositoryEntity> all = repositoryJpaRepository.findAll().stream()
                .sorted(Comparator.comparing(RepositoryEntity::getLastIngestedAt).reversed())
                .toList();

        List<RepositoryListItem> items = paginate(all, safePage, safeSize).stream()
                .map(repo -> new RepositoryListItem(
                        repo.getId(),
                        repo.getName(),
                        repo.getRootPath(),
                        repo.getLastIngestedAt(),
                        repo.getTotalFiles(),
                        repo.getTotalTypes(),
                        repo.getTotalMethods(),
                        repo.getTotalImports(),
                        testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repo.getId()).size()))
                .toList();

        return new PageResult<>(items, safePage, safeSize, all.size(), (safePage + 1) * safeSize < all.size());
    }

    @Transactional(readOnly = true)
    public RepositoryOverview getRepositoryOverview(Long repositoryId) {
        RepositoryEntity repo = repositoryJpaRepository.findById(repositoryId)
                .orElseThrow(() -> new RepositoryNotFoundException(repositoryId));
        DependencyGraph graph = graphService.getGraph(repositoryId);
        int testCount = testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repositoryId).size();

        List<RecentRunSummary> recentRuns = testRunRecordJpaRepository
                .findByRepositoryIdOrderByExecutedAtDesc(repositoryId).stream()
                .limit(10)
                .map(r -> new RecentRunSummary(
                        r.getId(), r.getExecutedAt(), r.getSelectionMode(),
                        r.getTotalTests(), r.getPassedTests(), r.getFailedTests(), r.getDurationMs()))
                .toList();

        List<RecentFailureSummary> recentFailures = failureRecordJpaRepository.findAll().stream()
                .filter(f -> f.getRepository().getId().equals(repositoryId))
                .sorted(Comparator.comparing(FailureRecordEntity::getFailedAt).reversed())
                .limit(10)
                .map(f -> new RecentFailureSummary(
                        f.getId(), f.getFailedTestName(), f.getExceptionType(),
                        f.getErrorMessage(), f.getDurationMs(), f.getFailedAt()))
                .toList();

        return new RepositoryOverview(
                repo.getId(),
                repo.getName(),
                repo.getRootPath(),
                repo.getLastIngestedAt(),
                repo.getTotalFiles(),
                repo.getParsedFiles(),
                repo.getFailedFiles(),
                repo.getTotalTypes(),
                repo.getTotalMethods(),
                repo.getTotalFields(),
                repo.getTotalImports(),
                testCount,
                graph.stats().nodeCount(),
                graph.stats().edgeCount(),
                graph.stats().cycleCount(),
                recentRuns,
                recentFailures);
    }

    @Transactional(readOnly = true)
    public GraphPageResponse queryGraph(
            Long repositoryId,
            NodeKind kind,
            EdgeRelationship relationship,
            String search,
            int page,
            int size) {
        DependencyGraph graph = graphService.getGraph(repositoryId);
        int safePage = Math.max(0, page);
        int safeSize = clampSize(size, 100);
        String needle = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";

        List<GraphNode> filteredNodes = graph.nodes().stream()
                .filter(n -> kind == null || n.kind() == kind)
                .filter(n -> needle.isEmpty()
                        || n.label().toLowerCase(Locale.ROOT).contains(needle)
                        || n.qualifiedName().toLowerCase(Locale.ROOT).contains(needle)
                        || (n.filePath() != null && n.filePath().toLowerCase(Locale.ROOT).contains(needle)))
                .toList();

        List<GraphNode> pagedNodes = paginate(filteredNodes, safePage, safeSize);
        Set<String> visibleNodeIds = new HashSet<>();
        for (GraphNode node : pagedNodes) {
            visibleNodeIds.add(node.id());
        }

        List<GraphEdge> filteredEdges = graph.edges().stream()
                .filter(e -> relationship == null || e.relationship() == relationship)
                .filter(e -> visibleNodeIds.contains(e.source()) && visibleNodeIds.contains(e.target()))
                .toList();

        return new GraphPageResponse(
                repositoryId,
                graph.repositoryName(),
                pagedNodes,
                filteredEdges,
                graph.cycles(),
                filteredNodes.size(),
                graph.edges().size(),
                safePage,
                safeSize,
                (safePage + 1) * safeSize < filteredNodes.size());
    }

    @Transactional(readOnly = true)
    public PageResult<TestCaseView> listTests(
            Long repositoryId,
            TestFramework framework,
            String search,
            int page,
            int size) {
        if (!repositoryJpaRepository.existsById(repositoryId)) {
            throw new RepositoryNotFoundException(repositoryId);
        }
        int safePage = Math.max(0, page);
        int safeSize = clampSize(size, 50);
        String needle = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";

        List<TestCaseEntity> filtered = testCaseJpaRepository
                .findByRepositoryIdOrderByClassNameAscMethodNameAsc(repositoryId).stream()
                .filter(t -> framework == null || t.getFramework() == framework)
                .filter(t -> needle.isEmpty()
                        || t.getClassName().toLowerCase(Locale.ROOT).contains(needle)
                        || t.getMethodName().toLowerCase(Locale.ROOT).contains(needle))
                .toList();

        List<TestCaseView> items = paginate(filtered, safePage, safeSize).stream()
                .map(e -> new TestCaseView(
                        e.getId(),
                        e.getClassName(),
                        e.getMethodName(),
                        e.getFilePath(),
                        e.getFramework(),
                        e.getStartLine(),
                        e.getEndLine(),
                        e.getHistoricalFailureCount(),
                        e.getSymbolMappings().stream()
                                .map(TestSymbolMappingEntity::getSymbolQualifiedName)
                                .sorted()
                                .toList()))
                .toList();

        return new PageResult<>(items, safePage, safeSize, filtered.size(), (safePage + 1) * safeSize < filtered.size());
    }

    @Transactional(readOnly = true)
    public PageResult<DiagnosisReport> listDiagnoses(Long repositoryId, int page, int size) {
        if (!repositoryJpaRepository.existsById(repositoryId)) {
            throw new RepositoryNotFoundException(repositoryId);
        }
        int safePage = Math.max(0, page);
        int safeSize = clampSize(size, 20);

        List<DiagnosisEntity> filtered = diagnosisJpaRepository.findAll().stream()
                .filter(d -> d.getFailure().getRepository().getId().equals(repositoryId))
                .sorted(Comparator.comparing(DiagnosisEntity::getCreatedAt).reversed())
                .toList();

        List<DiagnosisReport> items = paginate(filtered, safePage, safeSize).stream()
                .map(d -> diagnosisService.getDiagnosis(d.getId()))
                .toList();

        return new PageResult<>(items, safePage, safeSize, filtered.size(), (safePage + 1) * safeSize < filtered.size());
    }

    @Transactional(readOnly = true)
    public PageResult<PatchProposalView> listPatches(Long repositoryId, int page, int size) {
        if (!repositoryJpaRepository.existsById(repositoryId)) {
            throw new RepositoryNotFoundException(repositoryId);
        }
        int safePage = Math.max(0, page);
        int safeSize = clampSize(size, 20);

        List<PatchProposalEntity> filtered = patchProposalJpaRepository.findAll().stream()
                .filter(p -> p.getDiagnosis().getFailure().getRepository().getId().equals(repositoryId))
                .sorted(Comparator.comparing(PatchProposalEntity::getCreatedAt).reversed())
                .toList();

        List<PatchProposalView> items = paginate(filtered, safePage, safeSize).stream()
                .map(p -> patchProposalService.toView(
                        p, patchVerificationJpaRepository.findByPatchIdOrderByVerifiedAtDesc(p.getId())))
                .toList();

        return new PageResult<>(items, safePage, safeSize, filtered.size(), (safePage + 1) * safeSize < filtered.size());
    }

    @Transactional(readOnly = true)
    public AnalyticsOverview getAnalytics(Long repositoryId) {
        List<TestRunRecordEntity> runs = (repositoryId != null
                ? testRunRecordJpaRepository.findByRepositoryIdOrderByExecutedAtDesc(repositoryId)
                : testRunRecordJpaRepository.findAll()).stream()
                .sorted(Comparator.comparing(TestRunRecordEntity::getExecutedAt))
                .toList();

        List<RecentRunSummary> efficiencySeries = runs.stream()
                .map(r -> new RecentRunSummary(
                        r.getId(), r.getExecutedAt(), r.getSelectionMode(),
                        r.getTotalTests(), r.getPassedTests(), r.getFailedTests(), r.getDurationMs()))
                .toList();

        Map<String, Integer> failuresByModule = new TreeMap<>();
        List<FailureRecordEntity> failures = failureRecordJpaRepository.findAll().stream()
                .filter(f -> repositoryId == null || f.getRepository().getId().equals(repositoryId))
                .toList();
        for (FailureRecordEntity f : failures) {
            String module = extractModule(f.getFailedTestName());
            failuresByModule.merge(module, 1, Integer::sum);
        }
        List<ModuleFailureCount> moduleFailures = failuresByModule.entrySet().stream()
                .map(e -> new ModuleFailureCount(e.getKey(), e.getValue()))
                .toList();

        List<ProviderRunEntity> diagRuns = providerRunJpaRepository.findAll().stream()
                .filter(pr -> repositoryId == null || pr.getFailure().getRepository().getId().equals(repositoryId))
                .filter(pr -> "SUCCESS".equals(pr.getStatus()))
                .toList();
        Double avgDiagLatencyMs = diagRuns.isEmpty()
                ? null
                : diagRuns.stream().mapToLong(ProviderRunEntity::getDurationMs).average().orElse(0.0);

        List<PatchVerificationEntity> verifications = patchVerificationJpaRepository.findAll().stream()
                .filter(v -> repositoryId == null
                        || v.getPatch().getDiagnosis().getFailure().getRepository().getId().equals(repositoryId))
                .toList();
        long verifiedCount = verifications.stream().filter(v -> v.getVerdict() == PatchVerdict.VERIFIED).count();
        Double verificationSuccessRate = verifications.isEmpty()
                ? null
                : Math.round(((double) verifiedCount / verifications.size()) * 10000.0) / 10000.0;

        Map<Long, Integer> failureCountsPerRepo = new HashMap<>();
        for (FailureRecordEntity f : failureRecordJpaRepository.findAll()) {
            failureCountsPerRepo.merge(f.getRepository().getId(), 1, Integer::sum);
        }

        List<RepositoryHealthItem> repoHealth = repositoryJpaRepository.findAll().stream()
                .filter(r -> repositoryId == null || r.getId().equals(repositoryId))
                .sorted(Comparator.comparing(RepositoryEntity::getName))
                .map(r -> new RepositoryHealthItem(
                        r.getId(),
                        r.getName(),
                        r.getTotalFiles(),
                        testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(r.getId()).size(),
                        failureCountsPerRepo.getOrDefault(r.getId(), 0),
                        (int) patchProposalJpaRepository.findAll().stream()
                                .filter(p -> p.getDiagnosis().getFailure().getRepository().getId().equals(r.getId()))
                                .filter(p -> p.getVerificationStatus() == PatchVerdict.VERIFIED)
                                .count()))
                .toList();

        return new AnalyticsOverview(
                efficiencySeries,
                moduleFailures,
                avgDiagLatencyMs,
                diagRuns.size(),
                verificationSuccessRate,
                verifications.size(),
                repoHealth);
    }

    private String extractModule(String failedTestName) {
        if (failedTestName == null || failedTestName.isBlank()) {
            return "unknown";
        }
        String cls = failedTestName.contains("#")
                ? failedTestName.substring(0, failedTestName.indexOf('#'))
                : failedTestName;
        int lastDot = cls.lastIndexOf('.');
        return lastDot > 0 ? cls.substring(0, lastDot) : "default";
    }

    private int clampSize(int requested, int defaultSize) {
        if (requested <= 0) {
            return defaultSize;
        }
        return Math.min(requested, MAX_PAGE_SIZE);
    }

    private <T> List<T> paginate(List<T> items, int page, int size) {
        int from = page * size;
        if (from >= items.size()) {
            return List.of();
        }
        int to = Math.min(items.size(), from + size);
        return items.subList(from, to);
    }

    public record PageResult<T>(
            List<T> items,
            int page,
            int size,
            int totalItems,
            boolean hasMore) {
    }

    public record RepositoryListItem(
            Long id,
            String name,
            String rootPath,
            Instant lastIngestedAt,
            int totalFiles,
            int totalTypes,
            int totalMethods,
            int totalImports,
            int totalTests) {
    }

    public record RepositoryOverview(
            Long id,
            String name,
            String rootPath,
            Instant lastIngestedAt,
            int totalFiles,
            int parsedFiles,
            int failedFiles,
            int totalTypes,
            int totalMethods,
            int totalFields,
            int totalImports,
            int totalTests,
            int graphNodeCount,
            int graphEdgeCount,
            int graphCycleCount,
            List<RecentRunSummary> recentRuns,
            List<RecentFailureSummary> recentFailures) {
    }

    public record RecentRunSummary(
            Long id,
            Instant executedAt,
            SelectionMode mode,
            int totalTests,
            int passedTests,
            int failedTests,
            long durationMs) {
    }

    public record RecentFailureSummary(
            Long id,
            String failedTestName,
            String exceptionType,
            String errorMessage,
            long durationMs,
            Instant failedAt) {
    }

    public record GraphPageResponse(
            Long repositoryId,
            String repositoryName,
            List<GraphNode> nodes,
            List<GraphEdge> edges,
            List<List<String>> cycles,
            int totalMatchingNodes,
            int totalGraphEdges,
            int page,
            int size,
            boolean hasMore) {
    }

    public record ModuleFailureCount(String module, int failureCount) {
    }

    public record RepositoryHealthItem(
            Long repositoryId,
            String name,
            int totalFiles,
            int totalTests,
            int failureCount,
            int verifiedPatchCount) {
    }

    public record AnalyticsOverview(
            List<RecentRunSummary> testSelectionEfficiency,
            List<ModuleFailureCount> failureFrequencyByModule,
            Double averageDiagnosisLatencyMs,
            int completedDiagnosisCount,
            Double patchVerificationSuccessRate,
            int totalVerificationCount,
            List<RepositoryHealthItem> repositoryHealthSummary) {
    }
}
