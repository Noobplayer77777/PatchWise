package dev.patchwise.diagnosis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.patchwise.diagnosis.persistence.FailureRecordEntity;
import dev.patchwise.diagnosis.persistence.FailureRecordJpaRepository;
import dev.patchwise.diagnosis.persistence.ProviderRunEntity;
import dev.patchwise.diagnosis.persistence.ProviderRunJpaRepository;
import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.ContextBudget;
import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.CreateDiagnosisCommand;
import dev.patchwise.diagnosis.service.FailureDiagnosisService.DiagnosisReport;
import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryIngestionService;
import dev.patchwise.ingestion.service.RepositoryIngestionService.RepositoryView;
import dev.patchwise.tests.service.TestDiscoveryService;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class FailureDiagnosisIntegrationTest {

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
    private DiagnosisContextRetriever contextRetriever;

    @Autowired
    private StackTraceParser stackTraceParser;

    @Autowired
    private RepositoryJpaRepository repositoryJpaRepository;

    @Autowired
    private FailureRecordJpaRepository failureRecordJpaRepository;

    @Autowired
    private ProviderRunJpaRepository providerRunJpaRepository;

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
    void createsGetsAndRerunsDeterministicMockDiagnosisAndRedactsSecrets() throws Exception {
        Path billingRepo = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        RepositoryView repo = ingestionService.ingest(billingRepo);
        createdRepositoryIds.add(repo.id());
        graphService.analyzeAndPersist(repo.id());
        discoveryService.discoverAndPersist(repo.id());

        String requestJson = """
                {
                  "repositoryId": %d,
                  "failedTestName": "com.example.billing.TaxCalculatorTest#computesTenPercentTax",
                  "exceptionType": "org.opentest4j.AssertionFailedError",
                  "errorMessage": "expected <100> but was <0> TOKEN=secret_val_99",
                  "stackTrace": "org.opentest4j.AssertionFailedError: expected <100> but was <0>\\n\\tat com.example.billing.TaxCalculator.computeTax(TaxCalculator.java:6)\\n\\tat org.junit.jupiter.api.Assertions.assertEquals(Assertions.java:545)",
                  "stdout": "Bearer topsecret_bearer_token",
                  "durationMs": 42,
                  "changedFiles": ["src/main/java/com/example/billing/TaxCalculator.java"],
                  "provider": "mock"
                }
                """.formatted(repo.id());

        String body = mockMvc.perform(post("/api/diagnoses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.providerName").value("mock"))
                .andExpect(jsonPath("$.verificationStatus").value("UNVERIFIED_HYPOTHESIS"))
                .andExpect(jsonPath("$.observedFacts.errorMessage").value("expected <100> but was <0> TOKEN=[REDACTED]"))
                .andExpect(jsonPath("$.observedFacts.evidenceFragments").isNotEmpty())
                .andExpect(jsonPath("$.modelHypotheses.evidenceItems").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        long diagnosisId = extractId(body);

        mockMvc.perform(get("/api/diagnoses/{id}", diagnosisId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(diagnosisId))
                .andExpect(jsonPath("$.verificationStatus").value("UNVERIFIED_HYPOTHESIS"));

        DiagnosisReport first = diagnosisService.getDiagnosis(diagnosisId);
        DiagnosisReport rerun = diagnosisService.rerunDiagnosis(diagnosisId, "mock");

        assertThat(rerun.modelHypotheses()).isEqualTo(first.modelHypotheses());
        assertThat(rerun.recommendations()).isEqualTo(first.recommendations());

        FailureRecordEntity persistedFailure = failureRecordJpaRepository
                .findById(first.observedFacts().failureId())
                .orElseThrow();
        assertThat(persistedFailure.getStdout()).doesNotContain("topsecret_bearer_token");
        assertThat(persistedFailure.getErrorMessage()).doesNotContain("secret_val_99");

        List<ProviderRunEntity> runs = providerRunJpaRepository
                .findByFailureIdOrderByExecutedAtDesc(persistedFailure.getId());
        assertThat(runs).hasSize(2);
    }

    @Test
    void truncatesContextToConfiguredBudget() {
        Path billingRepo = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        RepositoryView repoView = null;
        try {
            repoView = ingestionService.ingest(billingRepo);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
        createdRepositoryIds.add(repoView.id());
        graphService.analyzeAndPersist(repoView.id());

        RepositoryEntity repoEntity = repositoryJpaRepository.findById(repoView.id()).orElseThrow();
        List<EvidenceFragment> fragments = contextRetriever.retrieve(
                repoEntity,
                "com.example.billing.TaxCalculatorTest#computesTenPercentTax",
                stackTraceParser.parse(
                        "at com.example.billing.TaxCalculator.computeTax(TaxCalculator.java:6)",
                        List.of()),
                List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                List.of(),
                new ContextBudget(2, 60, 110));

        assertThat(fragments).hasSizeLessThanOrEqualTo(2);
        assertThat(fragments).anyMatch(EvidenceFragment::truncated);
        int totalChars = fragments.stream().mapToInt(f -> f.content().length()).sum();
        assertThat(totalChars).isLessThanOrEqualTo(110);
    }

    @Test
    void returns503WhenOllamaIsRequestedAndUnavailable() throws Exception {
        Path billingRepo = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        RepositoryView repo = ingestionService.ingest(billingRepo);
        createdRepositoryIds.add(repo.id());

        CreateDiagnosisCommand cmd = new CreateDiagnosisCommand(
                repo.id(),
                "com.example.billing.TaxCalculatorTest#computesTenPercentTax",
                "AssertionError",
                "boom",
                "at com.example.billing.TaxCalculator.computeTax(TaxCalculator.java:6)",
                "", "", 10L, null, List.of(), List.of(), "ollama", null);

        String payload = """
                {
                  "repositoryId": %d,
                  "failedTestName": "%s",
                  "exceptionType": "AssertionError",
                  "errorMessage": "boom",
                  "provider": "ollama"
                }
                """.formatted(cmd.repositoryId(), cmd.failedTestName());

        mockMvc.perform(post("/api/diagnoses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isServiceUnavailable());
    }

    private long extractId(String json) {
        int idx = json.indexOf("\"id\":");
        int start = idx + 5;
        int end = start;
        while (end < json.length() && Character.isDigit(json.charAt(end))) {
            end++;
        }
        return Long.parseLong(json.substring(start, end));
    }
}
