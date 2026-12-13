package dev.patchwise.ingestion.persistence;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "repositories")
public class RepositoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "root_path", nullable = false, unique = true, length = 1024)
    private String rootPath;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "last_ingested_at", nullable = false)
    private Instant lastIngestedAt;

    @Column(name = "total_files", nullable = false)
    private int totalFiles;

    @Column(name = "parsed_files", nullable = false)
    private int parsedFiles;

    @Column(name = "failed_files", nullable = false)
    private int failedFiles;

    @Column(name = "total_types", nullable = false)
    private int totalTypes;

    @Column(name = "total_methods", nullable = false)
    private int totalMethods;

    @Column(name = "total_fields", nullable = false)
    private int totalFields;

    @Column(name = "total_imports", nullable = false)
    private int totalImports;

    @OneToMany(mappedBy = "repository", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<SourceFileEntity> sourceFiles = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public String getRootPath() {
        return rootPath;
    }

    public void setRootPath(String rootPath) {
        this.rootPath = rootPath;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public Instant getLastIngestedAt() {
        return lastIngestedAt;
    }

    public void setLastIngestedAt(Instant lastIngestedAt) {
        this.lastIngestedAt = lastIngestedAt;
    }

    public int getTotalFiles() {
        return totalFiles;
    }

    public void setTotalFiles(int totalFiles) {
        this.totalFiles = totalFiles;
    }

    public int getParsedFiles() {
        return parsedFiles;
    }

    public void setParsedFiles(int parsedFiles) {
        this.parsedFiles = parsedFiles;
    }

    public int getFailedFiles() {
        return failedFiles;
    }

    public void setFailedFiles(int failedFiles) {
        this.failedFiles = failedFiles;
    }

    public int getTotalTypes() {
        return totalTypes;
    }

    public void setTotalTypes(int totalTypes) {
        this.totalTypes = totalTypes;
    }

    public int getTotalMethods() {
        return totalMethods;
    }

    public void setTotalMethods(int totalMethods) {
        this.totalMethods = totalMethods;
    }

    public int getTotalFields() {
        return totalFields;
    }

    public void setTotalFields(int totalFields) {
        this.totalFields = totalFields;
    }

    public int getTotalImports() {
        return totalImports;
    }

    public void setTotalImports(int totalImports) {
        this.totalImports = totalImports;
    }

    public List<SourceFileEntity> getSourceFiles() {
        return sourceFiles;
    }

    public void addSourceFile(SourceFileEntity file) {
        file.setRepository(this);
        this.sourceFiles.add(file);
    }

    public void clearSourceFiles() {
        this.sourceFiles.clear();
    }
}
