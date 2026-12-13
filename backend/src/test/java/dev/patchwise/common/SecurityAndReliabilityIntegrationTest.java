package dev.patchwise.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.patchwise.ingestion.service.JavaSourceDiscovery;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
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
class SecurityAndReliabilityIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private ConcurrentAnalysisGuard analysisGuard;

    @Autowired
    private RetentionCleanupService cleanupService;

    @Autowired
    private JavaSourceDiscovery discovery;

    @Autowired
    private CorrelationIdFilter correlationIdFilter;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context)
                .addFilters(correlationIdFilter)
                .build();
    }

    @Test
    void healthEndpointReportsDatabaseAndOllamaChecksWithCorrelationId() throws Exception {
        mockMvc.perform(get("/api/health").header("X-Correlation-Id", "test-corr-123"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Correlation-Id", "test-corr-123"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.checks.backend").value("UP"))
                .andExpect(jsonPath("$.checks.database").value("UP"))
                .andExpect(jsonPath("$.checks.ollama").isString());
    }

    @Test
    void rejectsOversizedDiagnosisPayloadWith413AndActionableError() throws Exception {
        String hugeTrace = "x".repeat(100_050);
        String payload = """
                {
                  "repositoryId": 1,
                  "failedTestName": "com.example.Test#m",
                  "stackTrace": "%s"
                }
                """.formatted(hugeTrace);

        mockMvc.perform(post("/api/diagnoses")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.status").value(413))
                .andExpect(jsonPath("$.action").isNotEmpty());
    }

    @Test
    void preventsDuplicateConcurrentAnalysis() {
        assertThat(analysisGuard.tryAcquire("repo:42")).isTrue();
        try {
            assertThatThrownBy(() -> analysisGuard.runExclusive("repo:42", () -> "never"))
                    .isInstanceOf(ConcurrentAnalysisException.class)
                    .hasMessageContaining("already in progress");
        } finally {
            analysisGuard.release("repo:42");
        }
    }

    @Test
    void skipsSymlinkEscapesWhenSupported(@TempDir Path tempDir) throws IOException {
        Path repo = tempDir.resolve("repo");
        Path outside = tempDir.resolve("outside");
        Files.createDirectories(repo.resolve("src"));
        Files.createDirectories(outside);
        Files.writeString(repo.resolve("src/Valid.java"), "public class Valid {}");
        Path secretJava = outside.resolve("Secret.java");
        Files.writeString(secretJava, "public class Secret {}");

        try {
            Files.createSymbolicLink(repo.resolve("src/Escape.java"), secretJava);
        } catch (UnsupportedOperationException | IOException ex) {
            // Windows without Developer Mode/admin may disallow symlinks; skip symlink assertion cleanly
            return;
        }

        List<Path> discovered = discovery.discover(repo);
        assertThat(discovered).hasSize(1);
        assertThat(discovered.get(0).getFileName().toString()).isEqualTo("Valid.java");
    }

    @Test
    void cleansUpStaleTemporaryWorkspaces() throws IOException {
        Path tempRoot = Path.of(System.getProperty("java.io.tmpdir"));
        Path staleDir = Files.createDirectory(tempRoot.resolve("patchwise-copy-test-stale-" + System.nanoTime()));
        Files.writeString(staleDir.resolve("dummy.txt"), "stale");
        Files.setLastModifiedTime(staleDir, FileTime.from(Instant.now().minus(60, ChronoUnit.MINUTES)));

        RetentionCleanupService.CleanupReport report = cleanupService.runCleanup();
        assertThat(report.removedTempDirectories()).isGreaterThanOrEqualTo(1);
        assertThat(Files.exists(staleDir)).isFalse();
    }
}
