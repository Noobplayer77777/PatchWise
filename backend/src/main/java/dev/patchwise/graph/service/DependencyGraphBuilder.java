package dev.patchwise.graph.service;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.EnumDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.RecordDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.ast.type.ClassOrInterfaceType;
import com.github.javaparser.ast.type.Type;
import dev.patchwise.graph.model.EdgeRelationship;
import dev.patchwise.graph.model.GraphEdge;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.ingestion.model.ParseStatus;
import dev.patchwise.ingestion.model.SourceLocation;
import dev.patchwise.ingestion.persistence.CodeMethodEntity;
import dev.patchwise.ingestion.persistence.CodeTypeEntity;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.SourceFileEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.springframework.stereotype.Component;

/**
 * Deterministically builds a dependency graph (nodes and edges) from a persisted repository and its Java ASTs.
 */
@Component
public class DependencyGraphBuilder {

    private static final Set<String> TEST_ANNOTATIONS = Set.of(
            "Test",
            "ParameterizedTest",
            "RepeatedTest",
            "TestFactory",
            "TestTemplate");

    private final JavaParser javaParser;

    public DependencyGraphBuilder() {
        ParserConfiguration config = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
        this.javaParser = new JavaParser(config);
    }

    public BuiltGraph build(RepositoryEntity repository, List<SourceFileEntity> files) {
        Map<String, GraphNode> nodesById = new TreeMap<>();
        Map<EdgeKey, GraphEdge> edgesByKey = new TreeMap<>();

        String repoKey = "repo:" + repository.getId();
        nodesById.put(repoKey, new GraphNode(
                repoKey,
                NodeKind.REPOSITORY,
                repository.getName(),
                repository.getRootPath(),
                null,
                null));

        TypeIndex typeIndex = new TypeIndex();

        // First pass: register all FILE, TYPE/TEST, and METHOD nodes and CONTAINS edges
        for (SourceFileEntity file : files) {
            String fileKey = "file:" + file.getRelativePath();
            String fileLabel = Path.of(file.getRelativePath()).getFileName().toString();
            nodesById.put(fileKey, new GraphNode(
                    fileKey,
                    NodeKind.FILE,
                    fileLabel,
                    file.getRelativePath(),
                    file.getRelativePath(),
                    null));
            addEdge(edgesByKey, repoKey, fileKey, EdgeRelationship.CONTAINS, null);

            for (CodeTypeEntity type : file.getTypes()) {
                boolean isTestType = isTestType(file.getRelativePath(), type.getName());
                NodeKind kind = isTestType ? NodeKind.TEST : NodeKind.TYPE;
                String typeKey = (isTestType ? "test:" : "type:") + type.getQualifiedName();

                SourceLocation typeLoc = toLocation(
                        type.getStartLine(), type.getStartColumn(), type.getEndLine(), type.getEndColumn());
                nodesById.put(typeKey, new GraphNode(
                        typeKey,
                        kind,
                        type.getName(),
                        type.getQualifiedName(),
                        file.getRelativePath(),
                        typeLoc));
                addEdge(edgesByKey, fileKey, typeKey, EdgeRelationship.CONTAINS, type.getStartLine());

                typeIndex.registerType(type.getQualifiedName(), type.getName(), file.getPackageName(), typeKey);

                for (CodeMethodEntity method : type.getMethods()) {
                    String methodKey = "method:" + type.getQualifiedName() + "#" + method.getSignature();
                    SourceLocation methodLoc = toLocation(
                            method.getStartLine(), method.getStartColumn(), method.getEndLine(), method.getEndColumn());
                    nodesById.put(methodKey, new GraphNode(
                            methodKey,
                            NodeKind.METHOD,
                            type.getName() + "." + method.getName(),
                            type.getQualifiedName() + "#" + method.getSignature(),
                            file.getRelativePath(),
                            methodLoc));
                    addEdge(edgesByKey, typeKey, methodKey, EdgeRelationship.CONTAINS, method.getStartLine());

                    int paramCount = countParameters(method.getSignature());
                    typeIndex.registerMethod(typeKey, method.getName(), paramCount, methodKey);
                }
            }
        }

        // Second pass: parse ASTs on disk (if available) to extract imports, inheritance, type refs, and calls
        Path repoRoot = Path.of(repository.getRootPath());
        for (SourceFileEntity file : files) {
            if (file.getParseStatus() != ParseStatus.PARSED) {
                continue;
            }
            Path diskFile = repoRoot.resolve(file.getRelativePath());
            if (!Files.isRegularFile(diskFile)) {
                continue;
            }
            extractAstDependencies(diskFile, file, nodesById, edgesByKey, typeIndex);
        }

        return new BuiltGraph(
                new ArrayList<>(nodesById.values()),
                new ArrayList<>(edgesByKey.values()));
    }

