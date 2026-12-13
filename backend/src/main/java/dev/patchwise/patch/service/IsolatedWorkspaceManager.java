package dev.patchwise.patch.service;

import dev.patchwise.patch.service.UnifiedDiffParser.FileDiff;
import dev.patchwise.patch.service.UnifiedDiffParser.Hunk;
import dev.patchwise.patch.service.UnifiedDiffParser.ParsedDiff;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Prepares isolated Git worktrees or disposable repository copies and applies validated diffs safely.
 */
@Component
public class IsolatedWorkspaceManager {

    public IsolatedWorkspace openIsolatedWorkspace(Path originalRepoRoot) throws IOException {
        Path normalizedRoot = originalRepoRoot.toAbsolutePath().normalize();
        if (!Files.isDirectory(normalizedRoot)) {
            throw new IllegalArgumentException("Repository root does not exist: " + normalizedRoot);
        }

        if (Files.exists(normalizedRoot.resolve(".git"))) {
            String statusOutput = runGit(normalizedRoot, "status", "--porcelain");
            if (!statusOutput.isBlank()) {
                throw new AmbiguousBaseException(
                        "Repository working tree is dirty; commit or stash changes before isolated verification");
            }
            String commitSha = runGit(normalizedRoot, "rev-parse", "HEAD").trim();
            Path worktreeDir = Files.createTempDirectory("patchwise-worktree-");
            // Delete the empty placeholder directory so git worktree add can create it cleanly
            Files.deleteIfExists(worktreeDir);
            runGit(normalizedRoot, "worktree", "add", "--detach", worktreeDir.toString(), commitSha);
            return new IsolatedWorkspace(normalizedRoot, worktreeDir, "GIT_WORKTREE", commitSha);
        }

        String snapshotIdentity = computeSnapshotIdentity(normalizedRoot);
        Path copyDir = Files.createTempDirectory("patchwise-copy-");
        copyRepository(normalizedRoot, copyDir);
        return new IsolatedWorkspace(normalizedRoot, copyDir, "DISPOSABLE_COPY", snapshotIdentity);
    }

    public void applyDiff(IsolatedWorkspace workspace, ParsedDiff diff) throws IOException {
        Path isolatedRoot = workspace.isolatedRoot().toAbsolutePath().normalize();
        for (FileDiff fileDiff : diff.fileDiffs()) {
            Path targetFile = isolatedRoot.resolve(fileDiff.relativePath()).normalize();
            if (!targetFile.startsWith(isolatedRoot)) {
                throw new InvalidPatchException("Patch target escapes isolated workspace: " + fileDiff.relativePath());
            }
            if (!Files.isRegularFile(targetFile)) {
                throw new PatchApplicationException("Target file not found in isolated workspace: " + fileDiff.relativePath());
            }

            String rawContent = Files.readString(targetFile, StandardCharsets.UTF_8);
            String lineSep = rawContent.contains("\r\n") ? "\r\n" : "\n";
            List<String> lines = new ArrayList<>(List.of(rawContent.replace("\r\n", "\n").split("\n", -1)));

            int offset = 0;
            for (Hunk hunk : fileDiff.hunks()) {
                int startIndex = Math.max(0, hunk.oldStart() - 1 + offset);
                int cursor = startIndex;
                List<String> replacement = new ArrayList<>();
                int removedOrContextCount = 0;

                for (String hl : hunk.lines()) {
                    if (hl.startsWith(" ")) {
                        String expected = hl.substring(1);
                        if (cursor >= lines.size() || !lines.get(cursor).equals(expected)) {
                            throw new PatchApplicationException(
                                    "Context mismatch applying hunk to " + fileDiff.relativePath()
                                            + " at line " + (cursor + 1));
                        }
                        replacement.add(expected);
                        cursor++;
                        removedOrContextCount++;
                    } else if (hl.startsWith("-")) {
                        String expected = hl.substring(1);
                        if (cursor >= lines.size() || !lines.get(cursor).equals(expected)) {
                            throw new PatchApplicationException(
                                    "Removal mismatch applying hunk to " + fileDiff.relativePath()
                                            + " at line " + (cursor + 1));
                        }
                        cursor++;
                        removedOrContextCount++;
                    } else if (hl.startsWith("+")) {
                        replacement.add(hl.substring(1));
                    }
                }

                lines.subList(startIndex, startIndex + removedOrContextCount).clear();
                lines.addAll(startIndex, replacement);
                offset += replacement.size() - removedOrContextCount;
            }

            Files.writeString(targetFile, String.join(lineSep, lines), StandardCharsets.UTF_8);
        }
    }

    private String computeSnapshotIdentity(Path root) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var stream = Files.walk(root)) {
                List<Path> files = stream
                        .filter(Files::isRegularFile)
                        .filter(p -> !isIgnoredForCopy(root.relativize(p)))
                        .sorted()
                        .toList();
                for (Path file : files) {
                    digest.update(root.relativize(file).toString().replace('\\', '/').getBytes(StandardCharsets.UTF_8));
                    digest.update(Files.readAllBytes(file));
                }
            }
            return "snapshot:" + HexFormat.of().formatHex(digest.digest()).substring(0, 16);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private void copyRepository(Path source, Path target) throws IOException {
        try (var stream = Files.walk(source)) {
            for (Path src : stream.toList()) {
                Path rel = source.relativize(src);
                if (!rel.toString().isEmpty() && isIgnoredForCopy(rel)) {
                    continue;
                }
                Path dest = target.resolve(rel);
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(src, dest);
                }
            }
        }
    }

    private boolean isIgnoredForCopy(Path rel) {
        String normalized = rel.toString().replace('\\', '/');
        return normalized.equals(".git") || normalized.startsWith(".git/")
                || normalized.equals("target") || normalized.startsWith("target/")
                || normalized.equals("build") || normalized.startsWith("build/");
    }

    private static String runGit(Path workingDir, String... args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workingDir.toFile());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            int exit = p.waitFor();
            if (exit != 0) {
                throw new IllegalStateException("Git command failed (" + String.join(" ", command) + "): " + output);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted running git command", ex);
        }
        return output;
    }

    public static final class IsolatedWorkspace implements AutoCloseable {
        private final Path originalRoot;
        private final Path isolatedRoot;
        private final String isolationMode;
        private final String baseIdentity;

        public IsolatedWorkspace(Path originalRoot, Path isolatedRoot, String isolationMode, String baseIdentity) {
            this.originalRoot = originalRoot;
            this.isolatedRoot = isolatedRoot;
            this.isolationMode = isolationMode;
            this.baseIdentity = baseIdentity;
        }

        public Path originalRoot() {
            return originalRoot;
        }

        public Path isolatedRoot() {
            return isolatedRoot;
        }

        public String isolationMode() {
            return isolationMode;
        }

        public String baseIdentity() {
            return baseIdentity;
        }

        @Override
        public void close() throws IOException {
            if ("GIT_WORKTREE".equals(isolationMode)) {
                try {
                    runGit(originalRoot, "worktree", "remove", "--force", isolatedRoot.toString());
                } catch (Exception ignored) {
                    // fall back to recursive delete
                }
            }
            if (Files.exists(isolatedRoot)) {
                try (var stream = Files.walk(isolatedRoot)) {
                    stream.sorted(Comparator.reverseOrder())
                            .forEach(path -> {
                                try {
                                    Files.deleteIfExists(path);
                                } catch (IOException ignored) {
                                    // best-effort cleanup
                                }
                            });
                }
            }
        }
    }
}
