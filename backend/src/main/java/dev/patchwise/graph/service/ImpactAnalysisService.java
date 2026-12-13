package dev.patchwise.graph.service;

import dev.patchwise.graph.model.AffectedSymbol;
import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.model.TraversalDirection;
import dev.patchwise.graph.service.ChangeDetectionService.ChangeSet;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.risk.service.ChangeRiskScoringService;
import dev.patchwise.risk.service.ChangeRiskScoringService.ChangeRiskScore;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes downstream or upstream change impact for explicit symbols, snapshot diffs, or Git revisions.
 */
@Service
public class ImpactAnalysisService {

    private static final int DEFAULT_MAX_DEPTH = 10;

    private final RepositoryJpaRepository repositoryJpaRepository;
    private final DependencyGraphService graphService;
    private final GraphTraversalService traversalService;
    private final ChangeDetectionService changeDetectionService;
    private final ChangeRiskScoringService riskScoringService;

    public ImpactAnalysisService(
            RepositoryJpaRepository repositoryJpaRepository,
            DependencyGraphService graphService,
            GraphTraversalService traversalService,
            ChangeDetectionService changeDetectionService,
            ChangeRiskScoringService riskScoringService) {
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.graphService = graphService;
        this.traversalService = traversalService;
        this.changeDetectionService = changeDetectionService;
        this.riskScoringService = riskScoringService;
    }

    @Transactional(readOnly = true)
    public ImpactReport analyzeImpact(Long repositoryId, ImpactQuery query) throws IOException {
        RepositoryEntity repository = repositoryJpaRepository.findById(repositoryId)
                .orElseThrow(() -> new RepositoryNotFoundException(repositoryId));

        DependencyGraph graph = graphService.getGraph(repositoryId);

        ChangeSet changeSet = resolveChangeSet(repository, query);
        Set<String> seedKeys = resolveSeedKeys(graph, query.changedSymbols(), changeSet);

        TraversalAlgorithm algorithm = query.algorithm() != null ? query.algorithm() : TraversalAlgorithm.BFS;
        TraversalDirection direction = query.direction() != null ? query.direction() : TraversalDirection.REVERSE;
        int maxDepth = query.maxDepth() != null && query.maxDepth() > 0 ? query.maxDepth() : DEFAULT_MAX_DEPTH;

        List<AffectedSymbol> affectedSymbols = traversalService.traverse(
                graph.nodes(),
                graph.edges(),
                seedKeys,
                direction,
                algorithm,
                maxDepth);

        Set<String> affectedFiles = new TreeSet<>();
        if (changeSet != null) {
            affectedFiles.addAll(changeSet.addedFiles());
            affectedFiles.addAll(changeSet.removedFiles());
            affectedFiles.addAll(changeSet.modifiedFiles());
        }
        for (GraphNode node : graph.nodes()) {
            if (seedKeys.contains(node.id()) && node.filePath() != null) {
                affectedFiles.add(node.filePath());
            }
        }
        for (AffectedSymbol symbol : affectedSymbols) {
            if (symbol.filePath() != null) {
                affectedFiles.add(symbol.filePath());
            }
        }

        RiskIndicators risk = computeRisk(affectedSymbols, affectedFiles, graph.cycles());
        int changedFilesCount = changeSet != null
                ? changeSet.addedFiles().size() + changeSet.removedFiles().size() + changeSet.modifiedFiles().size()
                : Math.max(1, seedKeys.size());
        int changedMethodsCount = changeSet != null ? changeSet.changedMethods().size() : 0;
        ChangeRiskScore riskScore = riskScoringService.score(
                repositoryId,
                changedFilesCount,
                changedMethodsCount,
                affectedSymbols,
                affectedFiles,
                new ArrayList<>(seedKeys),
                null);

        return new ImpactReport(
                repositoryId,
                algorithm,
                direction,
                new ArrayList<>(seedKeys),
                changeSet,
                new ArrayList<>(affectedFiles),
                affectedSymbols,
                risk,
                riskScore);
    }

