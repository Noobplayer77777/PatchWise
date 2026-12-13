package dev.patchwise.ingestion.service;

import dev.patchwise.common.ConcurrentAnalysisGuard;
import dev.patchwise.common.PathSecurityValidator;
import dev.patchwise.ingestion.model.ParseStatus;
import dev.patchwise.ingestion.model.ParsedField;
import dev.patchwise.ingestion.model.ParsedFile;
import dev.patchwise.ingestion.model.ParsedImport;
import dev.patchwise.ingestion.model.ParsedMethod;
import dev.patchwise.ingestion.model.ParsedType;
import dev.patchwise.ingestion.model.RepoAnalysisResult;
import dev.patchwise.ingestion.model.SourceLocation;
import dev.patchwise.ingestion.model.TypeKind;
import dev.patchwise.ingestion.persistence.CodeFieldEntity;
import dev.patchwise.ingestion.persistence.CodeMethodEntity;
import dev.patchwise.ingestion.persistence.CodeTypeEntity;
import dev.patchwise.ingestion.persistence.FileImportEntity;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.persistence.SourceFileEntity;
import dev.patchwise.ingestion.persistence.SourceFileJpaRepository;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Coordinates repository discovery, JavaParser analysis, and PostgreSQL persistence.
 */
@Service
public class RepositoryIngestionService {

    private final JavaSourceAnalyzer analyzer;
    private final RepositoryJpaRepository repositoryJpaRepository;
    private final SourceFileJpaRepository sourceFileJpaRepository;
    private final PathSecurityValidator pathValidator;
    private final ConcurrentAnalysisGuard analysisGuard;

    public RepositoryIngestionService(
            JavaSourceAnalyzer analyzer,
            RepositoryJpaRepository repositoryJpaRepository,
            SourceFileJpaRepository sourceFileJpaRepository,
            PathSecurityValidator pathValidator,
            ConcurrentAnalysisGuard analysisGuard) {
        this.analyzer = analyzer;
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.sourceFileJpaRepository = sourceFileJpaRepository;
        this.pathValidator = pathValidator;
        this.analysisGuard = analysisGuard;
    }

    @Transactional
    public RepositoryView ingest(Path repositoryPath) throws IOException {
        Path realRoot = pathValidator.validateDirectory(repositoryPath);
        return analysisGuard.runExclusive("ingest:" + realRoot, () -> {
            try {
                return doIngest(realRoot);
            } catch (IOException ex) {
                throw new java.io.UncheckedIOException(ex);
            }
        });
    }

    private RepositoryView doIngest(Path realRoot) throws IOException {
        RepoAnalysisResult analysis = analyzer.analyze(realRoot);

        RepositoryEntity entity = repositoryJpaRepository.findByRootPath(analysis.rootPath())
                .orElseGet(RepositoryEntity::new);

        if (entity.getId() != null) {
            entity.clearSourceFiles();
            repositoryJpaRepository.flush();
        }

        entity.setRootPath(analysis.rootPath());
        entity.setName(analysis.name());
        entity.setLastIngestedAt(Instant.now());
        entity.setTotalFiles(analysis.totalFiles());
        entity.setParsedFiles(analysis.parsedFiles());
        entity.setFailedFiles(analysis.failedFiles());
        entity.setTotalTypes(analysis.totalTypes());
        entity.setTotalMethods(analysis.totalMethods());
        entity.setTotalFields(analysis.totalFields());
        entity.setTotalImports(analysis.totalImports());

        for (ParsedFile parsedFile : analysis.files()) {
            entity.addSourceFile(toSourceFileEntity(parsedFile));
        }

        RepositoryEntity saved = repositoryJpaRepository.save(entity);
        return toRepositoryView(saved, saved.getSourceFiles());
    }

    @Transactional(readOnly = true)
    public RepositoryView getRepository(Long id) {
        RepositoryEntity entity = repositoryJpaRepository.findById(id)
                .orElseThrow(() -> new RepositoryNotFoundException(id));
        List<SourceFileEntity> files = sourceFileJpaRepository.findByRepositoryIdOrderByRelativePathAsc(id);
        return toRepositoryView(entity, files);
    }