    private void extractAstDependencies(
            Path diskFile,
            SourceFileEntity fileEntity,
            Map<String, GraphNode> nodesById,
            Map<EdgeKey, GraphEdge> edgesByKey,
            TypeIndex typeIndex) {
        try {
            ParseResult<CompilationUnit> result = javaParser.parse(diskFile);
            if (!result.isSuccessful() || result.getResult().isEmpty()) {
                return;
            }
            CompilationUnit cu = result.getResult().get();
            String fileKey = "file:" + fileEntity.getRelativePath();
            String packageName = cu.getPackageDeclaration().map(pd -> pd.getNameAsString()).orElse("");

            Map<String, String> explicitImports = new HashMap<>();
            List<String> wildcardPackages = new ArrayList<>();

            for (ImportDeclaration imp : cu.getImports()) {
                String impName = imp.getNameAsString();
                Integer line = imp.getRange().map(r -> r.begin.line).orElse(null);
                if (imp.isAsterisk()) {
                    wildcardPackages.add(impName);
                } else {
                    String simpleName = impName.contains(".")
                            ? impName.substring(impName.lastIndexOf('.') + 1)
                            : impName;
                    explicitImports.put(simpleName, impName);
                    String targetTypeKey = typeIndex.findByQualifiedName(impName);
                    if (targetTypeKey != null) {
                        addEdge(edgesByKey, fileKey, targetTypeKey, EdgeRelationship.IMPORTS, line);
                    }
                }
            }

            for (TypeDeclaration<?> typeDecl : cu.findAll(TypeDeclaration.class)) {
                String qualifiedName = typeDecl.getFullyQualifiedName()
                        .orElse(packageName.isBlank()
                                ? typeDecl.getNameAsString()
                                : packageName + "." + typeDecl.getNameAsString());
                String sourceTypeKey = typeIndex.findByQualifiedName(qualifiedName);
                if (sourceTypeKey == null) {
                    continue;
                }

                // Promote type to TEST if it contains @Test methods
                if (hasTestAnnotation(typeDecl) && nodesById.containsKey(sourceTypeKey)) {
                    GraphNode existing = nodesById.get(sourceTypeKey);
                    if (existing.kind() != NodeKind.TEST) {
                        nodesById.put(sourceTypeKey, new GraphNode(
                                existing.id(),
                                NodeKind.TEST,
                                existing.label(),
                                existing.qualifiedName(),
                                existing.filePath(),
                                existing.location()));
                    }
                }

                // Inheritance and interface implementations
                if (typeDecl instanceof ClassOrInterfaceDeclaration cid) {
                    for (ClassOrInterfaceType ext : cid.getExtendedTypes()) {
                        String targetKey = resolveType(ext.getNameWithScope(), packageName, explicitImports, wildcardPackages, typeIndex);
                        if (targetKey != null && !targetKey.equals(sourceTypeKey)) {
                            addEdge(edgesByKey, sourceTypeKey, targetKey, EdgeRelationship.EXTENDS,
                                    ext.getRange().map(r -> r.begin.line).orElse(null));
                        }
                    }
                    for (ClassOrInterfaceType impl : cid.getImplementedTypes()) {
                        String targetKey = resolveType(impl.getNameWithScope(), packageName, explicitImports, wildcardPackages, typeIndex);
                        if (targetKey != null && !targetKey.equals(sourceTypeKey)) {
                            addEdge(edgesByKey, sourceTypeKey, targetKey, EdgeRelationship.IMPLEMENTS,
                                    impl.getRange().map(r -> r.begin.line).orElse(null));
                        }
                    }
                } else if (typeDecl instanceof EnumDeclaration ed) {
                    for (ClassOrInterfaceType impl : ed.getImplementedTypes()) {
                        String targetKey = resolveType(impl.getNameWithScope(), packageName, explicitImports, wildcardPackages, typeIndex);
                        if (targetKey != null && !targetKey.equals(sourceTypeKey)) {
                            addEdge(edgesByKey, sourceTypeKey, targetKey, EdgeRelationship.IMPLEMENTS,
                                    impl.getRange().map(r -> r.begin.line).orElse(null));
                        }
                    }
                } else if (typeDecl instanceof RecordDeclaration rd) {
                    for (ClassOrInterfaceType impl : rd.getImplementedTypes()) {
                        String targetKey = resolveType(impl.getNameWithScope(), packageName, explicitImports, wildcardPackages, typeIndex);
                        if (targetKey != null && !targetKey.equals(sourceTypeKey)) {
                            addEdge(edgesByKey, sourceTypeKey, targetKey, EdgeRelationship.IMPLEMENTS,
                                    impl.getRange().map(r -> r.begin.line).orElse(null));
                        }
                    }
                }

                // Field type references and field variable map for call resolution
                Map<String, String> classFieldTypes = new HashMap<>();
                for (FieldDeclaration field : typeDecl.getFields()) {
                    Integer line = field.getRange().map(r -> r.begin.line).orElse(null);
                    for (String referencedTypeKey : resolveAllTypeNames(field.getElementType(), packageName, explicitImports, wildcardPackages, typeIndex)) {
                        if (!referencedTypeKey.equals(sourceTypeKey)) {
                            addEdge(edgesByKey, sourceTypeKey, referencedTypeKey, EdgeRelationship.REFERENCES_TYPE, line);
                        }
                    }
                    String primaryFieldType = resolveType(field.getElementType().asString(), packageName, explicitImports, wildcardPackages, typeIndex);
                    if (primaryFieldType != null) {
                        for (VariableDeclarator var : field.getVariables()) {
                            classFieldTypes.put(var.getNameAsString(), primaryFieldType);
                        }
                    }
                }

                // Method references and calls
                for (MethodDeclaration method : typeDecl.getMethods()) {
                    String signature = method.getDeclarationAsString(false, false, true);
                    String sourceMethodKey = "method:" + qualifiedName + "#" + signature;
                    if (!nodesById.containsKey(sourceMethodKey)) {
                        continue;
                    }

                    Integer methodLine = method.getRange().map(r -> r.begin.line).orElse(null);
                    for (String retTypeKey : resolveAllTypeNames(method.getType(), packageName, explicitImports, wildcardPackages, typeIndex)) {
                        addEdge(edgesByKey, sourceMethodKey, retTypeKey, EdgeRelationship.REFERENCES_TYPE, methodLine);
                    }

                    Map<String, String> localVarTypes = new HashMap<>(classFieldTypes);
                    for (Parameter param : method.getParameters()) {
                        Integer paramLine = param.getRange().map(r -> r.begin.line).orElse(methodLine);
                        for (String paramTypeKey : resolveAllTypeNames(param.getType(), packageName, explicitImports, wildcardPackages, typeIndex)) {
                            addEdge(edgesByKey, sourceMethodKey, paramTypeKey, EdgeRelationship.REFERENCES_TYPE, paramLine);
                        }
                        String resolvedParamType = resolveType(param.getType().asString(), packageName, explicitImports, wildcardPackages, typeIndex);
                        if (resolvedParamType != null) {
                            localVarTypes.put(param.getNameAsString(), resolvedParamType);
                        }
                    }

                    for (VariableDeclarationExpr vde : method.findAll(VariableDeclarationExpr.class)) {
                        String resolvedLocalType = resolveType(vde.getElementType().asString(), packageName, explicitImports, wildcardPackages, typeIndex);
                        if (resolvedLocalType != null) {
                            for (VariableDeclarator var : vde.getVariables()) {
                                localVarTypes.put(var.getNameAsString(), resolvedLocalType);
                            }
                        }
                    }

                    for (ObjectCreationExpr oce : method.findAll(ObjectCreationExpr.class)) {
                        String createdTypeKey = resolveType(oce.getType().getNameWithScope(), packageName, explicitImports, wildcardPackages, typeIndex);
                        if (createdTypeKey != null) {
                            addEdge(edgesByKey, sourceMethodKey, createdTypeKey, EdgeRelationship.REFERENCES_TYPE,
                                    oce.getRange().map(r -> r.begin.line).orElse(methodLine));
                        }
                    }

                    for (MethodCallExpr call : method.findAll(MethodCallExpr.class)) {
                        Integer callLine = call.getRange().map(r -> r.begin.line).orElse(methodLine);
                        String targetTypeKey = resolveCallTargetType(
                                call.getScope().orElse(null),
                                sourceTypeKey,
                                localVarTypes,
                                packageName,
                                explicitImports,
                                wildcardPackages,
                                typeIndex);
                        if (targetTypeKey != null) {
                            String targetMethodKey = typeIndex.findMethod(
                                    targetTypeKey, call.getNameAsString(), call.getArguments().size());
                            if (targetMethodKey != null && !targetMethodKey.equals(sourceMethodKey)) {
                                addEdge(edgesByKey, sourceMethodKey, targetMethodKey, EdgeRelationship.CALLS, callLine);
                            }
                        }
                    }

                    for (MethodReferenceExpr mref : method.findAll(MethodReferenceExpr.class)) {
                        Integer refLine = mref.getRange().map(r -> r.begin.line).orElse(methodLine);
                        String targetTypeKey = resolveCallTargetType(
                                mref.getScope(),
                                sourceTypeKey,
                                localVarTypes,
                                packageName,
                                explicitImports,
                                wildcardPackages,
                                typeIndex);
                        if (targetTypeKey != null) {
                            String targetMethodKey = typeIndex.findMethodAnyArity(targetTypeKey, mref.getIdentifier());
                            if (targetMethodKey != null && !targetMethodKey.equals(sourceMethodKey)) {
                                addEdge(edgesByKey, sourceMethodKey, targetMethodKey, EdgeRelationship.CALLS, refLine);
                            }
                        }
                    }
                }
            }
        } catch (IOException ignored) {
            // Disk file could not be re-read; structural nodes from DB are still preserved.
        }
    }

