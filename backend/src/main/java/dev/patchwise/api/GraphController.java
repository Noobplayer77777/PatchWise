package dev.patchwise.api;

import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.model.TraversalDirection;
import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.graph.service.ImpactAnalysisService;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactQuery;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactReport;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import java.io.IOException;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/repositories/{id}")
@CrossOrigin(origins = "http://localhost:5173")
public class GraphController {

    private final DependencyGraphService graphService;
    private final ImpactAnalysisService impactService;

    public GraphController(
            DependencyGraphService graphService,
            ImpactAnalysisService impactService) {
        this.graphService = graphService;
        this.impactService = impactService;
    }

    @PostMapping("/analyze")
    public DependencyGraph analyze(@PathVariable Long id) {
        try {
            return graphService.analyzeAndPersist(id);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/graph")
    public DependencyGraph getGraph(@PathVariable Long id) {
        try {
            return graphService.getGraph(id);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @PostMapping("/impact")
    public ImpactReport analyzeImpact(
            @PathVariable Long id,
            @RequestBody(required = false) ImpactRequest request) {
        if (request == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Impact request body is required");
        }
        boolean hasSymbols = request.changedSymbols() != null && !request.changedSymbols().isEmpty();
        boolean hasSnapshots = request.basePath() != null && !request.basePath().isBlank()
                && request.targetPath() != null && !request.targetPath().isBlank();
        boolean hasGit = request.baseRevision() != null && !request.baseRevision().isBlank()
                && request.targetRevision() != null && !request.targetRevision().isBlank();
        if (!hasSymbols && !hasSnapshots && !hasGit) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Provide changedSymbols, basePath/targetPath, or baseRevision/targetRevision");
        }

        ImpactQuery query = new ImpactQuery(
                request.changedSymbols(),
                request.basePath(),
                request.targetPath(),
                request.baseRevision(),
                request.targetRevision(),
                request.algorithm(),
                request.direction(),
                request.maxDepth());
        try {
            return impactService.analyzeImpact(id, query);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to compute impact", ex);
        }
    }

    public record ImpactRequest(
            List<String> changedSymbols,
            String basePath,
            String targetPath,
            String baseRevision,
            String targetRevision,
            TraversalAlgorithm algorithm,
            TraversalDirection direction,
            Integer maxDepth) {
    }
}
