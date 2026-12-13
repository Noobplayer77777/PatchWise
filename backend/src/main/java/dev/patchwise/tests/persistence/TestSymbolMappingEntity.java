package dev.patchwise.tests.persistence;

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
@Table(name = "test_symbol_mappings")
public class TestSymbolMappingEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "test_case_id", nullable = false)
    private TestCaseEntity testCase;

    @Column(name = "symbol_key", nullable = false, length = 1024)
    private String symbolKey;

    @Column(name = "symbol_qualified_name", nullable = false, length = 1024)
    private String symbolQualifiedName;

    @Column(name = "mapping_source", nullable = false, length = 32)
    private String mappingSource;

    public Long getId() {
        return id;
    }

    public TestCaseEntity getTestCase() {
        return testCase;
    }

    public void setTestCase(TestCaseEntity testCase) {
        this.testCase = testCase;
    }

    public String getSymbolKey() {
        return symbolKey;
    }

    public void setSymbolKey(String symbolKey) {
        this.symbolKey = symbolKey;
    }

    public String getSymbolQualifiedName() {
        return symbolQualifiedName;
    }

    public void setSymbolQualifiedName(String symbolQualifiedName) {
        this.symbolQualifiedName = symbolQualifiedName;
    }

    public String getMappingSource() {
        return mappingSource;
    }

    public void setMappingSource(String mappingSource) {
        this.mappingSource = mappingSource;
    }
}
