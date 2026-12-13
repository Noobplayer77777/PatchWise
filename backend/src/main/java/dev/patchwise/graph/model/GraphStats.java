package dev.patchwise.graph.model;

import java.util.Map;

public record GraphStats(
        int nodeCount,
        int edgeCount,
        int cycleCount,
        Map<NodeKind, Integer> nodesByKind,
        Map<EdgeRelationship, Integer> edgesByRelationship) {
}
