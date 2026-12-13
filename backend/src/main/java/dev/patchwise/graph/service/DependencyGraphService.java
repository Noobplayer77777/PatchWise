package dev.patchwise.graph.service;

import dev.patchwise.common.ConcurrentAnalysisGuard;
import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.EdgeRelationship;
import dev.patchwise.graph.model.GraphEdge;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.GraphStats;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.graph.persistence.GraphEdgeEntity;
import dev.patchwise.graph.persistence.GraphEdgeJpaRepository;
import dev.patchwise.graph.persistence.GraphNodeEntity;
import dev.patchwise.graph.persistence.GraphNodeJpaRepository;
import dev.patchwise.graph.service.DependencyGraphBuilder.BuiltGraph;
import dev.patchwise.ingestion.model.SourceLocation;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.persistence.SourceFileEntity;
import dev.patchwise.ingestion.persistence.SourceFileJpaRepository;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Builds, persists, and queries dependency graphs for ingested repositories.
 */
@Service
public class DependencyGraphService {

    private final RepositoryJpaRepository repositoryJpaRepository;
    private final SourceFileJpaRepository sourceFileJpaRepository;
    private final GraphNodeJpaRepository graphNodeJpaRepository;
    private final GraphEdgeJpaRepository graphEdgeJpaRepository;
    private final DependencyGraphBuilder graphBuilder;
    private final GraphTraversalService traversalService;
    private final ConcurrentAnalysisGuard analysisGuard;

    public DependencyGraphService(
            RepositoryJpaRepository repositoryJpaRepository,
            SourceFileJpaRepository sourceFileJpaRepository,
            GraphNodeJpaRepository graphNodeJpaRepository,
            GraphEdgeJpaRepository graphEdgeJpaRepository,
            DependencyGraphBuilder graphBuilder,
            GraphTraversalService traversalService,
            ConcurrentAnalysisGuard analysisGuard) {
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.sourceFileJpaRepository = sourceFileJpaRepository;
        this.graphNodeJpaRepository = graphNodeJpaRepository;
        this.graphEdgeJpaRepository = graphEdgeJpaRepository;
        this.graphBuilder = graphBuilder;
        this.traversalService = traversalService;
        this.analysisGuard = analysisGuard;
    }

    @Transactional
    public DependencyGraph analyzeAndPersist(Long repositoryId) {
        return analysisGuard.runExclusive("analyze:" + repositoryId, () -> doAnalyzeAndPersist(repositoryId));
    }

    private DependencyGraph doAnalyzeAndPersist(Long repositoryId) {
        RepositoryEntity repository = repositoryJpaRepository.findById(repositoryId)
                .orElseThrow(() -> new RepositoryNotFoundException(repositoryId));
        List<SourceFileEntity> files = sourceFileJpaRepository.findByRepositoryIdOrderByRelativePathAsc(repositoryId);

        BuiltGraph built = graphBuilder.build(repository, files);

        graphEdgeJpaRepository.deleteByRepositoryId(repositoryId);
        graphNodeJpaRepository.deleteByRepositoryId(repositoryId);
        graphNodeJpaRepository.flush();

        List<GraphNodeEntity> nodeEntities = built.nodes().stream()
                .map(node -> toNodeEntity(repository, node))
                .toList();
        graphNodeJpaRepository.saveAll(nodeEntities);

        List<GraphEdgeEntity> edgeEntities = built.edges().stream()
                .map(edge -> toEdgeEntity(repository, edge))
                .toList();
        graphEdgeJpaRepository.saveAll(edgeEntities);

        return assembleGraph(repository, built.nodes(), built.edges());
    }

