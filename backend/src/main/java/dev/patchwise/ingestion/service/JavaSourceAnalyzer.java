package dev.patchwise.ingestion.service;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.Modifier;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import dev.patchwise.ingestion.model.ParseStatus;
import dev.patchwise.ingestion.model.ParsedField;
import dev.patchwise.ingestion.model.ParsedFile;
import dev.patchwise.ingestion.model.ParsedImport;
import dev.patchwise.ingestion.model.ParsedMethod;
import dev.patchwise.ingestion.model.ParsedType;
import dev.patchwise.ingestion.model.RepoAnalysisResult;
import dev.patchwise.ingestion.model.SourceLocation;
import dev.patchwise.ingestion.model.TypeKind;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/**
 * Analyzes a Java repository with JavaParser into typed domain models, isolating syntax errors per file.
 */
@Service
public class JavaSourceAnalyzer {

    private final JavaSourceDiscovery discovery;
    private final JavaParser javaParser;

    public JavaSourceAnalyzer(JavaSourceDiscovery discovery) {
        this.discovery = discovery;
        ParserConfiguration config = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
        this.javaParser = new JavaParser(config);
    }

    public RepoAnalysisResult analyze(Path rootDirectory) throws IOException {
        Path normalizedRoot = rootDirectory.toAbsolutePath().normalize();
        List<Path> javaFiles = discovery.discover(normalizedRoot);
        Path realRoot = normalizedRoot.toRealPath();

        List<ParsedFile> parsedFiles = new ArrayList<>(javaFiles.size());
        int parsedCount = 0;
        int failedCount = 0;
        int totalTypes = 0;
        int totalMethods = 0;
        int totalFields = 0;
        int totalImports = 0;

        for (Path file : javaFiles) {
            String relativePath = realRoot.relativize(file).toString().replace('\\', '/');
            ParsedFile parsed = parseFile(file, relativePath);
            parsedFiles.add(parsed);

            if (parsed.status() == ParseStatus.PARSED) {
                parsedCount++;
                totalImports += parsed.imports().size();
                totalTypes += parsed.types().size();
                totalMethods += parsed.types().stream().mapToInt(t -> t.methods().size()).sum();
                totalFields += parsed.types().stream().mapToInt(t -> t.fields().size()).sum();
            } else {
                failedCount++;
            }
        }

        String repoName = realRoot.getFileName() != null
                ? realRoot.getFileName().toString()
                : realRoot.toString();

        return new RepoAnalysisResult(
                realRoot.toString(),
                repoName,
                parsedFiles.size(),
                parsedCount,
                failedCount,
                totalTypes,
                totalMethods,
                totalFields,
                totalImports,
                parsedFiles);
    }

    private ParsedFile parseFile(Path file, String relativePath) {
        try {
            ParseResult<CompilationUnit> result = javaParser.parse(file);
            if (!result.isSuccessful() || result.getResult().isEmpty()) {
                String errorSummary = result.getProblems().stream()
                        .map(problem -> problem.getVerboseMessage())
                        .collect(Collectors.joining("; "));
                if (errorSummary.isBlank()) {
                    errorSummary = "Unknown JavaParser syntax error";
                }
                return new ParsedFile(relativePath, "", ParseStatus.FAILED, errorSummary, List.of(), List.of());
            }

            CompilationUnit cu = result.getResult().get();
            String packageName = cu.getPackageDeclaration()
                    .map(pd -> pd.getNameAsString())
                    .orElse("");

            List<ParsedImport> imports = cu.getImports().stream()
                    .map(this::toParsedImport)
                    .toList();

            List<ParsedType> types = cu.findAll(TypeDeclaration.class).stream()
                    .map(type -> toParsedType(type, packageName))
                    .toList();

            return new ParsedFile(relativePath, packageName, ParseStatus.PARSED, null, imports, types);
        } catch (IOException ex) {
            return new ParsedFile(relativePath, "", ParseStatus.FAILED, ex.getMessage(), List.of(), List.of());
        }
    }

    private ParsedImport toParsedImport(ImportDeclaration imp) {
        return new ParsedImport(
                imp.getNameAsString(),
                imp.isStatic(),
                imp.isAsterisk(),
                SourceLocation.from(imp));
    }

    private ParsedType toParsedType(TypeDeclaration<?> type, String packageName) {
        TypeKind kind = switch (type) {
            case ClassOrInterfaceDeclaration c -> c.isInterface() ? TypeKind.INTERFACE : TypeKind.CLASS;
            case EnumDeclaration ignored -> TypeKind.ENUM;
            case RecordDeclaration ignored -> TypeKind.RECORD;
            default -> TypeKind.ANNOTATION;
        };

        String name = type.getNameAsString();
        String qualifiedName = type.getFullyQualifiedName()
                .orElse(packageName.isBlank() ? name : packageName + "." + name);

        List<ParsedMethod> methods = type.getMethods().stream()
                .map(this::toParsedMethod)
                .toList();

        List<ParsedField> fields = type.getFields().stream()
                .flatMap(field -> toParsedFields(field).stream())
                .toList();

        return new ParsedType(name, qualifiedName, kind, SourceLocation.from(type), methods, fields);
    }

    private ParsedMethod toParsedMethod(MethodDeclaration method) {
        return new ParsedMethod(
                method.getNameAsString(),
                method.getDeclarationAsString(false, false, true),
                method.getTypeAsString(),
                resolveVisibility(method.getModifiers()),
                method.isStatic(),
                SourceLocation.from(method));
    }

    private List<ParsedField> toParsedFields(FieldDeclaration field) {
        String visibility = resolveVisibility(field.getModifiers());
        boolean isStatic = field.isStatic();
        boolean isFinal = field.isFinal();
        SourceLocation location = SourceLocation.from(field);

        List<ParsedField> results = new ArrayList<>(field.getVariables().size());
        for (VariableDeclarator variable : field.getVariables()) {
            results.add(new ParsedField(
                    variable.getNameAsString(),
                    variable.getTypeAsString(),
                    visibility,
                    isStatic,
                    isFinal,
                    location));
        }
        return results;
    }

    private String resolveVisibility(List<Modifier> modifiers) {
        for (Modifier modifier : modifiers) {
            switch (modifier.getKeyword()) {
                case PUBLIC -> {
                    return "public";
                }
                case PROTECTED -> {
                    return "protected";
                }
                case PRIVATE -> {
                    return "private";
                }
                default -> {
                    // continue checking remaining modifiers
                }
            }
        }
        return "package-private";
    }
}
