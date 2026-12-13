package dev.patchwise.api;

import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.service.TestComparisonService;
import dev.patchwise.tests.service.TestComparisonService.ComparisonReport;
import dev.patchwise.tests.service.TestDiscoveryService;
import dev.patchwise.tests.service.TestDiscoveryService.TestDiscoveryResult;
import dev.patchwise.tests.service.TestExecutionService;
import dev.patchwise.tests.service.TestExecutionService.TestRunReport;
import dev.patchwise.tests.service.TestSelectionService;
import dev.patchwise.tests.service.TestSelectionService.RankingWeights;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionQuery;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionResult;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/repositories/{id}/tests")
@CrossOrigin(origins = "http://localhost:5173")
public class TestSelectionController {

    private final TestDiscoveryService discoveryService;
    private final TestSelectionService selectionService;
    private final TestExecutionService executionService;
    private final TestComparisonService comparisonService;

    public TestSelectionController(
            TestDiscoveryService discoveryService,
            TestSelectionService selectionService,
            TestExecutionService executionService,
            TestComparisonService comparisonService) {
        this.discoveryService = discoveryService;
        this.selectionService = selectionService;
        this.executionService = executionService;
        this.comparisonService = comparisonService;
    }

    @PostMapping("/discover")
    public TestDiscoveryResult discover(@PathVariable Long id) {
        try {
            return discoveryService.discoverAndPersist(id);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @PostMapping("/select")
    public TestSelectionResult select(
            @PathVariable Long id,
            @RequestBody(required = false) TestSelectionRequest request) {
        try {
            return selectionService.selectTests(id, toQuery(request));
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    @PostMapping("/run")
    public TestRunReport run(
            @PathVariable Long id,
            @RequestBody(required = false) TestSelectionRequest request) {
        try {
            return executionService.runTests(id, toQuery(request));
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    @PostMapping("/compare")
    public ComparisonReport compare(
            @PathVariable Long id,
            @RequestBody(required = false) TestSelectionRequest request) {
        try {
            return comparisonService.compare(id, toQuery(request));
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }

    private TestSelectionQuery toQuery(TestSelectionRequest request) {
        if (request == null) {
            return new TestSelectionQuery(List.of(), List.of(), SelectionMode.TRANSITIVE, null, null);
        }
        return new TestSelectionQuery(
                request.changedFiles() != null ? request.changedFiles() : List.of(),
                request.changedSymbols() != null ? request.changedSymbols() : List.of(),
                request.mode(),
                request.weights(),
                request.maxDepth());
    }

    public record TestSelectionRequest(
            List<String> changedFiles,
            List<String> changedSymbols,
            SelectionMode mode,
            RankingWeights weights,
            Integer maxDepth) {
    }
}
