package dev.patchwise.dashboard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.patchwise.diagnosis.service.FailureDiagnosisService;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.CreateDiagnosisCommand;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.DiagnosisReport;
import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryIngestionService;
import dev.patchwise.ingestion.service.RepositoryIngestionService.RepositoryView;
import dev.patchwise.patch.service.PatchProposalService;
import dev.patchwise.patch.service.PatchProposalService.GeneratePatchCommand;
import dev.patchwise.patch.service.PatchProposalService.PatchProposalView;
import dev.patchwise.tests.service.TestDiscoveryService;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class DashboardControllerIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RepositoryIngestionService ingestionService;

    @Autowired
    private DependencyGraphService graphService;

    @Autowired
    private TestDiscoveryService discoveryService;

    @Autowired
    private FailureDiagnosisService diagnosisService;

    @Autowired
    private PatchProposalService proposalService;

    @Autowired
    private RepositoryJpaRepository repositoryJpaRepository;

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
    void servesPaginatedOverviewGraphTestsDiagnosesPatchesAnalyticsAndManualApprove(@TempDir Path tempDir)
            throws Exception {
        Path calc = tempDir.resolve("src/main/java/com/example/billing/TaxCalculator.java");
        Files.createDirectories(calc.getParent());
        Files.writeString(calc, """
                package com.example.billing;

                public class TaxCalculator {

                    public int computeTax(int subtotalCents) {
                        return 0;
                    }
                }
                """);

        Path testFile = tempDir.resolve("src/test/java/com/example/billing/TaxCalculatorTest.java");
        Files.createDirectories(testFile.getParent());
        Files.writeString(testFile, """
                package com.example.billing;
                import org.junit.jupiter.api.Test;
                public class TaxCalculatorTest {
                    @Test void computesTenPercentTax() {}
                }
                """);

        RepositoryView repo = ingestionService.ingest(tempDir);
        createdRepositoryIds.add(repo.id());
        graphService.analyzeAndPersist(repo.id());
        discoveryService.discoverAndPersist(repo.id());

        DiagnosisReport diagnosis = diagnosisService.createDiagnosis(new CreateDiagnosisCommand(
                repo.id(),
                "com.example.billing.TaxCalculatorTest#computesTenPercentTax",
                "AssertionFailedError",
                "expected 100 but was 0",
                "at com.example.billing.TaxCalculator.computeTax(TaxCalculator.java:6)",
                "", "", 15L, null,
                List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                List.of(),
                "mock",
                null));

        PatchProposalView patch = proposalService.generatePatch(
                diagnosis.id(), new GeneratePatchCommand("mock", null));

        mockMvc.perform(get("/api/repositories?page=0&size=5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.size").value(5));

        mockMvc.perform(get("/api/repositories/{id}/overview", repo.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(repo.id()))
                .andExpect(jsonPath("$.totalFiles").value(2))
                .andExpect(jsonPath("$.totalTests").value(1))
                .andExpect(jsonPath("$.recentFailures.length()").value(1));

        mockMvc.perform(get("/api/repositories/{id}/graph/query?kind=TYPE&page=0&size=2", repo.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodes.length()").value(1))
                .andExpect(jsonPath("$.size").value(2));

        mockMvc.perform(get("/api/repositories/{id}/tests?framework=JUNIT5&page=0&size=10", repo.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(get("/api/repositories/{id}/diagnoses", repo.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(get("/api/repositories/{id}/patches", repo.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1));

        mockMvc.perform(post("/api/patches/{id}/approve", patch.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.manualApproved").value(true))
                .andExpect(jsonPath("$.approvedAt").isNotEmpty());

        mockMvc.perform(get("/api/analytics?repositoryId=" + repo.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.completedDiagnosisCount").value(1))
                .andExpect(jsonPath("$.failureFrequencyByModule[0].module").value("com.example.billing"))
                .andExpect(jsonPath("$.repositoryHealthSummary[0].repositoryId").value(repo.id()));
    }
}
