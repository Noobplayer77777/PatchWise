package dev.patchwise.tests.service;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;
import dev.patchwise.graph.model.DependencyGraph;
import dev.patchwise.graph.model.EdgeRelationship;
import dev.patchwise.graph.model.GraphEdge;
import dev.patchwise.graph.model.GraphNode;
import dev.patchwise.graph.model.NodeKind;
import dev.patchwise.graph.service.DependencyGraphService;
import dev.patchwise.ingestion.model.ParseStatus;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.persistence.SourceFileEntity;
import dev.patchwise.ingestion.persistence.SourceFileJpaRepository;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.tests.model.TestFramework;
import dev.patchwise.tests.persistence.TestCaseEntity;
import dev.patchwise.tests.persistence.TestCaseJpaRepository;
import dev.patchwise.tests.persistence.TestSymbolMappingEntity;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Discovers JUnit 4 and JUnit 5 test classes/methods and maps them to referenced production symbols.
 */
@Service
public class TestDiscoveryService {

    private static final Set<String> JUNIT5_ANNOTATIONS = Set.of(
            "Test",
            "ParameterizedTest",
            "RepeatedTest",
            "TestFactory",
            "TestTemplate",
            "org.junit.jupiter.api.Test",
            "org.junit.jupiter.params.ParameterizedTest",
            "org.junit.jupiter.api.RepeatedTest",
            "org.junit.jupiter.api.TestFactory",
            "org.junit.jupiter.api.TestTemplate");

    private final RepositoryJpaRepository repositoryJpaRepository;
    private final SourceFileJpaRepository sourceFileJpaRepository;
    private final TestCaseJpaRepository testCaseJpaRepository;
    private final DependencyGraphService graphService;
    private final JavaParser javaParser;

    public TestDiscoveryService(
            RepositoryJpaRepository repositoryJpaRepository,
            SourceFileJpaRepository sourceFileJpaRepository,
            TestCaseJpaRepository testCaseJpaRepository,
            DependencyGraphService graphService) {
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.sourceFileJpaRepository = sourceFileJpaRepository;
        this.testCaseJpaRepository = testCaseJpaRepository;
        this.graphService = graphService;
        ParserConfiguration config = new ParserConfiguration()
                .setLanguageLevel(ParserConfiguration.LanguageLevel.JAVA_21);
        this.javaParser = new JavaParser(config);
    }

    @Transactional
    public TestDiscoveryResult discoverAndPersist(Long repositoryId) {
        RepositoryEntity repository = repositoryJpaRepository.findById(repositoryId)
                .orElseThrow(() -> new RepositoryNotFoundException(repositoryId));
        List<SourceFileEntity> files = sourceFileJpaRepository.findByRepositoryIdOrderByRelativePathAsc(repositoryId);
        DependencyGraph graph = graphService.getGraph(repositoryId);

        Map<String, GraphNode> nodeMap = new HashMap<>();
        for (GraphNode node : graph.nodes()) {
            nodeMap.put(node.id(), node);
        }

        Map<String, List<GraphEdge>> outgoingEdges = new HashMap<>();
        for (GraphEdge edge : graph.edges()) {
            outgoingEdges.computeIfAbsent(edge.source(), k -> new ArrayList<>()).add(edge);
        }

        Map<TestKey, TestCaseEntity> existingByKey = new HashMap<>();
        for (TestCaseEntity existing : testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repositoryId)) {
            existingByKey.put(new TestKey(existing.getClassName(), existing.getMethodName()), existing);
        }

        List<TestCaseEntity> discoveredEntities = new ArrayList<>();
        Set<TestKey> activeKeys = new java.util.HashSet<>();
        Path repoRoot = Path.of(repository.getRootPath());

        for (SourceFileEntity file : files) {
            if (file.getParseStatus() != ParseStatus.PARSED) {
                continue;
            }
            Path diskFile = repoRoot.resolve(file.getRelativePath());
            if (!Files.isRegularFile(diskFile)) {
                continue;
            }

            List<DiscoveredTestMethod> methodsInFile = extractTestsFromFile(diskFile, file.getRelativePath());
            for (DiscoveredTestMethod discovered : methodsInFile) {
                TestKey key = new TestKey(discovered.className(), discovered.methodName());
                activeKeys.add(key);

                TestCaseEntity entity = existingByKey.getOrDefault(key, new TestCaseEntity());
                entity.setRepository(repository);
                entity.setClassName(discovered.className());
                entity.setMethodName(discovered.methodName());
                entity.setFilePath(file.getRelativePath());
                entity.setFramework(discovered.framework());
                entity.setStartLine(discovered.startLine());
                entity.setEndLine(discovered.endLine());
                entity.clearSymbolMappings();

                Map<String, SymbolMappingCandidate> mappings = resolveProductionMappings(
                        file.getRelativePath(),
                        discovered.className(),
                        discovered.signature(),
                        nodeMap,
                        outgoingEdges);

                for (SymbolMappingCandidate candidate : mappings.values()) {
                    TestSymbolMappingEntity mapping = new TestSymbolMappingEntity();
                    mapping.setSymbolKey(candidate.symbolKey());
                    mapping.setSymbolQualifiedName(candidate.qualifiedName());
                    mapping.setMappingSource(candidate.source());
                    entity.addSymbolMapping(mapping);
                }

                discoveredEntities.add(entity);
            }
        }

