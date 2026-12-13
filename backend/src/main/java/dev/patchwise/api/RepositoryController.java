package dev.patchwise.api;

import dev.patchwise.ingestion.service.RepositoryIngestionService;
import dev.patchwise.ingestion.service.RepositoryIngestionService.RepositorySymbolsView;
import dev.patchwise.ingestion.service.RepositoryIngestionService.RepositoryView;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import java.io.IOException;
import java.nio.file.Path;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/repositories")
@CrossOrigin(origins = "http://localhost:5173")
public class RepositoryController {

    private final RepositoryIngestionService ingestionService;

    public RepositoryController(RepositoryIngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    @PostMapping("/ingest")
    public RepositoryView ingest(@RequestBody(required = false) IngestRepositoryRequest request) {
        if (request == null || request.path() == null || request.path().isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Repository path is required");
        }
        try {
            return ingestionService.ingest(Path.of(request.path().trim()));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to ingest repository", ex);
        }
    }

    @GetMapping("/{id}")
    public RepositoryView getRepository(@PathVariable Long id) {
        try {
            return ingestionService.getRepository(id);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    @GetMapping("/{id}/symbols")
    public RepositorySymbolsView getRepositorySymbols(@PathVariable Long id) {
        try {
            return ingestionService.getRepositorySymbols(id);
        } catch (RepositoryNotFoundException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, ex.getMessage(), ex);
        }
    }

    public record IngestRepositoryRequest(String path) {
    }
}
