package dev.patchwise.ingestion.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "file_imports")
public class FileImportEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_file_id", nullable = false)
    private SourceFileEntity sourceFile;

    @Column(name = "import_name", nullable = false, length = 512)
    private String importName;

    @Column(name = "is_static", nullable = false)
    private boolean isStatic;

    @Column(name = "is_wildcard", nullable = false)
    private boolean isWildcard;

    @Column(name = "start_line")
    private Integer startLine;

    @Column(name = "end_line")
    private Integer endLine;

    public Long getId() {
        return id;
    }

    public SourceFileEntity getSourceFile() {
        return sourceFile;
    }

    public void setSourceFile(SourceFileEntity sourceFile) {
        this.sourceFile = sourceFile;
    }

    public String getImportName() {
        return importName;
    }

    public void setImportName(String importName) {
        this.importName = importName;
    }

    public boolean isStatic() {
        return isStatic;
    }

    public void setStatic(boolean isStatic) {
        this.isStatic = isStatic;
    }

    public boolean isWildcard() {
        return isWildcard;
    }

    public void setWildcard(boolean isWildcard) {
        this.isWildcard = isWildcard;
    }

    public Integer getStartLine() {
        return startLine;
    }

    public void setStartLine(Integer startLine) {
        this.startLine = startLine;
    }

    public Integer getEndLine() {
        return endLine;
    }

    public void setEndLine(Integer endLine) {
        this.endLine = endLine;
    }
}
