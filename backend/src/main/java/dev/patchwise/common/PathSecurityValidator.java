package dev.patchwise.common;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.stereotype.Component;

/**
 * Validates local repository paths and prevents symlink escapes or path traversal.
 */
@Component
public class PathSecurityValidator {

    public Path validateDirectory(Path rawPath) throws IOException {
        if (rawPath == null) {
            throw new PathSecurityException("Repository path must not be null");
        }
        Path normalized = rawPath.toAbsolutePath().normalize();
        if (!Files.exists(normalized) || !Files.isDirectory(normalized)) {
            throw new IllegalArgumentException("Repository path does not exist or is not a directory: " + normalized);
        }
        if (Files.isSymbolicLink(normalized)) {
            throw new PathSecurityException("Symbolic link repository roots are not allowed: " + normalized);
        }
        return normalized.toRealPath();
    }

    public boolean isSafeChild(Path realRoot, Path candidate) {
        try {
            if (Files.isSymbolicLink(candidate)) {
                return false;
            }
            return candidate.toRealPath().startsWith(realRoot);
        } catch (IOException ex) {
            return false;
        }
    }
}
