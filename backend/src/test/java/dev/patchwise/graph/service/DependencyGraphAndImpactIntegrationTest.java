package dev.patchwise.graph.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.EdgeRelationship;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.graph.model.TraversalAlgorithm;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactQuery;
import dev.patchwise.graph.service.ImpactAnalysisService.ImpactReport;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryIngestionService;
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
class DependencyGraphAndImpactIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private RepositoryIngestionService ingestionService;

    @Autowired
    private DependencyGraphService graphService;

    @Autowired
    private ImpactAnalysisService impactService;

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
    void analyzesGraphPersistsEdgesDetectsCyclesAndExcludesUnrelatedModules() throws Exception {
        Path orderRepo = Path.of("..", "samples", "order-platform").toAbsolutePath().normalize();
        RepositoryView ingested = ingestionService.ingest(orderRepo);
        createdRepositoryIds.add(ingested.id());

        mockMvc.perform(post("/api/repositories/{id}/analyze", ingested.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.repositoryId").value(ingested.id()))
                .andExpect(jsonPath("$.stats.nodeCount").isNumber())
                .andExpect(jsonPath("$.stats.edgeCount").isNumber())
                .andExpect(jsonPath("$.stats.cycleCount").isNumber());

        DependencyGraph graph1 = graphService.getGraph(ingested.id());
        DependencyGraph graph2 = graphService.getGraph(ingested.id());
        assertThat(graph1).isEqualTo(graph2);

        assertThat(graph1.nodes()).extracting(n -> n.kind())
                .contains(NodeKind.REPOSITORY, NodeKind.FILE, NodeKind.TYPE, NodeKind.METHOD, NodeKind.TEST);
        assertThat(graph1.edges()).extracting(e -> e.relationship())
                .contains(
                        EdgeRelationship.CONTAINS,
                        EdgeRelationship.IMPORTS,
                        EdgeRelationship.IMPLEMENTS,
                        EdgeRelationship.REFERENCES_TYPE,
                        EdgeRelationship.CALLS);
        assertThat(graph1.cycles()).isNotEmpty();

        mockMvc.perform(get("/api/repositories/{id}/graph", ingested.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodes.length()").value(graph1.nodes().size()))
                .andExpect(jsonPath("$.edges.length()").value(graph1.edges().size()));

        String impactPayload = """
                {
                  "changedSymbols": ["com.example.orders.domain.Money#Money scale(int percent)"],
                  "algorithm": "BFS",
                  "direction": "REVERSE"
                }
                """;

        mockMvc.perform(post("/api/repositories/{id}/impact", ingested.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(impactPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.riskIndicators.affectedSymbolCount").isNumber())
                .andExpect(jsonPath("$.riskIndicators.affectedTestCount").value(1));

        ImpactReport report = impactService.analyzeImpact(
                ingested.id(),
                new ImpactQuery(
                        List.of("com.example.orders.domain.Money#Money scale(int percent)"),
                        null, null, null, null,
                        TraversalAlgorithm.BFS, null, null));

        assertThat(report.affectedFiles())
                .contains(
                        "src/main/java/com/example/orders/domain/Money.java",
                        "src/main/java/com/example/orders/domain/PercentageDiscount.java",
                        "src/main/java/com/example/orders/service/OrderService.java",
                        "src/test/java/com/example/orders/OrderServiceTest.java")
                .doesNotContain("src/main/java/com/example/unrelated/HealthPing.java");
    }

    @Test
    void detectsSnapshotChangesIncludingDeletedFiles(@TempDir Path tempDir) throws IOException {
        Path base = tempDir.resolve("base");
        Path target = tempDir.resolve("target");

        writeFile(base.resolve("src/Core.java"), "package p; public class Core { public int val() { return 1; } }");
        writeFile(base.resolve("src/Caller.java"), "package p; public class Caller { public int use(Core c) { return c.val(); } }");
        writeFile(base.resolve("src/Legacy.java"), "package p; public class Legacy {}");
        writeFile(base.resolve("src/Unrelated.java"), "package p; public class Unrelated {}");

        writeFile(target.resolve("src/Core.java"), "package p; public class Core { public int val() { return 2; } }");
        writeFile(target.resolve("src/Caller.java"), "package p; public class Caller { public int use(Core c) { return c.val(); } }");
        writeFile(target.resolve("src/Added.java"), "package p; public class Added {}");
        writeFile(target.resolve("src/Unrelated.java"), "package p; public class Unrelated {}");

        RepositoryView ingested = ingestionService.ingest(base);
        createdRepositoryIds.add(ingested.id());
        graphService.analyzeAndPersist(ingested.id());

        ImpactReport report = impactService.analyzeImpact(
                ingested.id(),
                new ImpactQuery(
                        null,
                        base.toString(),
                        target.toString(),
                        null,
                        null,
                        TraversalAlgorithm.BFS,
                        null,
                        null));

        assertThat(report.changeSet().addedFiles()).containsExactly("src/Added.java");
        assertThat(report.changeSet().removedFiles()).containsExactly("src/Legacy.java");
        assertThat(report.changeSet().modifiedFiles()).containsExactly("src/Core.java");
        assertThat(report.affectedFiles())
                .contains("src/Core.java", "src/Caller.java", "src/Legacy.java", "src/Added.java")
                .doesNotContain("src/Unrelated.java");
    }

    @Test
    void detectsGitRevisionChanges(@TempDir Path gitRepo) throws Exception {
        writeFile(gitRepo.resolve("src/Alpha.java"), "package g; public class Alpha { public int v() { return 1; } }");
        writeFile(gitRepo.resolve("src/Beta.java"), "package g; public class Beta { public int call(Alpha a) { return a.v(); } }");
        writeFile(gitRepo.resolve("src/Other.java"), "package g; public class Other {}");

        runGit(gitRepo, "init");
        runGit(gitRepo, "config", "user.name", "Patchwise Test");
        runGit(gitRepo, "config", "user.email", "test@patchwise.dev");
        runGit(gitRepo, "add", ".");
        runGit(gitRepo, "commit", "-m", "base");
        String baseRev = runGit(gitRepo, "rev-parse", "HEAD").trim();

        writeFile(gitRepo.resolve("src/Alpha.java"), "package g; public class Alpha { public int v() { return 42; } }");
        runGit(gitRepo, "add", ".");
        runGit(gitRepo, "commit", "-m", "update Alpha");
        String targetRev = runGit(gitRepo, "rev-parse", "HEAD").trim();

        RepositoryView ingested = ingestionService.ingest(gitRepo);
        createdRepositoryIds.add(ingested.id());
        graphService.analyzeAndPersist(ingested.id());

        ImpactReport report = impactService.analyzeImpact(
                ingested.id(),
                new ImpactQuery(
                        null, null, null,
                        baseRev, targetRev,
                        TraversalAlgorithm.DFS, null, null));

        assertThat(report.changeSet().modifiedFiles()).containsExactly("src/Alpha.java");
        assertThat(report.affectedFiles())
                .contains("src/Alpha.java", "src/Beta.java")
                .doesNotContain("src/Other.java");
    }

    private void writeFile(Path path, String content) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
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
}
