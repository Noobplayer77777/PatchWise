package dev.patchwise.ingestion.persistence;

import dev.patchwise.ingestion.model.TypeKind;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "code_types")
public class CodeTypeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "source_file_id", nullable = false)
    private SourceFileEntity sourceFile;

    @Column(name = "name", nullable = false, length = 255)
    private String name;

    @Column(name = "qualified_name", nullable = false, length = 512)
    private String qualifiedName;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 32)
    private TypeKind kind;

    @Column(name = "start_line")
    private Integer startLine;

    @Column(name = "start_column")
    private Integer startColumn;

    @Column(name = "end_line")
    private Integer endLine;

    @Column(name = "end_column")
    private Integer endColumn;

    @OneToMany(mappedBy = "codeType", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CodeMethodEntity> methods = new ArrayList<>();

    @OneToMany(mappedBy = "codeType", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<CodeFieldEntity> fields = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public SourceFileEntity getSourceFile() {
        return sourceFile;
    }

    public void setSourceFile(SourceFileEntity sourceFile) {
        this.sourceFile = sourceFile;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getQualifiedName() {
        return qualifiedName;
    }

    public void setQualifiedName(String qualifiedName) {
        this.qualifiedName = qualifiedName;
    }

    public TypeKind getKind() {
        return kind;
    }

    public void setKind(TypeKind kind) {
        this.kind = kind;
    }

    public Integer getStartLine() {
        return startLine;
    }

    public void setStartLine(Integer startLine) {
        this.startLine = startLine;
    }

    public Integer getStartColumn() {
        return startColumn;
    }

    public void setStartColumn(Integer startColumn) {
        this.startColumn = startColumn;
    }

    public Integer getEndLine() {
        return endLine;
    }

    public void setEndLine(Integer endLine) {
        this.endLine = endLine;
    }

    public Integer getEndColumn() {
        return endColumn;
    }

    public void setEndColumn(Integer endColumn) {
        this.endColumn = endColumn;
    }

    public List<CodeMethodEntity> getMethods() {
        return methods;
    }

    public void addMethod(CodeMethodEntity method) {
        method.setCodeType(this);
        this.methods.add(method);
    }

    public List<CodeFieldEntity> getFields() {
        return fields;
    }

    public void addField(CodeFieldEntity field) {
        field.setCodeType(this);
        this.fields.add(field);
    }
}