    private String resolveCallTargetType(
            Expression scope,
            String enclosingTypeKey,
            Map<String, String> localVarTypes,
            String packageName,
            Map<String, String> explicitImports,
            List<String> wildcardPackages,
            TypeIndex typeIndex) {
        if (scope == null || scope.isThisExpr() || scope.isSuperExpr()) {
            return enclosingTypeKey;
        }
        if (scope.isNameExpr()) {
            String name = scope.asNameExpr().getNameAsString();
            if (localVarTypes.containsKey(name)) {
                return localVarTypes.get(name);
            }
            return resolveType(name, packageName, explicitImports, wildcardPackages, typeIndex);
        }
        if (scope.isObjectCreationExpr()) {
            return resolveType(
                    scope.asObjectCreationExpr().getType().getNameWithScope(),
                    packageName,
                    explicitImports,
                    wildcardPackages,
                    typeIndex);
        }
        if (scope.isTypeExpr()) {
            return resolveType(
                    scope.asTypeExpr().getType().asString(),
                    packageName,
                    explicitImports,
                    wildcardPackages,
                    typeIndex);
        }
        return null;
    }

    private Set<String> resolveAllTypeNames(
            Type type,
            String packageName,
            Map<String, String> explicitImports,
            List<String> wildcardPackages,
            TypeIndex typeIndex) {
        Set<String> resolved = new HashSet<>();
        for (ClassOrInterfaceType cit : type.findAll(ClassOrInterfaceType.class)) {
            String key = resolveType(cit.getNameWithScope(), packageName, explicitImports, wildcardPackages, typeIndex);
            if (key != null) {
                resolved.add(key);
            }
        }
        return resolved;
    }

