package dev.patchwise.risk.persistence;

import dev.patchwise.ingestion.persistence.RepositoryEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "engineering_history_events")
public class EngineeringHistoryEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "repository_id", nullable = false)
    private RepositoryEntity repository;

    @Column(name = "event_type", nullable = false, length = 64)
    private String eventType;

    @Column(name = "changed_symbols_json", nullable = false, columnDefinition = "TEXT")
    private String changedSymbolsJson;

    @Column(name = "selected_tests_json", nullable = false, columnDefinition = "TEXT")
    private String selectedTestsJson;

    @Column(name = "failure_count", nullable = false)
    private int failureCount;

    @Column(name = "verification_failed", nullable = false)
    private boolean verificationFailed;

    @Column(name = "risk_score")
    private Double riskScore;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(name = "synthetic", nullable = false)
    private boolean synthetic;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    public Long getId() {
        return id;
    }

    public RepositoryEntity getRepository() {
        return repository;
    }

    public void setRepository(RepositoryEntity repository) {
        this.repository = repository;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public String getChangedSymbolsJson() {
        return changedSymbolsJson;
    }

    public void setChangedSymbolsJson(String changedSymbolsJson) {
        this.changedSymbolsJson = changedSymbolsJson;
    }

    public String getSelectedTestsJson() {
        return selectedTestsJson;
    }

    public void setSelectedTestsJson(String selectedTestsJson) {
        this.selectedTestsJson = selectedTestsJson;
    }

    public int getFailureCount() {
        return failureCount;
    }

    public void setFailureCount(int failureCount) {
        this.failureCount = failureCount;
    }

    public boolean isVerificationFailed() {
        return verificationFailed;
    }

    public void setVerificationFailed(boolean verificationFailed) {
        this.verificationFailed = verificationFailed;
    }

    public Double getRiskScore() {
        return riskScore;
    }

    public void setRiskScore(Double riskScore) {
        this.riskScore = riskScore;
    }

    public long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(long durationMs) {
        this.durationMs = durationMs;
    }

    public boolean isSynthetic() {
        return synthetic;
    }

    public void setSynthetic(boolean synthetic) {
        this.synthetic = synthetic;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Instant recordedAt) {
        this.recordedAt = recordedAt;
    }
}
