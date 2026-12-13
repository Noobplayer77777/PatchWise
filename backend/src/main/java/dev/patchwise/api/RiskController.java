package dev.patchwise.api;

import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.service.ImpactAnalysisService;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactQuery;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactReport;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.risk.service.ChangeRiskScoringService;
import dev.patchwise.risk.service.ChangeRiskScoringService.ChangeRiskScore;
import dev.patchwise.risk.service.HistoryDatasetService;
import dev.patchwise.risk.service.HistoryDatasetService.HistoryEventView;
import dev.patchwise.risk.service.RiskPrioritizationService;
import dev.patchwise.risk.service.RiskPrioritizationService.EvaluationComparison;
import dev.patchwise.risk.service.RiskPrioritizationService.PrioritizedTestResult;
import java.io.IOException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/repositories/{id}")
@CrossOrigin(origins = "http://localhost:5173")
public class RiskController {

    private final ImpactAnalysisService impactService;
    private final ChangeRiskScoringService riskScoringService;
    private final RiskPrioritizationService prioritizationService;
    private final HistoryDatasetService historyService;

    public RiskController(
            ImpactAnalysisService impactService,
            ChangeRiskScoringService riskScoringService,
            RiskPrioritizationService prioritizationService,
            HistoryDatasetService historyService) {
        this.impactService = impactService;
        this.riskScoringService = riskScoringService;
        this.prioritizationService = prioritizationService;
        this.historyService = historyService;
    }

    @PostMapping("/risk/explain")
    public ChangeRiskScore explainRisk(
            @PathVariable Long id,
            @RequestBody(required = false) RiskExplainRequest request) {
        List<String> symbols = request != null && request.changedSymbols() != null
                ? request.changedSymbols()
                : List.of();
        String ablate = request != null ? request.ablateFeature() : null;
        try {
            ImpactReport impact = impactService.analyzeImpact(
                    id,
                    new ImpactQuery(symbols, null, null, null, null, TraversalAlgorithm.BFS, null, null));
            return riskScoringService.score(
                    id,
                    Math.max(1, impact.seedSymbols().size()),
                    0,
                    impact.affectedSymbols(),
                    new HashSet<>(impact.affectedFiles()),
                    impact.seedSymbols(),
                    ablate);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to compute risk explanation", ex);
        }
    }

    @PostMapping("/risk/prioritize")
    public PrioritizationResponse prioritize(
            @PathVariable Long id,
            @RequestBody(required = false) PrioritizeRequest request) {
        List<String> files = request != null && request.changedFiles() != null ? request.changedFiles() : List.of();
        List<String> symbols = request != null && request.changedSymbols() != null ? request.changedSymbols() : List.of();
        String ablate = request != null ? request.ablateFeature() : null;
        try {
            PrioritizedTestResult result = prioritizationService.prioritize(id, files, symbols, ablate);
            EvaluationComparison evaluation = null;
            if (request != null && request.actualFailingTests() != null) {
                evaluation = prioritizationService.evaluate(
                        result,
                        new HashSet<>(request.actualFailingTests()),
                        result.totalDiscoveredTests());
            }
            return new PrioritizationResponse(result, evaluation);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to prioritize tests", ex);
        }
    }

    @PostMapping("/history")
    public HistoryEventView recordHistory(
            @PathVariable Long id,
            @RequestBody RecordHistoryRequest request) {
        try {
            return historyService.recordEvent(
                    id,
                    request.eventType() != null ? request.eventType() : "MANUAL_SNAPSHOT",
                    request.changedSymbols(),
                    request.selectedTests(),
                    request.failureCount() != null ? request.failureCount() : 0,
                    Boolean.TRUE.equals(request.verificationFailed()),
                    request.riskScore(),
                    request.durationMs() != null ? request.durationMs() : 0L,
                    Boolean.TRUE.equals(request.synthetic()));
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/history")
    public List<HistoryEventView> listHistory(@PathVariable Long id) {
        try {
            return historyService.listHistory(id);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/history/export")
    public ResponseEntity<Object> exportHistory(
            @PathVariable Long id,
            @RequestParam(defaultValue = "json") String format) {
        try {
            if ("csv".equalsIgnoreCase(format)) {
                String csv = historyService.exportCsv(id);
                return ResponseEntity.ok()
                        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"patchwise-history.csv\"")
                        .contentType(MediaType.parseMediaType("text/csv"))
                        .body(csv);
            }
            List<HistoryEventView> events = historyService.listHistory(id);
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"patchwise-history.json\"")
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(events);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    public record RiskExplainRequest(List<String> changedSymbols, String ablateFeature) {
    }

    public record PrioritizeRequest(
            List<String> changedFiles,
            List<String> changedSymbols,
            String ablateFeature,
            Set<String> actualFailingTests) {
    }

    public record PrioritizationResponse(
            PrioritizedTestResult prioritization,
            EvaluationComparison evaluation) {
    }

    public record RecordHistoryRequest(
            String eventType,
            List<String> changedSymbols,
            List<String> selectedTests,
            Integer failureCount,
            Boolean verificationFailed,
            Double riskScore,
            Long durationMs,
            Boolean synthetic) {
    }
}
