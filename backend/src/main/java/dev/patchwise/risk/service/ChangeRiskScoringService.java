package dev.patchwise.risk.service;

import dev.patchwise.diagnosis.persistence.FailureRecordEntity;
import dev.patchwise.diagnosis.persistence.FailureRecordJpaRepository;
import dev.patchwise.graph.model.AffectedSymbol;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.patch.model.PatchVerdict;
import dev.patchwise.patch.persistence.PatchVerificationEntity;
import dev.patchwise.patch.persistence.PatchVerificationJpaRepository;
import dev.patchwise.risk.service.ChangeRiskProperties.Weights;
import dev.patchwise.risk.service.HistoryDatasetService.HistoryEventView;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes transparent, normalized, history-aware change-risk scores with per-feature explanations.
 */
@Service
public class ChangeRiskScoringService {

    public static final String RISK_DISCLAIMER =
            "Heuristic risk score based on static graph structure and local history; not a guarantee of test failure or defect.";

    private final ChangeRiskProperties properties;
    private final FailureRecordJpaRepository failureRecordJpaRepository;
    private final TestCaseJpaRepository testCaseJpaRepository;
    private final PatchVerificationJpaRepository patchVerificationJpaRepository;
    private final HistoryDatasetService historyDatasetService;

    public ChangeRiskScoringService(
            ChangeRiskProperties properties,
            FailureRecordJpaRepository failureRecordJpaRepository,
            TestCaseJpaRepository testCaseJpaRepository,
            PatchVerificationJpaRepository patchVerificationJpaRepository,
            HistoryDatasetService historyDatasetService) {
        this.properties = properties;
        this.failureRecordJpaRepository = failureRecordJpaRepository;
        this.testCaseJpaRepository = testCaseJpaRepository;
        this.patchVerificationJpaRepository = patchVerificationJpaRepository;
        this.historyDatasetService = historyDatasetService;
    }

