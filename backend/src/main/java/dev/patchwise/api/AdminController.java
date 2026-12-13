package dev.patchwise.api;

import dev.patchwise.common.RetentionCleanupService;
import dev.patchwise.common.RetentionCleanupService.CleanupReport;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final RetentionCleanupService cleanupService;

    public AdminController(RetentionCleanupService cleanupService) {
        this.cleanupService = cleanupService;
    }

    @PostMapping("/cleanup")
    public CleanupReport cleanup() {
        try {
            return cleanupService.runCleanup();
        } catch (IOException ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Cleanup failed", ex);
        }
    }
}