        // Remove stale/renamed tests no longer present in the repository
        List<TestCaseEntity> toDelete = existingByKey.entrySet().stream()
                .filter(e -> !activeKeys.contains(e.getKey()))
                .map(Map.Entry::getValue)
                .toList();
        if (!toDelete.isEmpty()) {
            testCaseJpaRepository.deleteAll(toDelete);
            testCaseJpaRepository.flush();
        }

        List<TestCaseEntity> saved = testCaseJpaRepository.saveAll(discoveredEntities);
        saved.sort(Comparator.comparing(TestCaseEntity::getClassName).thenComparing(TestCaseEntity::getMethodName));

        return toDiscoveryResult(repositoryId, saved);
    }

    @Transactional(readOnly = true)
    public List<TestCaseEntity> getDiscoveredTests(Long repositoryId) {
        if (!repositoryJpaRepository.existsById(repositoryId)) {
            throw new RepositoryNotFoundException(repositoryId);
        }
        return testCaseJpaRepository.findByRepositoryIdOrderByClassNameAscMethodNameAsc(repositoryId);
    }

    private List<DiscoveredTestMethod> extractTestsFromFile(Path diskFile, String relativePath) {
        try {
            ParseResult<CompilationUnit> result = javaParser.parse(diskFile);
            if (!result.isSuccessful() || result.getResult().isEmpty()) {
                return List.of();
            }
            CompilationUnit cu = result.getResult().get();
            String packageName = cu.getPackageDeclaration().map(pd -> pd.getNameAsString()).orElse("");

            boolean hasJunit4Import = false;
            boolean hasJunit5Import = false;
            for (ImportDeclaration imp : cu.getImports()) {
                String name = imp.getNameAsString();
                if (name.startsWith("org.junit.jupiter")) {
                    hasJunit5Import = true;
                } else if (name.equals("org.junit.Test") || name.startsWith("org.junit.")) {
                    hasJunit4Import = true;
                }
            }

            List<DiscoveredTestMethod> tests = new ArrayList<>();
            for (TypeDeclaration<?> type : cu.findAll(TypeDeclaration.class)) {
                if (!(type instanceof ClassOrInterfaceDeclaration cid) || cid.isInterface()) {
                    continue;
                }
                String className = type.getFullyQualifiedName()
                        .orElse(packageName.isBlank() ? type.getNameAsString() : packageName + "." + type.getNameAsString());

                boolean extendsJunit3TestCase = cid.getExtendedTypes().stream()
                        .anyMatch(ext -> ext.getNameAsString().equals("TestCase"));

                for (MethodDeclaration method : type.getMethods()) {
                    TestFramework framework = detectFramework(
                            method, hasJunit4Import, hasJunit5Import, extendsJunit3TestCase, relativePath);
                    if (framework != null) {
                        Integer startLine = method.getRange().map(r -> r.begin.line).orElse(null);
                        Integer endLine = method.getRange().map(r -> r.end.line).orElse(null);
                        tests.add(new DiscoveredTestMethod(
                                className,
                                method.getNameAsString(),
                                method.getDeclarationAsString(false, false, true),
                                framework,
                                startLine,
                                endLine));
                    }
                }
            }
            return tests;
        } catch (IOException ex) {
            return List.of();
        }
    }

    private TestFramework detectFramework(
            MethodDeclaration method,
            boolean hasJunit4Import,
            boolean hasJunit5Import,
            boolean extendsJunit3TestCase,
            String relativePath) {
        for (AnnotationExpr ann : method.getAnnotations()) {
            String annName = ann.getNameAsString();
            if (annName.equals("org.junit.Test")) {
                return TestFramework.JUNIT4;
            }
            if (annName.startsWith("org.junit.jupiter")) {
                return TestFramework.JUNIT5;
            }
            if (annName.equals("Test")) {
                if (hasJunit4Import && !hasJunit5Import) {
                    return TestFramework.JUNIT4;
                }
                return TestFramework.JUNIT5;
            }
            if (JUNIT5_ANNOTATIONS.contains(annName)) {
                return TestFramework.JUNIT5;
            }
        }
        if (extendsJunit3TestCase && relativePath.replace('\\', '/').contains("src/test/")
                && method.getNameAsString().startsWith("test") && method.getParameters().isEmpty()) {
            return TestFramework.JUNIT4;
        }
        return null;
    }

    private Map<String, SymbolMappingCandidate> resolveProductionMappings(
            String filePath,
            String className,
            String signature,
            Map<String, GraphNode> nodeMap,
            Map<String, List<GraphEdge>> outgoingEdges) {
        Map<String, SymbolMappingCandidate> mappings = new LinkedHashMap<>();

        String methodKey = "method:" + className + "#" + signature;
        for (GraphEdge edge : outgoingEdges.getOrDefault(methodKey, List.of())) {
            String sourceLabel = switch (edge.relationship()) {
                case CALLS -> "DIRECT_CALL";
                case REFERENCES_TYPE -> "DIRECT_TYPE_REF";
                default -> null;
            };
            if (sourceLabel != null) {
                addIfProductionNode(edge.target(), sourceLabel, nodeMap, mappings);
            }
        }

        String testClassKey = nodeMap.containsKey("test:" + className) ? "test:" + className : "type:" + className;
        for (GraphEdge edge : outgoingEdges.getOrDefault(testClassKey, List.of())) {
            if (edge.relationship() == EdgeRelationship.REFERENCES_TYPE
                    || edge.relationship() == EdgeRelationship.EXTENDS
                    || edge.relationship() == EdgeRelationship.IMPLEMENTS) {
                addIfProductionNode(edge.target(), "DIRECT_TYPE_REF", nodeMap, mappings);
            }
        }

        String fileKey = "file:" + filePath;
        for (GraphEdge edge : outgoingEdges.getOrDefault(fileKey, List.of())) {
            if (edge.relationship() == EdgeRelationship.IMPORTS) {
                addIfProductionNode(edge.target(), "DIRECT_IMPORT", nodeMap, mappings);
            }
        }

        return mappings;
    }

    private void addIfProductionNode(
            String targetKey,
            String mappingSource,
            Map<String, GraphNode> nodeMap,
            Map<String, SymbolMappingCandidate> mappings) {
        GraphNode target = nodeMap.get(targetKey);
        if (target == null || target.kind() == NodeKind.TEST || target.kind() == NodeKind.REPOSITORY) {
            return;
        }
        mappings.putIfAbsent(targetKey, new SymbolMappingCandidate(targetKey, target.qualifiedName(), mappingSource));
    }

    private TestDiscoveryResult toDiscoveryResult(Long repositoryId, List<TestCaseEntity> entities) {
        int junit4Count = 0;
        int junit5Count = 0;
        Set<String> testFiles = new TreeSet<>();
        List<TestCaseView> views = new ArrayList<>(entities.size());

        for (TestCaseEntity e : entities) {
            if (e.getFramework() == TestFramework.JUNIT4) {
                junit4Count++;
            } else {
                junit5Count++;
            }
            testFiles.add(e.getFilePath());
            List<String> mappedSymbols = e.getSymbolMappings().stream()
                    .map(TestSymbolMappingEntity::getSymbolQualifiedName)
                    .sorted()
                    .toList();
            views.add(new TestCaseView(
                    e.getId(),
                    e.getClassName(),
                    e.getMethodName(),
                    e.getFilePath(),
                    e.getFramework(),
                    e.getStartLine(),
                    e.getEndLine(),
                    e.getHistoricalFailureCount(),
                    mappedSymbols));
        }

        return new TestDiscoveryResult(
                repositoryId,
                views.size(),
                junit4Count,
                junit5Count,
                new ArrayList<>(testFiles),
                views);
    }

    private record TestKey(String className, String methodName) {
    }

    private record DiscoveredTestMethod(
            String className,
            String methodName,
            String signature,
            TestFramework framework,
            Integer startLine,
            Integer endLine) {
    }

    private record SymbolMappingCandidate(String symbolKey, String qualifiedName, String source) {
    }

    public record TestDiscoveryResult(
            Long repositoryId,
            int discoveredTestCount,
            int junit4Count,
            int junit5Count,
            List<String> testFiles,
            List<TestCaseView> tests) {
    }

    public record TestCaseView(
            Long id,
            String className,
            String methodName,
            String filePath,
            TestFramework framework,
            Integer startLine,
            Integer endLine,
            int historicalFailureCount,
            List<String> mappedSymbols) {
    }
}
