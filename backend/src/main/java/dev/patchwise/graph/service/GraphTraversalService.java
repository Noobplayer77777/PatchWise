package dev.patchwise.graph.service;

import dev.patchwise.graph.model.AffectedSymbol;
import dev.patchwise.graph.model.EdgeRelationship;
import dev.patchwise.graph.model.GraphEdge;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.model.TraversalDirection;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * Deterministic graph traversal (BFS/DFS forward & reverse) and cycle detection algorithms.
 */
@Service
public class GraphTraversalService {

    private static final Set<EdgeRelationship> DEPENDENCY_RELATIONSHIPS = EnumSet.of(
            EdgeRelationship.IMPORTS,
            EdgeRelationship.EXTENDS,
            EdgeRelationship.IMPLEMENTS,
            EdgeRelationship.REFERENCES_TYPE,
            EdgeRelationship.CALLS);

    public List<AffectedSymbol> traverse(
            List<GraphNode> nodes,
            List<GraphEdge> edges,
            Collection<String> seedKeys,
            TraversalDirection direction,
            TraversalAlgorithm algorithm,
            int maxDepth) {

        Map<String, GraphNode> nodeMap = new TreeMap<>();
        for (GraphNode node : nodes) {
            nodeMap.put(node.id(), node);
        }

        Map<String, List<TraversalStep>> adjacency = buildAdjacency(nodeMap, edges, direction);

        Set<String> validSeeds = new TreeSet<>();
        for (String seed : seedKeys) {
            if (nodeMap.containsKey(seed)) {
                validSeeds.add(seed);
            }
        }
        if (validSeeds.isEmpty()) {
            return List.of();
        }

        Map<String, VisitedState> visited = new LinkedHashMap<>();
        for (String seed : validSeeds) {
            visited.put(seed, new VisitedState(0, null, List.of(seed)));
        }

        if (algorithm == TraversalAlgorithm.BFS) {
            runBfs(validSeeds, adjacency, visited, maxDepth);
        } else {
            runDfs(validSeeds, adjacency, visited, maxDepth);
        }

        List<AffectedSymbol> results = new ArrayList<>();
        for (Map.Entry<String, VisitedState> entry : visited.entrySet()) {
            String key = entry.getKey();
            VisitedState state = entry.getValue();
            if (state.depth() == 0) {
                continue;
            }
            GraphNode node = nodeMap.get(key);
            if (node == null) {
                continue;
            }
            results.add(new AffectedSymbol(
                    node.id(),
                    node.kind(),
                    node.label(),
                    node.filePath(),
                    state.depth(),
                    state.relationship(),
                    state.path(),
                    node.location()));
        }

        results.sort(Comparator
                .comparingInt(AffectedSymbol::depth)
                .thenComparing(a -> a.relationshipType() != null ? a.relationshipType().name() : "")
                .thenComparing(AffectedSymbol::nodeKey));
        return results;
    }

    public List<List<String>> detectCycles(List<GraphNode> nodes, List<GraphEdge> edges) {
        Map<String, Set<String>> adj = new TreeMap<>();
        for (GraphNode node : nodes) {
            adj.put(node.id(), new TreeSet<>());
        }
        for (GraphEdge edge : edges) {
            if (DEPENDENCY_RELATIONSHIPS.contains(edge.relationship())) {
                adj.computeIfAbsent(edge.source(), k -> new TreeSet<>()).add(edge.target());
            }
        }

        Map<String, Integer> state = new HashMap<>(); // 0 = unvisited, 1 = visiting, 2 = visited
        List<String> stack = new ArrayList<>();
        Set<String> seenCanonical = new TreeSet<>();
        List<List<String>> cycles = new ArrayList<>();

        for (String start : adj.keySet()) {
            if (state.getOrDefault(start, 0) == 0) {
                dfsCycles(start, adj, state, stack, seenCanonical, cycles);
            }
        }

        cycles.sort(Comparator.comparing(c -> String.join("->", c)));
        return cycles;
    }

    private void dfsCycles(
            String current,
            Map<String, Set<String>> adj,
            Map<String, Integer> state,
            List<String> stack,
            Set<String> seenCanonical,
            List<List<String>> cycles) {
        state.put(current, 1);
        stack.add(current);

        for (String next : adj.getOrDefault(current, Set.of())) {
            int nextState = state.getOrDefault(next, 0);
            if (nextState == 0) {
                dfsCycles(next, adj, state, stack, seenCanonical, cycles);
            } else if (nextState == 1) {
                int idx = stack.indexOf(next);
                if (idx >= 0) {
                    List<String> rawCycle = new ArrayList<>(stack.subList(idx, stack.size()));
                    List<String> canonical = canonicalizeCycle(rawCycle);
                    String key = String.join("->", canonical);
                    if (seenCanonical.add(key)) {
                        cycles.add(canonical);
                    }
                }
            }
        }

        stack.remove(stack.size() - 1);
        state.put(current, 2);
    }

