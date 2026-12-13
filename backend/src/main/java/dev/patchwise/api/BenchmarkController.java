package dev.patchwise.api;

import dev.patchwise.benchmark.BenchmarkService;
import dev.patchwise.benchmark.BenchmarkService.BenchmarkReport;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/benchmarks")
public class BenchmarkController {

    private static final String DEFAULT_CONFIG_PATH = "../samples/benchmark-suite/benchmark-config.json";

    private final BenchmarkService benchmarkService;

    public BenchmarkController(BenchmarkService benchmarkService) {
        this.benchmarkService = benchmarkService;
    }

    @PostMapping("/run")
    public BenchmarkReport run(
            @RequestParam(defaultValue = DEFAULT_CONFIG_PATH) String configPath,
            @RequestParam(defaultValue = "false") boolean runMavenExecution) {
        try {
            return benchmarkService.runBenchmarks(Path.of(configPath), runMavenExecution);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Failed to run benchmark suite: " + ex.getMessage(), ex);
        }
    }

    @GetMapping("/export")
    public ResponseEntity<BenchmarkReport> export() {
        BenchmarkReport last = benchmarkService.getLastReport();
        if (last == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No benchmark report available yet; run POST /api/benchmarks/run first");
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"patchwise-benchmark-report.json\"")
                .contentType(MediaType.APPLICATION_JSON)
                .body(last);
    }
}
