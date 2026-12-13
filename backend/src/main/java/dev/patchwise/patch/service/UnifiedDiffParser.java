package dev.patchwise.patch.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Parses and validates unified diffs, rejecting binary, malformed, absolute-path, or path-traversal patches.
 */
@Component
public class UnifiedDiffParser {

    private static final Pattern HUNK_HEADER = Pattern.compile(
            "^@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@.*$");

    public ParsedDiff parseAndValidate(String patchText, Path repositoryRoot) {
        if (patchText == null || patchText.isBlank()) {
            throw new InvalidPatchException("Patch text must not be empty");
        }
        String normalizedText = patchText.replace("\r\n", "\n");
        String[] lines = normalizedText.split("\n", -1);

        List<FileDiff> fileDiffs = new ArrayList<>();
        int linesAdded = 0;
        int linesRemoved = 0;
        int hunkCount = 0;

        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            if (line.startsWith("GIT binary patch") || line.startsWith("Binary files ")) {
                throw new InvalidPatchException("Binary patches are not allowed");
            }
            if (line.startsWith("diff --git ") || line.startsWith("index ")) {
                i++;
                continue;
            }
            if (!line.startsWith("--- ")) {
                if (line.isBlank()) {
                    i++;
                    continue;
                }
                if (line.startsWith("+++ ") || line.startsWith("@@ ")) {
                    throw new InvalidPatchException("Malformed unified diff: unexpected line '" + line + "'");
                }
                i++;
                continue;
            }

            String oldPathRaw = line.substring(4).trim();
            if (i + 1 >= lines.length || !lines[i + 1].startsWith("+++ ")) {
                throw new InvalidPatchException("Malformed unified diff: missing +++ header after " + line);
            }
            String newPathRaw = lines[i + 1].substring(4).trim();
            i += 2;

            String relativePath = resolveSafeRelativePath(oldPathRaw, newPathRaw, repositoryRoot);

            List<Hunk> hunks = new ArrayList<>();
            while (i < lines.length && !lines[i].startsWith("--- ") && !lines[i].startsWith("diff --git ")) {
                String current = lines[i];
                if (current.startsWith("GIT binary patch") || current.startsWith("Binary files ")) {
                    throw new InvalidPatchException("Binary patches are not allowed");
                }
                if (current.isEmpty() && i == lines.length - 1) {
                    i++;
                    break;
                }
                Matcher hunkMatcher = HUNK_HEADER.matcher(current);
                if (!hunkMatcher.matches()) {
                    throw new InvalidPatchException("Malformed unified diff hunk header: '" + current + "'");
                }

                int oldStart = Integer.parseInt(hunkMatcher.group(1));
                int oldCount = hunkMatcher.group(2) != null ? Integer.parseInt(hunkMatcher.group(2)) : 1;
                int newStart = Integer.parseInt(hunkMatcher.group(3));
                int newCount = hunkMatcher.group(4) != null ? Integer.parseInt(hunkMatcher.group(4)) : 1;
                i++;

                List<String> hunkLines = new ArrayList<>();
                int seenOld = 0;
                int seenNew = 0;
                while (i < lines.length && (seenOld < oldCount || seenNew < newCount)) {
                    String hl = lines[i];
                    if (hl.startsWith("--- ") || hl.startsWith("+++ ") || hl.startsWith("@@ ")
                            || hl.startsWith("diff --git ")) {
                        break;
                    }
                    if (hl.startsWith("\\ No newline at end of file")) {
                        i++;
                        continue;
                    }
                    if (hl.startsWith(" ") || hl.isEmpty()) {
                        seenOld++;
                        seenNew++;
                        hunkLines.add(hl.isEmpty() ? " " : hl);
                    } else if (hl.startsWith("-")) {
                        seenOld++;
                        linesRemoved++;
                        hunkLines.add(hl);
                    } else if (hl.startsWith("+")) {
                        seenNew++;
                        linesAdded++;
                        hunkLines.add(hl);
                    } else {
                        throw new InvalidPatchException("Malformed unified diff line inside hunk: '" + hl + "'");
                    }
                    i++;
                }

                if (seenOld != oldCount || seenNew != newCount) {
                    throw new InvalidPatchException(
                            "Malformed unified diff: hunk line counts do not match header (" + current + ")");
                }
                hunks.add(new Hunk(oldStart, oldCount, newStart, newCount, hunkLines));
                hunkCount++;
            }

            if (hunks.isEmpty()) {
                throw new InvalidPatchException("Unified diff for " + relativePath + " contains no hunks");
            }
            fileDiffs.add(new FileDiff(relativePath, hunks));
        }

        if (fileDiffs.isEmpty() || (linesAdded == 0 && linesRemoved == 0)) {
            throw new InvalidPatchException("Unified diff contains no valid file hunks or line changes");
        }

        Set<String> changedFiles = new TreeSet<>();
        for (FileDiff fd : fileDiffs) {
            changedFiles.add(fd.relativePath());
        }

        return new ParsedDiff(fileDiffs, new ArrayList<>(changedFiles), linesAdded, linesRemoved, hunkCount);
    }

    private String resolveSafeRelativePath(String oldRaw, String newRaw, Path repositoryRoot) {
        String candidate = newRaw.equals("/dev/null") ? oldRaw : newRaw;
        if (candidate.equals("/dev/null")) {
            throw new InvalidPatchException("Patch cannot have /dev/null for both old and new paths");
        }
        if (candidate.startsWith("a/") || candidate.startsWith("b/")) {
            candidate = candidate.substring(2);
        }

        String normalizedSeparators = candidate.replace('\\', '/');
        if (normalizedSeparators.startsWith("/")
                || normalizedSeparators.matches("^[A-Za-z]:/.*")
                || normalizedSeparators.startsWith("//")) {
            throw new InvalidPatchException("Absolute file paths are not allowed in patches: " + candidate);
        }

        for (String segment : normalizedSeparators.split("/")) {
            if (segment.equals("..")) {
                throw new InvalidPatchException("Path traversal ('..') is not allowed in patches: " + candidate);
            }
        }

        if (repositoryRoot != null) {
            Path normalizedRoot = repositoryRoot.toAbsolutePath().normalize();
            Path resolved = normalizedRoot.resolve(normalizedSeparators).normalize();
            if (!resolved.startsWith(normalizedRoot)) {
                throw new InvalidPatchException("Patch target escapes repository root: " + candidate);
            }
            if (!oldRaw.equals("/dev/null") && !Files.isRegularFile(resolved)) {
                throw new InvalidPatchException("Patch targets non-existent repository file: " + normalizedSeparators);
            }
        }

        return normalizedSeparators;
    }

    public record ParsedDiff(
            List<FileDiff> fileDiffs,
            List<String> changedFiles,
            int linesAdded,
            int linesRemoved,
            int hunkCount) {
    }

    public record FileDiff(
            String relativePath,
            List<Hunk> hunks) {
    }

    public record Hunk(
            int oldStart,
            int oldCount,
            int newStart,
            int newCount,
            List<String> lines) {
    }
}