    @Transactional(readOnly = true)
    public ChangeRiskScore score(
            Long repositoryId,
            int changedFileCount,
            int changedMethodCount,
            List<AffectedSymbol> affectedSymbols,
            Set<String> affectedFiles,
            List<String> seedSymbols,
            String ablateFeature) {

        int fanOutCount = affectedSymbols.size();
        int maxDepth = affectedSymbols.stream().mapToInt(AffectedSymbol::depth).max().orElse(0);
        int affectedTestCount = (int) affectedSymbols.stream().filter(s -> s.kind() == NodeKind.TEST).count();

        // Historical signals
        List<FailureRecordEntity> repoFailures = failureRecordJpaRepository.findAll().stream()
                .filter(f -> f.getRepository().getId().equals(repositoryId))
                .toList();
        int testHistoricalFailures = testCaseJpaRepository
                .findByRepositoryIdOrderByClassNameAscMethodNameAsc(repositoryId).stream()
                .mapToInt(TestCaseEntity::getHistoricalFailureCount)
                .sum();
        int totalHistoricalFailures = repoFailures.size() + testHistoricalFailures;

        List<HistoryEventView> history = historyDatasetService.listHistory(repositoryId);
        int recentChangeHits = 0;
        for (HistoryEventView event : history) {
            boolean overlaps = event.changedSymbols().stream().anyMatch(
                    sym -> affectedFiles.contains(sym) || seedSymbols.contains(sym));
            if (overlaps || !event.changedSymbols().isEmpty()) {
                recentChangeHits++;
            }
        }

        int priorPatchFailures = (int) patchVerificationJpaRepository.findAll().stream()
                .filter(v -> v.getPatch().getDiagnosis().getFailure().getRepository().getId().equals(repositoryId))
                .filter(v -> v.getVerdict() == PatchVerdict.TEST_FAILURE || v.getVerdict() == PatchVerdict.DOES_NOT_COMPILE)
                .count();

        boolean coldStart = totalHistoricalFailures == 0 && history.isEmpty() && priorPatchFailures == 0;

        // Normalized features in [0.0, 1.0]
        double rawChangedCount = changedFileCount + changedMethodCount;
        double normChangedCount = clamp01(rawChangedCount / 20.0);
        double normFanOut = clamp01(fanOutCount / 25.0);
        double normDepth = clamp01(maxDepth / 6.0);
        double normCoverageUncertainty = affectedFiles.isEmpty()
                ? 0.0
                : clamp01(1.0 - Math.min(1.0, (double) affectedTestCount / Math.max(1, affectedFiles.size())));
        double normHistoricalFailure = clamp01(totalHistoricalFailures / 5.0);
        double normRecentChange = clamp01(recentChangeHits / 5.0);
        double normPriorPatchFailure = clamp01(priorPatchFailures / 3.0);

        Weights w = properties.getWeights();
        List<FeatureInput> features = List.of(
                new FeatureInput("changedCount", rawChangedCount, normChangedCount, w.getChangedCount(),
                        changedFileCount + " changed files and " + changedMethodCount + " changed methods"),
                new FeatureInput("fanOut", fanOutCount, normFanOut, w.getFanOut(),
                        fanOutCount + " downstream symbols reached in dependency graph"),
                new FeatureInput("graphDepth", maxDepth, normDepth, w.getGraphDepth(),
                        "Maximum traversal depth reached is " + maxDepth),
                new FeatureInput("coverageUncertainty", affectedTestCount, normCoverageUncertainty, w.getCoverageUncertainty(),
                        affectedTestCount + " affected tests across " + affectedFiles.size() + " affected files"),
                new FeatureInput("historicalFailure", totalHistoricalFailures, normHistoricalFailure, w.getHistoricalFailure(),
                        totalHistoricalFailures + " recorded historical test/failure occurrences"),
                new FeatureInput("recentChange", recentChangeHits, normRecentChange, w.getRecentChange(),
                        recentChangeHits + " prior change events recorded in local history"),
                new FeatureInput("priorPatchFailure", priorPatchFailures, normPriorPatchFailure, w.getPriorPatchFailure(),
                        priorPatchFailures + " prior failed patch verifications"));

        double activeWeightSum = 0.0;
        for (FeatureInput f : features) {
            if (!f.name().equalsIgnoreCase(ablateFeature)) {
                activeWeightSum += Math.max(0.0, f.weight());
            }
        }
        if (activeWeightSum <= 0.0) {
            activeWeightSum = 1.0;
        }

        List<RiskComponent> components = new ArrayList<>();
        double totalScore = 0.0;
        for (FeatureInput f : features) {
            double effectiveWeight = f.name().equalsIgnoreCase(ablateFeature) ? 0.0 : Math.max(0.0, f.weight());
            double normalizedWeight = effectiveWeight / activeWeightSum;
            double contribution = round2(f.normalizedValue() * normalizedWeight * 100.0);
            totalScore += contribution;
            components.add(new RiskComponent(
                    f.name(),
                    round2(f.rawValue()),
                    round4(f.normalizedValue()),
                    round4(normalizedWeight),
                    contribution,
                    f.name().equalsIgnoreCase(ablateFeature) ? "[ABLATED] " + f.explanation() : f.explanation()));
        }

        double finalScore = round2(Math.min(100.0, totalScore));
        String band = finalScore >= 70.0 ? "HIGH" : (finalScore >= 35.0 ? "MEDIUM" : "LOW");

        return new ChangeRiskScore(
                finalScore,
                band,
                coldStart,
                ablateFeature,
                components,
                RISK_DISCLAIMER);
    }

    private double clamp01(double v) {
        return Math.max(0.0, Math.min(1.0, v));
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private record FeatureInput(
            String name,
            double rawValue,
            double normalizedValue,
            double weight,
            String explanation) {
    }

    public record RiskComponent(
            String feature,
            double rawValue,
            double normalizedValue,
            double effectiveWeight,
            double contributionPoints,
            String explanation) {
    }

    public record ChangeRiskScore(
            double totalScore,
            String riskBand,
            boolean coldStart,
            String ablatedFeature,
            List<RiskComponent> components,
            String disclaimer) {
    }
}
