package dev.patchwise.ingestion.service;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Recursively discovers Java source files while ignoring VCS, build, dependency, and generated directories.
 */
@Component
public class JavaSourceDiscovery {

    private static final Set<String> IGNORED_DIRECTORIES = Set.of(
            ".git",
            "build",
            "target",
            "node_modules",
            "out",
            ".gradle",
            ".idea",
            "generated",
            "generated-sources",
            "generated-test-sources",
            "apt_generated",
            "ksp");

    public List<Path> discover(Path rootDirectory) throws IOException {
        Path normalizedRoot = rootDirectory.toAbsolutePath().normalize();
        if (!Files.exists(normalizedRoot) || !Files.isDirectory(normalizedRoot)) {
            throw new IllegalArgumentException("Repository path does not exist or is not a directory: " + normalizedRoot);
        }

        List<Path> discovered = new ArrayList<>();
        Files.walkFileTree(normalizedRoot, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                if (!dir.equals(normalizedRoot)) {
                    String dirName = dir.getFileName().toString().toLowerCase();
                    if (IGNORED_DIRECTORIES.contains(dirName) || dirName.startsWith("generated")) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (attrs.isRegularFile() && isSupportedJavaFile(file)) {
                    discovered.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });

        discovered.sort(Comparator.naturalOrder());
        return discovered;
    }

    private boolean isSupportedJavaFile(Path file) {
        String fileName = file.getFileName().toString();
        return fileName.endsWith(".java") && !fileName.endsWith("_.java");
    }
}