    private ChangeSet resolveChangeSet(RepositoryEntity repository, ImpactQuery query) throws IOException {
        if (query.basePath() != null && !query.basePath().isBlank()
                && query.targetPath() != null && !query.targetPath().isBlank()) {
            return changeDetectionService.detectSnapshotChanges(
                    Path.of(query.basePath().trim()),
                    Path.of(query.targetPath().trim()));
        }
        if (query.baseRevision() != null && !query.baseRevision().isBlank()
                && query.targetRevision() != null && !query.targetRevision().isBlank()) {
            return changeDetectionService.detectGitChanges(
                    Path.of(repository.getRootPath()),
                    query.baseRevision().trim(),
                    query.targetRevision().trim());
        }
        return null;
    }

    private Set<String> resolveSeedKeys(
            DependencyGraph graph,
            List<String> explicitSymbols,
            ChangeSet changeSet) {
        Set<String> candidates = new TreeSet<>();
        if (explicitSymbols != null) {
            for (String s : explicitSymbols) {
                if (s != null && !s.isBlank()) {
                    candidates.add(s.trim());
                }
            }
        }
        if (changeSet != null) {
            candidates.addAll(changeSet.modifiedFiles());
            candidates.addAll(changeSet.removedFiles());
            candidates.addAll(changeSet.addedFiles());
            candidates.addAll(changeSet.changedClasses());
            candidates.addAll(changeSet.changedMethods());
        }

        Set<String> seedKeys = new TreeSet<>();
        for (GraphNode node : graph.nodes()) {
            if (candidates.contains(node.id())
                    || candidates.contains(node.qualifiedName())
                    || (node.filePath() != null && candidates.contains(node.filePath()))) {
                seedKeys.add(node.id());
            }
        }
        return seedKeys;
    }

    private RiskIndicators computeRisk(
            List<AffectedSymbol> affectedSymbols,
            Set<String> affectedFiles,
            List<List<String>> cycles) {
        int maxDepth = 0;
        int affectedTests = 0;
        Set<String> affectedKeys = new HashSet<>();
        for (AffectedSymbol symbol : affectedSymbols) {
            maxDepth = Math.max(maxDepth, symbol.depth());
            if (symbol.kind() == NodeKind.TEST) {
                affectedTests++;
            }
            affectedKeys.add(symbol.nodeKey());
        }

        boolean hasCyclesInImpact = false;
        for (List<String> cycle : cycles) {
            for (String nodeKey : cycle) {
                if (affectedKeys.contains(nodeKey)) {
                    hasCyclesInImpact = true;
                    break;
                }
            }
            if (hasCyclesInImpact) {
                break;
            }
        }

        String riskLevel;
        if (affectedSymbols.size() >= 10 || hasCyclesInImpact || maxDepth >= 4) {
            riskLevel = "HIGH";
        } else if (affectedSymbols.size() >= 3) {
            riskLevel = "MEDIUM";
        } else {
            riskLevel = "LOW";
        }

        return new RiskIndicators(
                affectedSymbols.size(),
                affectedFiles.size(),
                affectedTests,
                maxDepth,
                hasCyclesInImpact,
                riskLevel);
    }

    public record ImpactQuery(
            List<String> changedSymbols,
            String basePath,
            String targetPath,
            String baseRevision,
            String targetRevision,
            TraversalAlgorithm algorithm,
            TraversalDirection direction,
            Integer maxDepth) {
    }

    public record ImpactReport(
            Long repositoryId,
            TraversalAlgorithm algorithm,
            TraversalDirection direction,
            List<String> seedSymbols,
            ChangeSet changeSet,
            List<String> affectedFiles,
            List<AffectedSymbol> affectedSymbols,
            RiskIndicators riskIndicators,
            ChangeRiskScore riskScore) {
    }

    public record RiskIndicators(
            int affectedSymbolCount,
            int affectedFileCount,
            int affectedTestCount,
            int maxDepthReached,
            boolean hasCyclesInImpact,
            String riskLevel) {
    }
}
