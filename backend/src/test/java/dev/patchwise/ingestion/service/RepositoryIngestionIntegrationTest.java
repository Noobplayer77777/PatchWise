package dev.patchwise.ingestion.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.patchwise.ingestion.model.ParseStatus;
import dev.patchwise.ingestion.persistence.CodeTypeJpaRepository;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.persistence.SourceFileJpaRepository;
import dev.patchwise.ingestion.service.RepositoryIngestionService.RepositoryView;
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
class RepositoryIngestionIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RepositoryIngestionService ingestionService;

    @Autowired
    private RepositoryJpaRepository repositoryJpaRepository;

    @Autowired
    private SourceFileJpaRepository sourceFileJpaRepository;

    @Autowired
    private CodeTypeJpaRepository codeTypeJpaRepository;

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
    void ingestsPersistsAndServesRepositoryAndSymbolsViaApi() throws Exception {
        String samplePath = Path.of("..", "samples", "inventory-service").toAbsolutePath().normalize().toString();
        String payload = "{\"path\":\"" + samplePath.replace("\\", "\\\\") + "\"}";

        String responseBody = mockMvc.perform(post("/api/repositories/ingest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.name").value("inventory-service"))
                .andExpect(jsonPath("$.stats.totalFiles").value(4))
                .andExpect(jsonPath("$.stats.parsedFiles").value(4))
                .andExpect(jsonPath("$.stats.failedFiles").value(0))
                .andExpect(jsonPath("$.stats.totalTypes").value(5))
                .andExpect(jsonPath("$.stats.totalMethods").value(8))
                .andExpect(jsonPath("$.stats.totalFields").value(7))
                .andExpect(jsonPath("$.stats.totalImports").value(9))
                .andReturn()
                .getResponse()
                .getContentAsString();

        long repoId = extractId(responseBody);
        createdRepositoryIds.add(repoId);

        assertThat(sourceFileJpaRepository.findByRepositoryIdOrderByRelativePathAsc(repoId)).hasSize(4);
        assertThat(codeTypeJpaRepository.findBySourceFileRepositoryIdOrderByQualifiedNameAsc(repoId)).hasSize(5);

        mockMvc.perform(get("/api/repositories/{id}", repoId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(repoId))
                .andExpect(jsonPath("$.files.length()").value(4));

        mockMvc.perform(get("/api/repositories/{id}/symbols", repoId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositoryId").value(repoId))
                .andExpect(jsonPath("$.types.length()").value(5))
                .andExpect(jsonPath("$.imports.length()").value(9));
    }

    @Test
    void handlesDuplicateScansWithoutCreatingDuplicateRepositories(@TempDir Path tempDir) throws IOException {
        Path sourceFile = tempDir.resolve("src/Alpha.java");
        Files.createDirectories(sourceFile.getParent());
        Files.writeString(sourceFile, "package demo; public class Alpha { int count; }");

        RepositoryView first = ingestionService.ingest(tempDir);
        createdRepositoryIds.add(first.id());
        assertThat(first.stats().totalFiles()).isEqualTo(1);
        assertThat(first.stats().totalTypes()).isEqualTo(1);

        Path secondFile = tempDir.resolve("src/Beta.java");
        Files.writeString(secondFile, "package demo; public interface Beta { void run(); }");

        RepositoryView second = ingestionService.ingest(tempDir);
        assertThat(second.id()).isEqualTo(first.id());
        assertThat(second.stats().totalFiles()).isEqualTo(2);
        assertThat(second.stats().totalTypes()).isEqualTo(2);
        assertThat(sourceFileJpaRepository.findByRepositoryIdOrderByRelativePathAsc(first.id())).hasSize(2);
    }

    @Test
    void persistsFailedStatusForMalformedFilesAndHandlesEmptyRepo(@TempDir Path tempDir) throws IOException {
        Path emptyDir = tempDir.resolve("empty-repo");
        Files.createDirectories(emptyDir);
        RepositoryView emptyView = ingestionService.ingest(emptyDir);
        createdRepositoryIds.add(emptyView.id());
        assertThat(emptyView.stats().totalFiles()).isZero();

        Path brokenDir = tempDir.resolve("broken-repo");
        Files.createDirectories(brokenDir.resolve("src"));
        Files.writeString(brokenDir.resolve("src/Broken.java"), "public class Broken {");
        RepositoryView brokenView = ingestionService.ingest(brokenDir);
        createdRepositoryIds.add(brokenView.id());

        assertThat(brokenView.stats().totalFiles()).isEqualTo(1);
        assertThat(brokenView.stats().failedFiles()).isEqualTo(1);
        assertThat(brokenView.files().get(0).parseStatus()).isEqualTo(ParseStatus.FAILED);
        assertThat(brokenView.files().get(0).errorMessage()).isNotBlank();
    }

    @Test
    void returns400OnMissingPathAnd404OnUnknownRepository() throws Exception {
        mockMvc.perform(post("/api/repositories/ingest")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"path\":\"\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(get("/api/repositories/999999"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/api/repositories/999999/symbols"))
                .andExpect(status().isNotFound());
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