    private String resolveType(
            String rawTypeName,
            String packageName,
            Map<String, String> explicitImports,
            List<String> wildcardPackages,
            TypeIndex typeIndex) {
        if (rawTypeName == null || rawTypeName.isBlank()) {
            return null;
        }
        String clean = rawTypeName.replaceAll("<.*>", "").replace("[]", "").trim();
        String direct = typeIndex.findByQualifiedName(clean);
        if (direct != null) {
            return direct;
        }
        if (explicitImports.containsKey(clean)) {
            String imported = typeIndex.findByQualifiedName(explicitImports.get(clean));
            if (imported != null) {
                return imported;
            }
        }
        if (!packageName.isBlank()) {
            String samePkg = typeIndex.findByQualifiedName(packageName + "." + clean);
            if (samePkg != null) {
                return samePkg;
            }
        }
        for (String wildcardPkg : wildcardPackages) {
            String wild = typeIndex.findByQualifiedName(wildcardPkg + "." + clean);
            if (wild != null) {
                return wild;
            }
        }
        return typeIndex.findUniqueBySimpleName(clean);
    }

    private boolean isTestType(String relativePath, String typeName) {
        String normalized = relativePath.replace('\\', '/');
        return normalized.contains("src/test/")
                || typeName.endsWith("Test")
                || typeName.endsWith("Tests")
                || typeName.endsWith("IT");
    }

