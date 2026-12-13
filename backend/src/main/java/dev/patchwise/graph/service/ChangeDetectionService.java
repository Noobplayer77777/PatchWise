package dev.patchwise.graph.service;

import dev.patchwise.ingestion.model.ParsedFile;
import dev.patchwise.ingestion.model.ParsedMethod;
import dev.patchwise.ingestion.model.ParsedType;
import dev.patchwise.ingestion.model.RepoAnalysisResult;
import dev.patchwise.ingestion.model.SourceLocation;
import dev.patchwise.ingestion.service.JavaSourceAnalyzer;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.stereotype.Service;

/**
 * Detects added, removed, and modified Java files, classes, and methods between two snapshots or Git revisions.
 */
@Service
public class ChangeDetectionService {

    private final JavaSourceAnalyzer analyzer;

    public ChangeDetectionService(JavaSourceAnalyzer analyzer) {
        this.analyzer = analyzer;
    }

    public ChangeSet detectSnapshotChanges(Path basePath, Path targetPath) throws IOException {
        Path normalizedBase = basePath.toAbsolutePath().normalize();
        Path normalizedTarget = targetPath.toAbsolutePath().normalize();

        RepoAnalysisResult baseAnalysis = analyzer.analyze(normalizedBase);
        RepoAnalysisResult targetAnalysis = analyzer.analyze(normalizedTarget);

        Map<String, ParsedFile> baseFiles = indexByPath(baseAnalysis.files());
        Map<String, ParsedFile> targetFiles = indexByPath(targetAnalysis.files());

        Set<String> allPaths = new TreeSet<>();
        allPaths.addAll(baseFiles.keySet());
        allPaths.addAll(targetFiles.keySet());

        List<String> addedFiles = new ArrayList<>();
        List<String> removedFiles = new ArrayList<>();
        List<String> modifiedFiles = new ArrayList<>();
        Set<String> changedClasses = new TreeSet<>();
        Set<String> changedMethods = new TreeSet<>();

        for (String relPath : allPaths) {
            ParsedFile baseFile = baseFiles.get(relPath);
            ParsedFile targetFile = targetFiles.get(relPath);

            if (baseFile == null) {
                addedFiles.add(relPath);
                collectAllSymbols(targetFile, changedClasses, changedMethods);
            } else if (targetFile == null) {
                removedFiles.add(relPath);
                collectAllSymbols(baseFile, changedClasses, changedMethods);
            } else {
                List<String> baseLines = readLinesSafe(normalizedBase.resolve(relPath));
                List<String> targetLines = readLinesSafe(normalizedTarget.resolve(relPath));
                if (!baseLines.equals(targetLines)) {
                    modifiedFiles.add(relPath);
                    diffParsedFile(baseFile, baseLines, targetFile, targetLines, changedClasses, changedMethods);
                }
            }
        }

        return new ChangeSet(
                addedFiles,
                removedFiles,
                modifiedFiles,
                new ArrayList<>(changedClasses),
                new ArrayList<>(changedMethods));
    }

    public ChangeSet detectGitChanges(Path repoRoot, String baseRevision, String targetRevision) throws IOException {
        Path normalizedRoot = repoRoot.toAbsolutePath().normalize();
        String diffOutput = runGitCommand(
                normalizedRoot,
                "diff", "--name-status", baseRevision, targetRevision);

        Path baseTemp = Files.createTempDirectory("patchwise-base-");
        Path targetTemp = Files.createTempDirectory("patchwise-target-");
        try {
            for (String line : diffOutput.split("\\R")) {
                if (line.isBlank()) {
                    continue;
                }
                String[] parts = line.split("\\t");
                if (parts.length < 2) {
                    continue;
                }
                String status = parts[0];
                if (status.startsWith("R") && parts.length >= 3) {
                    materializeIfJava(normalizedRoot, baseRevision, parts[1], baseTemp);
                    materializeIfJava(normalizedRoot, targetRevision, parts[2], targetTemp);
                } else if (status.startsWith("A")) {
                    materializeIfJava(normalizedRoot, targetRevision, parts[1], targetTemp);
                } else if (status.startsWith("D")) {
                    materializeIfJava(normalizedRoot, baseRevision, parts[1], baseTemp);
                } else if (status.startsWith("M")) {
                    materializeIfJava(normalizedRoot, baseRevision, parts[1], baseTemp);
                    materializeIfJava(normalizedRoot, targetRevision, parts[1], targetTemp);
                }
            }
            return detectSnapshotChanges(baseTemp, targetTemp);
        } finally {
            deleteRecursively(baseTemp);
            deleteRecursively(targetTemp);
        }
    }

