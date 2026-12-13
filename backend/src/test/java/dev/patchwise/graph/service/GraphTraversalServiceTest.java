package dev.patchwise.graph.service;

import static org.assertj.core.api.Assertions.assertThat;

import dev.patchwise.graph.model.AffectedSymbol;
import dev.patchwise.graph.model.EdgeRelationship;
import dev.patchwise.graph.model.GraphEdge;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.model.TraversalDirection;
import java.util.List;
import org.junit.jupiter.api.Test;

class GraphTraversalServiceTest {

    private final GraphTraversalService traversalService = new GraphTraversalService();

    @Test
    void detectsCyclesAndTraversesForwardAndReverseDeterministically() {
        List<GraphNode> nodes = List.of(
                new GraphNode("type:A", NodeKind.TYPE, "A", "pkg.A", "A.java", null),
                new GraphNode("type:B", NodeKind.TYPE, "B", "pkg.B", "B.java", null),
                new GraphNode("type:C", NodeKind.TYPE, "C", "pkg.C", "C.java", null),
                new GraphNode("type:Unrelated", NodeKind.TYPE, "Unrelated", "pkg.Unrelated", "U.java", null),
                new GraphNode("test:ATest", NodeKind.TEST, "ATest", "pkg.ATest", "ATest.java", null));

        List<GraphEdge> edges = List.of(
                new GraphEdge("type:B", "type:A", EdgeRelationship.REFERENCES_TYPE, 10),
                new GraphEdge("type:C", "type:B", EdgeRelationship.CALLS, 20),
                new GraphEdge("type:A", "type:B", EdgeRelationship.REFERENCES_TYPE, 5), // cycle A <-> B
                new GraphEdge("test:ATest", "type:C", EdgeRelationship.CALLS, 15));

        List<List<String>> cycles = traversalService.detectCycles(nodes, edges);
        assertThat(cycles).containsExactly(List.of("type:A", "type:B", "type:A"));

        List<AffectedSymbol> reverseBfs = traversalService.traverse(
                nodes, edges, List.of("type:A"), TraversalDirection.REVERSE, TraversalAlgorithm.BFS, 10);
        assertThat(reverseBfs).extracting(AffectedSymbol::nodeKey)
                .containsExactly("type:B", "type:C", "test:ATest");
        assertThat(reverseBfs).extracting(AffectedSymbol::depth)
                .containsExactly(1, 2, 3);

        List<AffectedSymbol> reverseDfs = traversalService.traverse(
                nodes, edges, List.of("type:A"), TraversalDirection.REVERSE, TraversalAlgorithm.DFS, 10);
        assertThat(reverseDfs).isEqualTo(reverseBfs);

        List<AffectedSymbol> forwardBfs = traversalService.traverse(
                nodes, edges, List.of("test:ATest"), TraversalDirection.FORWARD, TraversalAlgorithm.BFS, 10);
        assertThat(forwardBfs).extracting(AffectedSymbol::nodeKey)
                .contains("type:C", "type:B", "type:A")
                .doesNotContain("type:Unrelated");
    }
}