    private boolean hasTestAnnotation(TypeDeclaration<?> typeDecl) {
        return typeDecl.getMethods().stream()
                .flatMap(m -> m.getAnnotations().stream())
                .anyMatch(ann -> TEST_ANNOTATIONS.contains(ann.getNameAsString()));
    }

    private int countParameters(String signature) {
        int open = signature.indexOf('(');
        int close = signature.lastIndexOf(')');
        if (open < 0 || close <= open + 1) {
            return 0;
        }
        String inside = signature.substring(open + 1, close).trim();
        if (inside.isEmpty()) {
            return 0;
        }
        int depth = 0;
        int commas = 0;
        for (char c : inside.toCharArray()) {
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                commas++;
            }
        }
        return commas + 1;
    }

    private void addEdge(
            Map<EdgeKey, GraphEdge> edgesByKey,
            String source,
            String target,
            EdgeRelationship relationship,
            Integer startLine) {
        EdgeKey key = new EdgeKey(source, target, relationship);
        edgesByKey.putIfAbsent(key, new GraphEdge(source, target, relationship, startLine));
    }

    private SourceLocation toLocation(Integer startLine, Integer startCol, Integer endLine, Integer endCol) {
        if (startLine == null || startCol == null || endLine == null || endCol == null) {
            return null;
        }
        return new SourceLocation(startLine, startCol, endLine, endCol);
    }

    public record BuiltGraph(List<GraphNode> nodes, List<GraphEdge> edges) {
    }

    private record EdgeKey(String source, String target, EdgeRelationship relationship)
            implements Comparable<EdgeKey> {

        private static final Comparator<EdgeKey> COMPARATOR = Comparator
                .comparing(EdgeKey::source)
                .thenComparing(EdgeKey::target)
                .thenComparing(EdgeKey::relationship);

        @Override
        public int compareTo(EdgeKey other) {
            return COMPARATOR.compare(this, other);
        }
    }

    private static final class TypeIndex {
        private final Map<String, String> byQualifiedName = new HashMap<>();
        private final Map<String, List<String>> bySimpleName = new HashMap<>();
        private final Map<String, Map<String, List<MethodEntry>>> methodsByType = new HashMap<>();

        void registerType(String qualifiedName, String simpleName, String packageName, String typeKey) {
            byQualifiedName.put(qualifiedName, typeKey);
            bySimpleName.computeIfAbsent(simpleName, k -> new ArrayList<>()).add(typeKey);
        }

        void registerMethod(String typeKey, String methodName, int paramCount, String methodKey) {
            methodsByType
                    .computeIfAbsent(typeKey, k -> new HashMap<>())
                    .computeIfAbsent(methodName, k -> new ArrayList<>())
                    .add(new MethodEntry(paramCount, methodKey));
        }

        String findByQualifiedName(String qualifiedName) {
            return byQualifiedName.get(qualifiedName);
        }

        String findUniqueBySimpleName(String simpleName) {
            List<String> matches = bySimpleName.get(simpleName);
            if (matches != null && matches.size() == 1) {
                return matches.get(0);
            }
            return null;
        }

        String findMethod(String typeKey, String methodName, int argCount) {
            Map<String, List<MethodEntry>> byName = methodsByType.get(typeKey);
            if (byName == null) {
                return null;
            }
            List<MethodEntry> candidates = byName.get(methodName);
            if (candidates == null || candidates.isEmpty()) {
                return null;
            }
            for (MethodEntry entry : candidates) {
                if (entry.paramCount() == argCount) {
                    return entry.methodKey();
                }
            }
            return candidates.size() == 1 ? candidates.get(0).methodKey() : null;
        }

        String findMethodAnyArity(String typeKey, String methodName) {
            Map<String, List<MethodEntry>> byName = methodsByType.get(typeKey);
            if (byName == null) {
                return null;
            }
            List<MethodEntry> candidates = byName.get(methodName);
            if (candidates != null && !candidates.isEmpty()) {
                return candidates.get(0).methodKey();
            }
            return null;
        }

        private record MethodEntry(int paramCount, String methodKey) {
        }
    }
}
