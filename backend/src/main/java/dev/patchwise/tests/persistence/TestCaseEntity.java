package dev.patchwise.tests.persistence;

import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.tests.model.TestFramework;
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
@Table(name = "test_cases")
public class TestCaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    private RepositoryEntity repository;

    @Column(name = "class_name", nullable = false, length = 512)
    private String className;

    @Column(name = "method_name", nullable = false, length = 255)
    private String methodName;

    @Column(name = "file_path", nullable = false, length = 1024)
    private String filePath;

    @Enumerated(EnumType.STRING)
    @Column(name = "framework", nullable = false, length = 32)
    private TestFramework framework;

    @Column(name = "start_line")
    private Integer startLine;

    @Column(name = "end_line")
    private Integer endLine;

    @Column(name = "historical_failure_count", nullable = false)
    private int historicalFailureCount;

    @Column(name = "last_status", length = 32)
    private String lastStatus;

    @Column(name = "last_duration_ms")
    private Long lastDurationMs;

    @OneToMany(mappedBy = "testCase", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<TestSymbolMappingEntity> symbolMappings = new ArrayList<>();

    public Long getId() {
        return id;
    }

    public RepositoryEntity getRepository() {
        return repository;
    }

    public void setRepository(RepositoryEntity repository) {
        this.repository = repository;
    }

    public String getClassName() {
        return className;
    }

    public void setClassName(String className) {
        this.className = className;
    }

    public String getMethodName() {
        return methodName;
    }

    public void setMethodName(String methodName) {
        this.methodName = methodName;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public TestFramework getFramework() {
        return framework;
    }

    public void setFramework(TestFramework framework) {
        this.framework = framework;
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

    public int getHistoricalFailureCount() {
        return historicalFailureCount;
    }

    public void setHistoricalFailureCount(int historicalFailureCount) {
        this.historicalFailureCount = historicalFailureCount;
    }

    public String getLastStatus() {
        return lastStatus;
    }

    public void setLastStatus(String lastStatus) {
        this.lastStatus = lastStatus;
    }

    public Long getLastDurationMs() {
        return lastDurationMs;
    }

    public void setLastDurationMs(Long lastDurationMs) {
        this.lastDurationMs = lastDurationMs;
    }

    public List<TestSymbolMappingEntity> getSymbolMappings() {
        return symbolMappings;
    }

    public void addSymbolMapping(TestSymbolMappingEntity mapping) {
        mapping.setTestCase(this);
        this.symbolMappings.add(mapping);
    }

    public void clearSymbolMappings() {
        this.symbolMappings.clear();
    }
}