    @Transactional(readOnly = true)
    public DependencyGraph getGraph(Long repositoryId) {
        RepositoryEntity repository = repositoryJpaRepository.findById(repositoryId)
                .orElseThrow(() -> new RepositoryNotFoundException(repositoryId));

        List<GraphNodeEntity> persistedNodes = graphNodeJpaRepository.findByRepositoryIdOrderByNodeKeyAsc(repositoryId);
        if (persistedNodes.isEmpty()) {
            // Deterministically rebuild in-memory if not yet persisted
            List<SourceFileEntity> files = sourceFileJpaRepository.findByRepositoryIdOrderByRelativePathAsc(repositoryId);
            BuiltGraph built = graphBuilder.build(repository, files);
            return assembleGraph(repository, built.nodes(), built.edges());
        }

        List<GraphEdgeEntity> persistedEdges = graphEdgeJpaRepository
                .findByRepositoryIdOrderBySourceKeyAscTargetKeyAscRelationshipAsc(repositoryId);

        List<GraphNode> nodes = persistedNodes.stream()
                .map(this::toGraphNode)
                .toList();
        List<GraphEdge> edges = persistedEdges.stream()
                .map(this::toGraphEdge)
                .toList();

        return assembleGraph(repository, nodes, edges);
    }

    private DependencyGraph assembleGraph(
            RepositoryEntity repository,
            List<GraphNode> nodes,
            List<GraphEdge> edges) {
        List<List<String>> cycles = traversalService.detectCycles(nodes, edges);

        Map<NodeKind, Integer> nodesByKind = new EnumMap<>(NodeKind.class);
        for (GraphNode node : nodes) {
            nodesByKind.merge(node.kind(), 1, Integer::sum);
        }

        Map<EdgeRelationship, Integer> edgesByRel = new EnumMap<>(EdgeRelationship.class);
        for (GraphEdge edge : edges) {
            edgesByRel.merge(edge.relationship(), 1, Integer::sum);
        }

        GraphStats stats = new GraphStats(
                nodes.size(),
                edges.size(),
                cycles.size(),
                nodesByKind,
                edgesByRel);

        return new DependencyGraph(
                repository.getId(),
                repository.getName(),
                nodes,
                edges,
                cycles,
                stats);
    }

    private GraphNodeEntity toNodeEntity(RepositoryEntity repository, GraphNode node) {
        GraphNodeEntity entity = new GraphNodeEntity();
        entity.setRepository(repository);
        entity.setNodeKey(node.id());
        entity.setKind(node.kind());
        entity.setLabel(node.label());
        entity.setQualifiedName(node.qualifiedName());
        entity.setFilePath(node.filePath());
        if (node.location() != null) {
            entity.setStartLine(node.location().startLine());
            entity.setStartColumn(node.location().startColumn());
            entity.setEndLine(node.location().endLine());
            entity.setEndColumn(node.location().endColumn());
        }
        return entity;
    }

    private GraphEdgeEntity toEdgeEntity(RepositoryEntity repository, GraphEdge edge) {
        GraphEdgeEntity entity = new GraphEdgeEntity();
        entity.setRepository(repository);
        entity.setSourceKey(edge.source());
        entity.setTargetKey(edge.target());
        entity.setRelationship(edge.relationship());
        entity.setStartLine(edge.startLine());
        return entity;
    }

    private GraphNode toGraphNode(GraphNodeEntity entity) {
        SourceLocation loc = null;
        if (entity.getStartLine() != null && entity.getStartColumn() != null
                && entity.getEndLine() != null && entity.getEndColumn() != null) {
            loc = new SourceLocation(
                    entity.getStartLine(),
                    entity.getStartColumn(),
                    entity.getEndLine(),
                    entity.getEndColumn());
        }
        return new GraphNode(
                entity.getNodeKey(),
                entity.getKind(),
                entity.getLabel(),
                entity.getQualifiedName(),
                entity.getFilePath(),
                loc);
    }

    private GraphEdge toGraphEdge(GraphEdgeEntity entity) {
        return new GraphEdge(
                entity.getSourceKey(),
                entity.getTargetKey(),
                entity.getRelationship(),
                entity.getStartLine());
    }
}