    @Transactional(readOnly = true)
    public RepositorySymbolsView getRepositorySymbols(Long id) {
        RepositoryEntity entity = repositoryJpaRepository.findById(id)
                .orElseThrow(() -> new RepositoryNotFoundException(id));
        List<SourceFileEntity> files = sourceFileJpaRepository.findByRepositoryIdOrderByRelativePathAsc(id);

        List<TypeSymbolView> types = files.stream()
                .flatMap(file -> file.getTypes().stream()
                        .map(type -> toTypeSymbolView(file, type)))
                .toList();

        List<ImportSymbolView> imports = files.stream()
                .flatMap(file -> file.getImports().stream()
                        .map(imp -> new ImportSymbolView(
                                file.getRelativePath(),
                                imp.getImportName(),
                                imp.isStatic(),
                                imp.isWildcard(),
                                imp.getStartLine(),
                                imp.getEndLine())))
                .toList();

        return new RepositorySymbolsView(
                entity.getId(),
                entity.getName(),
                entity.getRootPath(),
                types,
                imports);
    }

    private SourceFileEntity toSourceFileEntity(ParsedFile parsedFile) {
        SourceFileEntity fileEntity = new SourceFileEntity();
        fileEntity.setRelativePath(parsedFile.relativePath());
        fileEntity.setPackageName(parsedFile.packageName());
        fileEntity.setParseStatus(parsedFile.status());
        fileEntity.setErrorMessage(parsedFile.errorMessage());

        for (ParsedImport imp : parsedFile.imports()) {
            FileImportEntity impEntity = new FileImportEntity();
            impEntity.setImportName(imp.name());
            impEntity.setStatic(imp.isStatic());
            impEntity.setWildcard(imp.isWildcard());
            if (imp.location() != null) {
                impEntity.setStartLine(imp.location().startLine());
                impEntity.setEndLine(imp.location().endLine());
            }
            fileEntity.addImport(impEntity);
        }

        for (ParsedType type : parsedFile.types()) {
            fileEntity.addType(toCodeTypeEntity(type));
        }
        return fileEntity;
    }

    private CodeTypeEntity toCodeTypeEntity(ParsedType type) {
        CodeTypeEntity typeEntity = new CodeTypeEntity();
        typeEntity.setName(type.name());
        typeEntity.setQualifiedName(type.qualifiedName());
        typeEntity.setKind(type.kind());
        if (type.location() != null) {
            typeEntity.setStartLine(type.location().startLine());
            typeEntity.setStartColumn(type.location().startColumn());
            typeEntity.setEndLine(type.location().endLine());
            typeEntity.setEndColumn(type.location().endColumn());
        }

        for (ParsedMethod method : type.methods()) {
            CodeMethodEntity methodEntity = new CodeMethodEntity();
            methodEntity.setName(method.name());
            methodEntity.setSignature(method.signature());
            methodEntity.setReturnType(method.returnType());
            methodEntity.setVisibility(method.visibility());
            methodEntity.setStatic(method.isStatic());
            if (method.location() != null) {
                methodEntity.setStartLine(method.location().startLine());
                methodEntity.setStartColumn(method.location().startColumn());
                methodEntity.setEndLine(method.location().endLine());
                methodEntity.setEndColumn(method.location().endColumn());
            }
            typeEntity.addMethod(methodEntity);
        }

        for (ParsedField field : type.fields()) {
            CodeFieldEntity fieldEntity = new CodeFieldEntity();
            fieldEntity.setName(field.name());
            fieldEntity.setFieldType(field.fieldType());
            fieldEntity.setVisibility(field.visibility());
            fieldEntity.setStatic(field.isStatic());
            fieldEntity.setFinal(field.isFinal());
            if (field.location() != null) {
                fieldEntity.setStartLine(field.location().startLine());
                fieldEntity.setStartColumn(field.location().startColumn());
                fieldEntity.setEndLine(field.location().endLine());
                fieldEntity.setEndColumn(field.location().endColumn());
            }
            typeEntity.addField(fieldEntity);
        }

        return typeEntity;
    }