    private void materializeIfJava(Path repoRoot, String revision, String relativePath, Path destRoot)
            throws IOException {
        if (!relativePath.endsWith(".java")) {
            return;
        }
        String content = runGitCommand(repoRoot, "show", revision + ":" + relativePath);
        Path targetFile = destRoot.resolve(relativePath);
        Files.createDirectories(targetFile.getParent());
        Files.writeString(targetFile, content, StandardCharsets.UTF_8);
    }

    private String runGitCommand(Path workingDir, String... args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add("git");
        for (String arg : args) {
            command.add(arg);
        }
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(workingDir.toFile());
        pb.redirectErrorStream(true);
        Process process = pb.start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        try {
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                throw new IllegalArgumentException("Git command failed (" + String.join(" ", command) + "): " + output);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while running git command", ex);
        }
        return output;
    }

    private void diffParsedFile(
            ParsedFile baseFile,
            List<String> baseLines,
            ParsedFile targetFile,
            List<String> targetLines,
            Set<String> changedClasses,
            Set<String> changedMethods) {
        Map<String, ParsedType> baseTypes = indexTypes(baseFile.types());
        Map<String, ParsedType> targetTypes = indexTypes(targetFile.types());

        Set<String> allTypeNames = new TreeSet<>();
        allTypeNames.addAll(baseTypes.keySet());
        allTypeNames.addAll(targetTypes.keySet());

        for (String typeName : allTypeNames) {
            ParsedType baseType = baseTypes.get(typeName);
            ParsedType targetType = targetTypes.get(typeName);
            if (baseType == null || targetType == null) {
                changedClasses.add(typeName);
                ParsedType present = targetType != null ? targetType : baseType;
                for (ParsedMethod m : present.methods()) {
                    changedMethods.add(typeName + "#" + m.signature());
                }
                continue;
            }

            List<String> baseTypeSlice = extractSlice(baseLines, baseType.location());
            List<String> targetTypeSlice = extractSlice(targetLines, targetType.location());
            if (!baseTypeSlice.equals(targetTypeSlice)) {
                changedClasses.add(typeName);
            }

            Map<String, ParsedMethod> baseMethods = indexMethods(baseType.methods());
            Map<String, ParsedMethod> targetMethods = indexMethods(targetType.methods());
            Set<String> allSigs = new TreeSet<>();
            allSigs.addAll(baseMethods.keySet());
            allSigs.addAll(targetMethods.keySet());

            for (String sig : allSigs) {
                ParsedMethod bm = baseMethods.get(sig);
                ParsedMethod tm = targetMethods.get(sig);
                if (bm == null || tm == null) {
                    changedMethods.add(typeName + "#" + sig);
                } else {
                    List<String> bmSlice = extractSlice(baseLines, bm.location());
                    List<String> tmSlice = extractSlice(targetLines, tm.location());
                    if (!bmSlice.equals(tmSlice)) {
                        changedMethods.add(typeName + "#" + sig);
                    }
                }
            }
        }
    }

    private void collectAllSymbols(ParsedFile file, Set<String> changedClasses, Set<String> changedMethods) {
        for (ParsedType type : file.types()) {
            changedClasses.add(type.qualifiedName());
            for (ParsedMethod method : type.methods()) {
                changedMethods.add(type.qualifiedName() + "#" + method.signature());
            }
        }
    }

    private Map<String, ParsedFile> indexByPath(List<ParsedFile> files) {
        Map<String, ParsedFile> map = new TreeMap<>();
        for (ParsedFile file : files) {
            map.put(file.relativePath(), file);
        }
        return map;
    }

    private Map<String, ParsedType> indexTypes(List<ParsedType> types) {
        Map<String, ParsedType> map = new HashMap<>();
        for (ParsedType type : types) {
            map.put(type.qualifiedName(), type);
        }
        return map;
    }

    private Map<String, ParsedMethod> indexMethods(List<ParsedMethod> methods) {
        Map<String, ParsedMethod> map = new HashMap<>();
        for (ParsedMethod method : methods) {
            map.put(method.signature(), method);
        }
        return map;
    }

    private List<String> readLinesSafe(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        return Files.readAllLines(file, StandardCharsets.UTF_8);
    }

    private List<String> extractSlice(List<String> lines, SourceLocation location) {
        if (location == null || lines.isEmpty()) {
            return List.of();
        }
        int start = Math.max(0, location.startLine() - 1);
        int end = Math.min(lines.size(), location.endLine());
        if (start >= end) {
            return List.of();
        }
        return lines.subList(start, end);
    }

    private void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var stream = Files.walk(dir)) {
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

    public record ChangeSet(
            List<String> addedFiles,
            List<String> removedFiles,
            List<String> modifiedFiles,
            List<String> changedClasses,
            List<String> changedMethods) {
    }
}
