package dev.patchwise.api;

import dev.patchwise.dashboard.DashboardQueryService;
import dev.patchwise.dashboard.DashboardQueryService.AnalyticsOverview;
import dev.patchwise.dashboard.DashboardQueryService.GraphPageResponse;
import dev.patchwise.dashboard.DashboardQueryService.PageResult;
import dev.patchwise.dashboard.DashboardQueryService.RepositoryListItem;
import dev.patchwise.dashboard.DashboardQueryService.RepositoryOverview;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.DiagnosisReport;
import dev.patchwise.graph.model.EdgeRelationship;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.patch.service.PatchProposalService.PatchProposalView;
import dev.patchwise.tests.model.TestFramework;
import dev.patchwise.tests.service.TestDiscoveryService.TestCaseView;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "http://localhost:5173")
public class DashboardController {

    private final DashboardQueryService queryService;

    public DashboardController(DashboardQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/repositories")
    public PageResult<RepositoryListItem> listRepositories(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return queryService.listRepositories(page, size);
    }

    @GetMapping("/repositories/{id}/overview")
    public RepositoryOverview getOverview(@PathVariable Long id) {
        try {
            return queryService.getRepositoryOverview(id);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/repositories/{id}/graph/query")
    public GraphPageResponse queryGraph(
            @PathVariable Long id,
            @RequestParam(required = false) NodeKind kind,
            @RequestParam(required = false) EdgeRelationship relationship,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        try {
            return queryService.queryGraph(id, kind, relationship, search, page, size);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/repositories/{id}/tests")
    public PageResult<TestCaseView> listTests(
            @PathVariable Long id,
            @RequestParam(required = false) TestFramework framework,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        try {
            return queryService.listTests(id, framework, search, page, size);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/repositories/{id}/diagnoses")
    public PageResult<DiagnosisReport> listDiagnoses(
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            return queryService.listDiagnoses(id, page, size);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/repositories/{id}/patches")
    public PageResult<PatchProposalView> listPatches(
            @PathVariable Long id,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        try {
            return queryService.listPatches(id, page, size);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/analytics")
    public AnalyticsOverview getAnalytics(@RequestParam(required = false) Long repositoryId) {
        return queryService.getAnalytics(repositoryId);
    }
}
