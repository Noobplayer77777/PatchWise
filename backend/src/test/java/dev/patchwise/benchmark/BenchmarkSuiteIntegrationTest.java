package dev.patchwise.benchmark;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.patchwise.benchmark.BenchmarkService.BenchmarkCaseResult;
import dev.patchwise.benchmark.BenchmarkService.BenchmarkReport;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

@SpringBootTest
class BenchmarkSuiteIntegrationTest {

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private BenchmarkService benchmarkService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @Test
    void runsBoundedBenchmarkSuiteAndExportsReport() throws Exception {
        BenchmarkReport report = benchmarkService.runBenchmarks(
                Path.of("..", "samples", "benchmark-suite", "benchmark-config.json"),
                true);

        assertThat(report.benchmarkVersion()).isEqualTo("1.0.0");
        assertThat(report.cases()).hasSize(4);

        for (BenchmarkCaseResult c : report.cases()) {
            System.out.printf(
                    "BENCHMARK case=%s files=%d nodes=%d edges=%d parseMs=%d throughput=%.2f/s graphMs=%d "
                            + "impactP=%.2f impactR=%.2f selP=%.2f selR=%.2f red=%.2f%% selExecMs=%s fullExecMs=%s diagMs=%s heapMb=%d%n",
                    c.id(), c.totalFiles(), c.graphNodes(), c.graphEdges(),
                    c.parsingTimeMs(), c.parsingThroughputFilesPerSec(), c.graphConstructionTimeMs(),
                    c.impactPrecision(), c.impactRecall(),
                    c.testSelectionPrecision(), c.testSelectionRecall(), c.testReductionPercent(),
                    c.selectedSuiteDurationMs(), c.fullSuiteDurationMs(), c.diagnosisLatencyMs(), c.heapUsedMb());
        }

        BenchmarkCaseResult billing = report.cases().stream()
                .filter(c -> c.id().equals("billing-service"))
                .findFirst()
                .orElseThrow();
        assertThat(billing.impactRecall()).isEqualTo(1.0);
        assertThat(billing.testSelectionRecall()).isEqualTo(1.0);
        assertThat(billing.testReductionPercent()).isEqualTo(25.0);
        assertThat(billing.diagnosisLatencyMs()).isNotNull();

        mockMvc.perform(post("/api/benchmarks/run?runMavenExecution=false"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cases.length()").value(4));

        mockMvc.perform(get("/api/benchmarks/export"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"patchwise-benchmark-report.json\""))
                .andExpect(jsonPath("$.benchmarkVersion").value("1.0.0"));
    }
}
