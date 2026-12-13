package dev.patchwise.graph.model;

import java.util.List;

public record DependencyGraph(
        Long repositoryId,
        String repositoryName,
        List<GraphNode> nodes,
        List<GraphEdge> edges,
        List<List<String>> cycles,
        GraphStats stats) {
}
