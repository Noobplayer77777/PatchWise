package dev.patchwise.parser;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.stereotype.Service;

/**
 * Scans a Java repository directory with JavaParser and extracts files, types, methods, and imports.
 */
@Service
public class JavaRepoScanner {

    private final JavaParser javaParser;

    public JavaRepoScanner() {
        ParserConfiguration config = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
        this.javaParser = new JavaParser(config);
    }

    public RepoScanReport scan(Path rootDirectory) throws IOException {
        Path normalizedRoot = rootDirectory.toAbsolutePath().normalize();
        if (!Files.exists(normalizedRoot) || !Files.isDirectory(normalizedRoot)) {
            throw new IllegalArgumentException("Repository path does not exist or is not a directory: " + normalizedRoot);
        }

        List<Path> javaFiles;
        try (Stream<Path> walk = Files.walk(normalizedRoot)) {
            javaFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".java"))
                    .sorted(Comparator.naturalOrder())
                    .toList();
        }

        List<ScannedFile> files = new ArrayList<>();
        List<String> parseErrors = new ArrayList<>();
        int totalTypes = 0;
        int totalMethods = 0;
        int totalImports = 0;

        for (Path file : javaFiles) {
            String relativePath = normalizedRoot.relativize(file).toString().replace('\\', '/');
            ParseResult<CompilationUnit> result = javaParser.parse(file);
            if (!result.isSuccessful() || result.getResult().isEmpty()) {
                parseErrors.add(relativePath + ": " + result.getProblems());
                continue;
            }

            CompilationUnit cu = result.getResult().get();
            String packageName = cu.getPackageDeclaration()
                    .map(pd -> pd.getNameAsString())
                    .orElse("");

            List<String> imports = cu.getImports().stream()
                    .map(ImportDeclaration::getNameAsString)
                    .toList();

            List<ScannedType> types = cu.getTypes().stream()
                    .map(this::toScannedType)
                    .toList();

            totalImports += imports.size();
            totalTypes += types.size();
            totalMethods += types.stream().mapToInt(t -> t.methods().size()).sum();

            files.add(new ScannedFile(relativePath, packageName, imports, types));
        }

        return new RepoScanReport(
                normalizedRoot.toString(),
                files.size(),
                totalTypes,
                totalMethods,
                totalImports,
                files,
                parseErrors);
    }

    private ScannedType toScannedType(TypeDeclaration<?> type) {
        String kind = switch (type) {
            case ClassOrInterfaceDeclaration c -> c.isInterface() ? "interface" : "class";
            case EnumDeclaration ignored -> "enum";
            case RecordDeclaration ignored -> "record";
            default -> "annotation";
        };

        List<String> methods = type.getMethods().stream()
                .map(MethodDeclaration::getDeclarationAsString)
                .toList();

        return new ScannedType(type.getNameAsString(), kind, methods);
    }

    public record RepoScanReport(
            String rootPath,
            int totalFiles,
            int totalTypes,
            int totalMethods,
            int totalImports,
            List<ScannedFile> files,
            List<String> parseErrors) {
    }

    public record ScannedFile(
            String relativePath,
            String packageName,
            List<String> imports,
            List<ScannedType> types) {
    }

    public record ScannedType(
            String name,
            String kind,
            List<String> methods) {
    }
}
