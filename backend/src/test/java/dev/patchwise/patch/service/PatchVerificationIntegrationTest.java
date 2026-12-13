package dev.patchwise.patch.service;

import static org.assertj.core.api.Assertions.assertThat;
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
import dev.patchwise.patch.model.PatchVerdict;
import dev.patchwise.patch.service.PatchProposalService.GeneratePatchCommand;
import dev.patchwise.patch.service.PatchProposalService.PatchProposalView;
import dev.patchwise.patch.service.PatchVerificationService.VerifyPatchCommand;
import dev.patchwise.tests.service.TestDiscoveryService;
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
class PatchVerificationIntegrationTest {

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
    private PatchVerificationService verificationService;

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
    void verifiesMockPatchInIsolatedGitWorktreeWithoutModifyingOriginalTree(@TempDir Path repoDir) throws Exception {
        Path billingSource = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        copyDirectory(billingSource, repoDir);

        Path taxCalc = repoDir.resolve("src/main/java/com/example/billing/TaxCalculator.java");
        String brokenContent = """
                package com.example.billing;

                public class TaxCalculator {

                    public int computeTax(int subtotalCents) {
                        return 0;
                    }
                }
                """;
        Files.writeString(taxCalc, brokenContent);

        runGit(repoDir, "init");
        runGit(repoDir, "config", "user.name", "Patchwise Test");
        runGit(repoDir, "config", "user.email", "test@patchwise.dev");
        runGit(repoDir, "add", ".");
        runGit(repoDir, "commit", "-m", "broken tax calculator");

        RepositoryView repo = ingestionService.ingest(repoDir);
        createdRepositoryIds.add(repo.id());
        graphService.analyzeAndPersist(repo.id());
        discoveryService.discoverAndPersist(repo.id());

        DiagnosisReport diagnosis = diagnosisService.createDiagnosis(new CreateDiagnosisCommand(
                repo.id(),
                "com.example.billing.TaxCalculatorTest#computesTenPercentTax",
                "org.opentest4j.AssertionFailedError",
                "expected: <100> but was: <0>",
                "org.opentest4j.AssertionFailedError: expected: <100> but was: <0>\n\tat com.example.billing.TaxCalculator.computeTax(TaxCalculator.java:6)",
                "", "", 25L, null,
                List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                List.of(),
                "mock",
                null));

        // Generate patch via API
        String patchBody = mockMvc.perform(post("/api/diagnoses/{id}/patches", diagnosis.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"provider\":\"mock\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("NOT_APPLIED"))
                .andExpect(jsonPath("$.changedFiles[0]").value("src/main/java/com/example/billing/TaxCalculator.java"))
                .andReturn()
                .getResponse()
                .getContentAsString();

        long patchId = extractId(patchBody);

        mockMvc.perform(get("/api/patches/{id}/diff", patchId))
                .andExpect(status().isOk());

        // Verify in isolated Git worktree with full suite check
        mockMvc.perform(post("/api/patches/{id}/verify", patchId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"runFullSuite\":true,\"skipTests\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("VERIFIED"))
                .andExpect(jsonPath("$.verifications[0].isolationMode").value("GIT_WORKTREE"))
                .andExpect(jsonPath("$.verifications[0].regressionDetected").value(false));

        // Original working tree MUST remain unchanged and clean
        assertThat(Files.readString(taxCalc)).isEqualTo(brokenContent);
        assertThat(runGit(repoDir, "status", "--porcelain")).isBlank();

        // Dirty working tree MUST be refused with 409 Conflict
        Files.writeString(taxCalc, brokenContent + "\n// dirty uncommitted edit\n");
        mockMvc.perform(post("/api/patches/{id}/verify", patchId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"runFullSuite\":false}"))
                .andExpect(status().isConflict());
    }

    @Test
    void classifiesCompileErrorTestFailureRegressionAndReject(@TempDir Path repoDir) throws Exception {
        Path billingSource = Path.of("..", "samples", "billing-service").toAbsolutePath().normalize();
        copyDirectory(billingSource, repoDir);

        Path taxCalc = repoDir.resolve("src/main/java/com/example/billing/TaxCalculator.java");
        Files.writeString(taxCalc, """
                package com.example.billing;

                public class TaxCalculator {

                    public int computeTax(int subtotalCents) {
                        return 0;
                    }
                }
                """);

        // Break AuditLoggerTest to simulate a regression in an unrelated test during full-suite run
        Path auditTest = repoDir.resolve("src/test/java/com/example/billing/AuditLoggerTest.java");
        Files.writeString(auditTest, """
                package com.example.billing;

                import static org.junit.jupiter.api.Assertions.assertEquals;
                import org.junit.jupiter.api.Test;

                public class AuditLoggerTest {
                    @Test
                    void formatsAuditEntry() {
                        assertEquals("WRONG", new AuditLogger().formatEntry("login"));
                    }
                }
                """);

        RepositoryView repo = ingestionService.ingest(repoDir);
        createdRepositoryIds.add(repo.id());
        graphService.analyzeAndPersist(repo.id());
        discoveryService.discoverAndPersist(repo.id());

        DiagnosisReport diagnosis = diagnosisService.createDiagnosis(new CreateDiagnosisCommand(
                repo.id(),
                "com.example.billing.TaxCalculatorTest#computesTenPercentTax",
                "AssertionFailedError",
                "expected <100> but was <0>",
                "at com.example.billing.TaxCalculator.computeTax(TaxCalculator.java:6)",
                "", "", 10L, null,
                List.of("src/main/java/com/example/billing/TaxCalculator.java"),
                List.of(),
                "mock",
                null));

        // 1. Compilation failure -> DOES_NOT_COMPILE
        String badCompileDiff = """
                --- a/src/main/java/com/example/billing/TaxCalculator.java
                +++ b/src/main/java/com/example/billing/TaxCalculator.java
                @@ -5,4 +5,4 @@
                     public int computeTax(int subtotalCents) {
                -        return 0;
                +        return brokenSyntax(;
                     }
                 }
                """;
        PatchProposalView compileFailPatch = proposalService.generatePatch(
                diagnosis.id(), new GeneratePatchCommand("mock", badCompileDiff));
        PatchProposalView compileFailResult = verificationService.verifyPatch(
                compileFailPatch.id(), new VerifyPatchCommand(false, false));
        assertThat(compileFailResult.verificationStatus()).isEqualTo(PatchVerdict.DOES_NOT_COMPILE);

        // 2. Test failure (selected test still fails) -> TEST_FAILURE
        String stillBrokenDiff = """
                --- a/src/main/java/com/example/billing/TaxCalculator.java
                +++ b/src/main/java/com/example/billing/TaxCalculator.java
                @@ -5,4 +5,4 @@
                     public int computeTax(int subtotalCents) {
                -        return 0;
                +        return 1;
                     }
                 }
                """;
        PatchProposalView testFailPatch = proposalService.generatePatch(
                diagnosis.id(), new GeneratePatchCommand("mock", stillBrokenDiff));
        PatchProposalView testFailResult = verificationService.verifyPatch(
                testFailPatch.id(), new VerifyPatchCommand(false, false));
        assertThat(testFailResult.verificationStatus()).isEqualTo(PatchVerdict.TEST_FAILURE);

        // 3. Valid fix passes selected tests, but full suite catches AuditLoggerTest regression -> TEST_FAILURE + regressionDetected=true
        PatchProposalView validPatch = proposalService.generatePatch(
                diagnosis.id(), new GeneratePatchCommand("mock", null));
        PatchProposalView compilesOnly = verificationService.verifyPatch(
                validPatch.id(), new VerifyPatchCommand(false, true));
        assertThat(compilesOnly.verificationStatus()).isEqualTo(PatchVerdict.COMPILES_ONLY);

        PatchProposalView regressionResult = verificationService.verifyPatch(
                validPatch.id(), new VerifyPatchCommand(true, false));
        assertThat(regressionResult.verificationStatus()).isEqualTo(PatchVerdict.TEST_FAILURE);
        assertThat(regressionResult.verifications().get(0).regressionDetected()).isTrue();

        // 4. Reject endpoint
        mockMvc.perform(post("/api/patches/{id}/reject", validPatch.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationStatus").value("REJECTED"));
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

    private String runGit(Path dir, String... args) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add("git");
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(dir.toFile());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes());
        if (p.waitFor() != 0) {
            throw new IllegalStateException("git failed: " + out);
        }
        return out;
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