    private RepositoryView toRepositoryView(RepositoryEntity entity, List<SourceFileEntity> files) {
        List<SourceFileView> fileViews = files.stream()
                .map(file -> new SourceFileView(
                        file.getId(),
                        file.getRelativePath(),
                        file.getPackageName(),
                        file.getParseStatus(),
                        file.getErrorMessage(),
                        file.getTypes().size(),
                        file.getImports().size()))
                .toList();

        return new RepositoryView(
                entity.getId(),
                entity.getRootPath(),
                entity.getName(),
                entity.getLastIngestedAt(),
                new IngestionStats(
                        entity.getTotalFiles(),
                        entity.getParsedFiles(),
                        entity.getFailedFiles(),
                        entity.getTotalTypes(),
                        entity.getTotalMethods(),
                        entity.getTotalFields(),
                        entity.getTotalImports()),
                fileViews);
    }

    private TypeSymbolView toTypeSymbolView(SourceFileEntity file, CodeTypeEntity type) {
        List<MethodSymbolView> methods = type.getMethods().stream()
                .map(m -> new MethodSymbolView(
                        m.getName(),
                        m.getSignature(),
                        m.getReturnType(),
                        m.getVisibility(),
                        m.isStatic(),
                        toLocation(m.getStartLine(), m.getStartColumn(), m.getEndLine(), m.getEndColumn())))
                .toList();

        List<FieldSymbolView> fields = type.getFields().stream()
                .map(f -> new FieldSymbolView(
                        f.getName(),
                        f.getFieldType(),
                        f.getVisibility(),
                        f.isStatic(),
                        f.isFinal(),
                        toLocation(f.getStartLine(), f.getStartColumn(), f.getEndLine(), f.getEndColumn())))
                .toList();

        return new TypeSymbolView(
                file.getRelativePath(),
                file.getPackageName(),
                type.getName(),
                type.getQualifiedName(),
                type.getKind(),
                toLocation(type.getStartLine(), type.getStartColumn(), type.getEndLine(), type.getEndColumn()),
                methods,
                fields);
    }

    private SourceLocation toLocation(Integer startLine, Integer startCol, Integer endLine, Integer endCol) {
        if (startLine == null || startCol == null || endLine == null || endCol == null) {
            return null;
        }
        return new SourceLocation(startLine, startCol, endLine, endCol);
    }

    public record RepositoryView(
            Long id,
            String rootPath,
            String name,
            Instant lastIngestedAt,
            IngestionStats stats,
            List<SourceFileView> files) {
    }

    public record IngestionStats(
            int totalFiles,
            int parsedFiles,
            int failedFiles,
            int totalTypes,
            int totalMethods,
            int totalFields,
            int totalImports) {
    }

    public record SourceFileView(
            Long id,
            String relativePath,
            String packageName,
            ParseStatus parseStatus,
            String errorMessage,
            int typeCount,
            int importCount) {
    }

    public record RepositorySymbolsView(
            Long repositoryId,
            String repositoryName,
            String rootPath,
            List<TypeSymbolView> types,
            List<ImportSymbolView> imports) {
    }

    public record TypeSymbolView(
            String filePath,
            String packageName,
            String name,
            String qualifiedName,
            TypeKind kind,
            SourceLocation location,
            List<MethodSymbolView> methods,
            List<FieldSymbolView> fields) {
    }

    public record MethodSymbolView(
            String name,
            String signature,
            String returnType,
            String visibility,
            boolean isStatic,
            SourceLocation location) {
    }

    public record FieldSymbolView(
            String name,
            String fieldType,
            String visibility,
            boolean isStatic,
            boolean isFinal,
            SourceLocation location) {
    }

    public record ImportSymbolView(
            String filePath,
            String importName,
            boolean isStatic,
            boolean isWildcard,
            Integer startLine,
            Integer endLine) {
    }
}
