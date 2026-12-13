package dev.patchwise.risk.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryIngestionService;
import dev.patchwise.ingestion.service.RepositoryIngestionService.RepositoryView;
import dev.patchwise.risk.service.ChangeRiskScoringService.ChangeRiskScore;
import dev.patchwise.risk.service.ChangeRiskScoringService.RiskComponent;
import dev.patchwise.risk.service.RiskPrioritizationService.EvaluationComparison;
import dev.patchwise.risk.service.RiskPrioritizationService.PrioritizedTest;
import dev.patchwise.risk.service.RiskPrioritizationService.PrioritizedTestResult;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import dev.patchwise.tests.service.TestDiscoveryService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class HistoryRiskAndPrioritizationIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RepositoryIngestionService ingestionService;

    @Autowired
    private DependencyGraphService graphService;

    @Autowired
    private TestDiscoveryService discoveryService;

    @Autowired
    private ChangeRiskScoringService riskScoringService;

    @Autowired
    private RiskPrioritizationService prioritizationService;

    @Autowired
    private HistoryDatasetService historyDatasetService;

    @Autowired
    private RepositoryJpaRepository repositoryJpaRepository;

    @Autowired
    private TestCaseJpaRepository testCaseJpaRepository;

    private MockMvc mockMvc;
    private final List<Long> createdRepositoryIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    void cleanUp() {
        for (Long id : createdRepositoryIds) {
            repositoryJpaRepository.deleteById(id);
        }
        createdRepositoryIds.clear();
    }

    @Test
    void computesNormalizedColdStartScoreSupportsAblationAndExportsHistory(@TempDir Path tempDir) throws Exception {
        Path billingSource = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        copyDirectory(billingSource, tempDir);

        RepositoryView repo = ingestionService.ingest(tempDir);
        createdRepositoryIds.add(repo.id());
        graphService.analyzeAndPersist(repo.id());
        discoveryService.discoverAndPersist(repo.id());

        // 1. Cold-start repository: no history yet
        ChangeRiskScore coldScore = riskScoringService.score(
                repo.id(), 1, 1, List.of(), Set.of("src/main/java/com/example/billing/TaxCalculator.java"),
                List.of("src/main/java/com/example/billing/TaxCalculator.java"), null);

        assertThat(coldScore.coldStart()).isTrue();
        assertThat(coldScore.totalScore()).isBetween(0.0, 100.0);
        assertThat(coldScore.components()).allSatisfy(c -> {
            assertThat(c.normalizedValue()).isBetween(0.0, 1.0);
        });
        assertThat(coldScore.disclaimer()).contains("not a guarantee");

        // 2. Ablation mode removes feature contribution and re-normalizes remaining weights to 1.0
        ChangeRiskScore ablated = riskScoringService.score(
                repo.id(), 1, 1, List.of(), Set.of("src/main/java/com/example/billing/TaxCalculator.java"),
                List.of("src/main/java/com/example/billing/TaxCalculator.java"), "changedCount");
        RiskComponent ablatedComp = ablated.components().stream()
                .filter(c -> c.feature().equals("changedCount"))
                .findFirst()
                .orElseThrow();
        assertThat(ablatedComp.effectiveWeight()).isZero();
        assertThat(ablatedComp.contributionPoints()).isZero();
        double weightSum = ablated.components().stream().mapToDouble(RiskComponent::effectiveWeight).sum();
        assertThat(weightSum).isBetween(0.99, 1.01);

        // 3. Record synthetic privacy-safe history (including absolute path that must be stripped)
        String absSymbol = tempDir.toAbsolutePath().normalize().toString().replace('\\', '/')
                + "/src/main/java/com/example/billing/TaxCalculator.java";
        historyDatasetService.recordEvent(
                repo.id(),
                "TEST_FAILURE",
                List.of(absSymbol),
                List.of("com.example.billing.TaxCalculatorTest#computesTenPercentTax"),
                1,
                false,
                48.5,
                120L,
                true);

        // After history exists, coldStart becomes false and score increases
        ChangeRiskScore warmScore = riskScoringService.score(
                repo.id(), 1, 1, List.of(), Set.of("src/main/java/com/example/billing/TaxCalculator.java"),
                List.of("src/main/java/com/example/billing/TaxCalculator.java"), null);
        assertThat(warmScore.coldStart()).isFalse();
        assertThat(warmScore.totalScore()).isGreaterThan(coldScore.totalScore());

        // 4. Verify REST endpoints: /impact includes riskScore, /risk/explain, and /history/export CSV/JSON
        mockMvc.perform(post("/api/repositories/{id}/risk/explain", repo.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"changedSymbols\":[\"src/main/java/com/example/billing/TaxCalculator.java\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalScore").isNumber())
                .andExpect(jsonPath("$.components.length()").value(7));

        mockMvc.perform(get("/api/repositories/{id}/history/export?format=csv", repo.id()))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("eventType,changedSymbolCount")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("TEST_FAILURE")));

        mockMvc.perform(get("/api/repositories/{id}/history/export?format=json", repo.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].synthetic").value(true))
                .andExpect(jsonPath("$[0].changedSymbols[0]").value("src/main/java/com/example/billing/TaxCalculator.java"));
    }

    @Test
    void prioritizesTestsWithTiedScoresAndEvaluatesAgainstPhase3Baseline(@TempDir Path tempDir) throws Exception {
        Path billingSource = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        copyDirectory(billingSource, tempDir);

        RepositoryView repo = ingestionService.ingest(tempDir);
        createdRepositoryIds.add(repo.id());
        graphService.analyzeAndPersist(repo.id());
        discoveryService.discoverAndPersist(repo.id());

        // Tied scores on fresh repo: deterministic ordering by className -> methodName
        PrioritizedTestResult run1 = prioritizationService.prioritize(
                repo.id(), List.of("src/main/java/com/example/billing/TaxCalculator.java"), List.of(), null);
        PrioritizedTestResult run2 = prioritizationService.prioritize(
                repo.id(), List.of("src/main/java/com/example/billing/TaxCalculator.java"), List.of(), null);
        assertThat(run1.prioritizedTests()).isEqualTo(run2.prioritizedTests());

        // Boost historical failure on InvoiceServiceTest (normally at distance 2) and give it fast duration
        List<TestCaseEntity> tests = testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repo.id());
        for (TestCaseEntity tc : tests) {
            if (tc.getClassName().endsWith("InvoiceServiceTest")) {
                tc.setHistoricalFailureCount(3);
                tc.setLastDurationMs(20L);
            } else {
                tc.setLastDurationMs(2000L);
            }
        }
        testCaseJpaRepository.saveAll(tests);

        PrioritizedTestResult prioritized = prioritizationService.prioritize(
                repo.id(), List.of("src/main/java/com/example/billing/TaxCalculator.java"), List.of(), null);
        PrioritizedTest top = prioritized.prioritizedTests().get(0);
        assertThat(top.className()).isEqualTo("com.example.billing.InvoiceServiceTest");

        EvaluationComparison evaluation = prioritizationService.evaluate(
                prioritized,
                Set.of("com.example.billing.InvoiceServiceTest#calculatesTotalWithTax"),
                prioritized.totalDiscoveredTests());
        assertThat(evaluation.phase8RiskAware().failureDetectionRate()).isEqualTo(1.0);
        assertThat(evaluation.phase8RiskAware().rankingQualityApfd())
                .isGreaterThanOrEqualTo(evaluation.phase3Baseline().rankingQualityApfd());
        assertThat(evaluation.phase8RiskAware().timeToFirstFailingTestMs())
                .isLessThanOrEqualTo(evaluation.phase3Baseline().timeToFirstFailingTestMs());

        mockMvc.perform(post("/api/repositories/{id}/risk/prioritize", repo.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"changedFiles\":[\"src/main/java/com/example/billing/TaxCalculator.java\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prioritization.prioritizedTests.length()").value(3));
    }

    private void copyDirectory(Path source, Path target) throws Exception {
        try (var stream = Files.walk(source)) {
            for (Path srcPath : stream.toList()) {
                Path rel = source.relativize(srcPath);
                if (rel.toString().startsWith("target")) {
                    continue;
                }
                Path destPath = target.resolve(rel);
                if (Files.isDirectory(srcPath)) {
                    Files.createDirectories(destPath);
                } else {
                    Files.copy(srcPath, destPath);
                }
            }
        }
    }
}