    private List<String> canonicalizeCycle(List<String> rawCycle) {
        if (rawCycle.isEmpty()) {
            return List.of();
        }
        int minIdx = 0;
        for (int i = 1; i < rawCycle.size(); i++) {
            if (rawCycle.get(i).compareTo(rawCycle.get(minIdx)) < 0) {
                minIdx = i;
            }
        }
        List<String> rotated = new ArrayList<>(rawCycle.size() + 1);
        for (int i = 0; i < rawCycle.size(); i++) {
            rotated.add(rawCycle.get((minIdx + i) % rawCycle.size()));
        }
        rotated.add(rotated.get(0));
        return rotated;
    }

    private Map<String, List<TraversalStep>> buildAdjacency(
            Map<String, GraphNode> nodeMap,
            List<GraphEdge> edges,
            TraversalDirection direction) {
        Map<String, List<TraversalStep>> adj = new HashMap<>();

        for (GraphEdge edge : edges) {
            if (direction == TraversalDirection.FORWARD) {
                adj.computeIfAbsent(edge.source(), k -> new ArrayList<>())
                        .add(new TraversalStep(edge.target(), edge.relationship()));
            } else {
                // Reverse traversal: follow incoming dependency edges, plus upward CONTAINS (never into REPOSITORY)
                if (edge.relationship() == EdgeRelationship.CONTAINS) {
                    GraphNode parent = nodeMap.get(edge.source());
                    if (parent != null && parent.kind() != NodeKind.REPOSITORY) {
                        adj.computeIfAbsent(edge.target(), k -> new ArrayList<>())
                                .add(new TraversalStep(edge.source(), EdgeRelationship.CONTAINS));
                    }
                } else {
                    adj.computeIfAbsent(edge.target(), k -> new ArrayList<>())
                            .add(new TraversalStep(edge.source(), edge.relationship()));
                }
            }
        }

        for (List<TraversalStep> steps : adj.values()) {
            steps.sort(Comparator
                    .comparing(TraversalStep::nextKey)
                    .thenComparing(s -> s.relationship().name()));
        }
        return adj;
    }

    private void runBfs(
            Set<String> seeds,
            Map<String, List<TraversalStep>> adj,
            Map<String, VisitedState> visited,
            int maxDepth) {
        Deque<String> queue = new ArrayDeque<>(seeds);
        while (!queue.isEmpty()) {
            String current = queue.poll();
            VisitedState currentState = visited.get(current);
            if (currentState.depth() >= maxDepth) {
                continue;
            }

            for (TraversalStep step : adj.getOrDefault(current, List.of())) {
                if (!visited.containsKey(step.nextKey())) {
                    List<String> nextPath = new ArrayList<>(currentState.path());
                    nextPath.add(step.nextKey());
                    visited.put(step.nextKey(), new VisitedState(
                            currentState.depth() + 1,
                            step.relationship(),
                            nextPath));
                    queue.add(step.nextKey());
                }
            }
        }
    }

    private void runDfs(
            Set<String> seeds,
            Map<String, List<TraversalStep>> adj,
            Map<String, VisitedState> visited,
            int maxDepth) {
        Set<String> activePath = new HashSet<>(seeds);
        for (String seed : seeds) {
            dfsVisit(seed, adj, visited, activePath, maxDepth);
        }
    }

    private void dfsVisit(
            String current,
            Map<String, List<TraversalStep>> adj,
            Map<String, VisitedState> visited,
            Set<String> activePath,
            int maxDepth) {
        VisitedState currentState = visited.get(current);
        if (currentState.depth() >= maxDepth) {
            return;
        }

        for (TraversalStep step : adj.getOrDefault(current, List.of())) {
            String next = step.nextKey();
            int nextDepth = currentState.depth() + 1;
            VisitedState existing = visited.get(next);
            if (existing == null || nextDepth < existing.depth()) {
                List<String> nextPath = new ArrayList<>(currentState.path());
                nextPath.add(next);
                visited.put(next, new VisitedState(nextDepth, step.relationship(), nextPath));
                if (activePath.add(next)) {
                    dfsVisit(next, adj, visited, activePath, maxDepth);
                    activePath.remove(next);
                }
            }
        }
    }

    private record TraversalStep(String nextKey, EdgeRelationship relationship) {
    }

    private record VisitedState(int depth, EdgeRelationship relationship, List<String> path) {
    }
}
