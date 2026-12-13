package dev.patchwise.graph.model;

public record GraphEdge(
        String source,
        String target,
        EdgeRelationship relationship,
        Integer startLine) {
}
