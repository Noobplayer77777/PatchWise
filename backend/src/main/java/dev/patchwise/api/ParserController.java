package dev.patchwise.api;

import dev.patchwise.parser.JavaRepoScanner;
import dev.patchwise.parser.JavaRepoScanner.RepoScanReport;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/parser")
@CrossOrigin(origins = "http://localhost:5173")
public class ParserController {

    private final JavaRepoScanner scanner;
    private final String defaultSamplePath;

    public ParserController(
            JavaRepoScanner scanner,
            @Value("${patchwise.samples.default-path:../samples/mini-calculator}") String defaultSamplePath) {
        this.scanner = scanner;
        this.defaultSamplePath = defaultSamplePath;
    }

    @GetMapping("/scan")
    public RepoScanReport scan(@RequestParam(required = false) String path) {
        Path target = Path.of(path == null || path.isBlank() ? defaultSamplePath : path);
        try {
            return scanner.scan(target);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to scan repository", ex);
        }
    }
}
