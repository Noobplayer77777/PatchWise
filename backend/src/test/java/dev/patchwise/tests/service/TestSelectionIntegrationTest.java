package dev.patchwise.tests.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryIngestionService;
import dev.patchwise.ingestion.service.RepositoryIngestionService.RepositoryView;
import dev.patchwise.tests.model.SelectionMode;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import dev.patchwise.tests.service.TestComparisonService.ComparisonReport;
import dev.patchwise.tests.service.TestDiscoveryService.TestDiscoveryResult;
import dev.patchwise.tests.service.TestExecutionService.TestRunReport;
import dev.patchwise.tests.service.TestSelectionService.RankingWeights;
import dev.patchwise.tests.service.TestSelectionService.SelectedTest;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionQuery;
import dev.patchwise.tests.service.TestSelectionService.TestSelectionResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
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
class TestSelectionIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RepositoryIngestionService ingestionService;

    @Autowired
    private DependencyGraphService graphService;

    @Autowired
    private TestDiscoveryService discoveryService;

    @Autowired
    private TestSelectionService selectionService;

    @Autowired
    private TestExecutionService executionService;

    @Autowired
    private TestComparisonService comparisonService;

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
    void discoversJunit4And5TestsSelectsDirectTransitiveAndFullSuiteDeterministically() throws Exception {
        Path billingRepo = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        RepositoryView repo = ingestionService.ingest(billingRepo);
        createdRepositoryIds.add(repo.id());
        graphService.analyzeAndPersist(repo.id());

        mockMvc.perform(post("/api/repositories/{id}/tests/discover", repo.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.discoveredTestCount").value(4))
                .andExpect(jsonPath("$.junit4Count").value(1))
                .andExpect(jsonPath("$.junit5Count").value(3));

        // Direct selection for TaxCalculator should pick TaxCalculatorTest + LegacyBillingJUnit4Test
        TestSelectionResult direct = selectionService.selectTests(
                repo.id(),
                new TestSelectionQuery(
                        List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                        List.of(),
                        SelectionMode.DIRECT,
                        null,
                        null));
        assertThat(direct.selectedTests()).extracting(SelectedTest::className)
                .containsExactlyInAnyOrder(
                        "com.example.billing.LegacyBillingJUnit4Test",
                        "com.example.billing.TaxCalculatorTest");
        assertThat(direct.excludedTests()).hasSize(2);

        // Transitive selection for TaxCalculator should also pick InvoiceServiceTest, still excluding AuditLoggerTest
        TestSelectionResult transitive1 = selectionService.selectTests(
                repo.id(),
                new TestSelectionQuery(
                        List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                        List.of(),
                        SelectionMode.TRANSITIVE,
                        null,
                        null));
        TestSelectionResult transitive2 = selectionService.selectTests(
                repo.id(),
                new TestSelectionQuery(
                        List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                        List.of(),
                        SelectionMode.TRANSITIVE,
                        null,
                        null));
        assertThat(transitive1).isEqualTo(transitive2);
        assertThat(transitive1.selectedTests()).extracting(SelectedTest::className)
                .containsExactlyInAnyOrder(
                        "com.example.billing.LegacyBillingJUnit4Test",
                        "com.example.billing.TaxCalculatorTest",
                        "com.example.billing.InvoiceServiceTest");
        assertThat(transitive1.excludedTests())
                .extracting(e -> e.className())
                .containsExactly("com.example.billing.AuditLoggerTest");

        // Verify REST /select endpoint
        String selectPayload = """
                {
                  "changedFiles": ["src/main/java/com/example/billing/TaxCalculator.java"],
                  "mode": "TRANSITIVE"
                }
                """;
        mockMvc.perform(post("/api/repositories/{id}/tests/select", repo.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(selectPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.selectedCount").value(3))
                .andExpect(jsonPath("$.excludedCount").value(1));

        // Verify FULL_SUITE
        TestSelectionResult full = selectionService.selectTests(
                repo.id(),
                new TestSelectionQuery(List.of(), List.of(), SelectionMode.FULL_SUITE, null, null));
        assertThat(full.selectedCount()).isEqualTo(4);
    }

    @Test
    void executesRealMavenTestsCapturesFailuresAndComparesAgainstFullSuite(@TempDir Path tempDir) throws Exception {
        Path billingSource = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        copyDirectory(billingSource, tempDir);

        // Break TaxCalculator so TaxCalculatorTest, LegacyBillingJUnit4Test, and InvoiceServiceTest fail while AuditLoggerTest passes
        Path taxCalc = tempDir.resolve("src/main/java/com/example/billing/TaxCalculator.java");
        Files.writeString(taxCalc, """
                package com.example.billing;

                public class TaxCalculator {
                    public int computeTax(int subtotalCents) {
                        return 0;
                    }
                }
                """);

        RepositoryView repo = ingestionService.ingest(tempDir);
        createdRepositoryIds.add(repo.id());
        graphService.analyzeAndPersist(repo.id());
        discoveryService.discoverAndPersist(repo.id());

        TestRunReport directRun = executionService.runTests(
                repo.id(),
                new TestSelectionQuery(
                        List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                        List.of(),
                        SelectionMode.DIRECT,
                        null,
                        null));

        assertThat(directRun.totalTests()).isEqualTo(2);
        assertThat(directRun.failedTests()).isEqualTo(2);
        assertThat(directRun.testCases()).allSatisfy(tc -> {
            assertThat(tc.status()).isEqualTo("FAILED");
            assertThat(tc.failureStackTrace()).isNotBlank();
        });

        // Historical failure count should now be incremented
        List<TestCaseEntity> updatedTests = testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repo.id());
        assertThat(updatedTests).filteredOn(t -> t.getClassName().endsWith("TaxCalculatorTest"))
                .first()
                .extracting(TestCaseEntity::getHistoricalFailureCount)
                .isEqualTo(1);

        // Compare TRANSITIVE vs FULL_SUITE on the broken repo (all 3 failing tests should be caught -> recall = 1.0)
        ComparisonReport comparison = comparisonService.compare(
                repo.id(),
                new TestSelectionQuery(
                        List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                        List.of(),
                        SelectionMode.TRANSITIVE,
                        new RankingWeights(50.0, 30.0, 15.0, 25.0),
                        null));

        assertThat(comparison.metrics().fullSuiteTestCount()).isEqualTo(4);
        assertThat(comparison.metrics().selectedTestCount()).isEqualTo(3);
        assertThat(comparison.metrics().testReductionPercent()).isEqualTo(25.0);
        assertThat(comparison.metrics().missedFailureCount()).isZero();
        assertThat(comparison.metrics().selectionRecall()).isEqualTo(1.0);
    }

    @Test
    void handlesRenamedTestsEmptySuitesAndMalformedTestFilesSafely(@TempDir Path tempDir) throws IOException {
        Path emptyRepo = tempDir.resolve("empty");
        Files.createDirectories(emptyRepo);
        RepositoryView empty = ingestionService.ingest(emptyRepo);
        createdRepositoryIds.add(empty.id());

        TestDiscoveryResult emptyDiscovery = discoveryService.discoverAndPersist(empty.id());
        assertThat(emptyDiscovery.discoveredTestCount()).isZero();
        TestRunReport emptyRun = executionService.runTests(
                empty.id(),
                new TestSelectionQuery(List.of(), List.of(), SelectionMode.TRANSITIVE, null, null));
        assertThat(emptyRun.totalTests()).isZero();

        // Renamed test + malformed test file
        Path repoDir = tempDir.resolve("renamed");
        Path testFile = repoDir.resolve("src/test/java/demo/SampleTest.java");
        Path malformedFile = repoDir.resolve("src/test/java/demo/BrokenTest.java");
        Files.createDirectories(testFile.getParent());
        Files.writeString(testFile, """
                package demo;
                import org.junit.jupiter.api.Test;
                public class SampleTest {
                    @Test void oldName() {}
                }
                """);
        Files.writeString(malformedFile, "package demo; public class BrokenTest { @Test void ( }");

        RepositoryView ingested = ingestionService.ingest(repoDir);
        createdRepositoryIds.add(ingested.id());
        TestDiscoveryResult first = discoveryService.discoverAndPersist(ingested.id());
        assertThat(first.discoveredTestCount()).isEqualTo(1);
        assertThat(first.tests().get(0).methodName()).isEqualTo("oldName");

        Files.writeString(testFile, """
                package demo;
                import org.junit.jupiter.api.Test;
                public class SampleTest {
                    @Test void renamedTest() {}
                }
                """);
        ingestionService.ingest(repoDir);
        TestDiscoveryResult second = discoveryService.discoverAndPersist(ingested.id());
        assertThat(second.discoveredTestCount()).isEqualTo(1);
        assertThat(second.tests().get(0).methodName()).isEqualTo("renamedTest");
    }

    private void copyDirectory(Path source, Path target) throws IOException {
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
