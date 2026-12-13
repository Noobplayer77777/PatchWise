package dev.patchwise.diagnosis.persistence;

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
@Table(name = "diagnoses")
public class DiagnosisEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "failure_id", nullable = false)
    private FailureRecordEntity failure;

    @Column(name = "provider_name", nullable = false, length = 64)
    private String providerName;

    @Column(name = "model_name", nullable = false, length = 128)
    private String modelName;

    @Column(name = "verification_status", nullable = false, length = 32)
    private String verificationStatus;

    @Column(name = "summary", nullable = false, columnDefinition = "TEXT")
    private String summary;

    @Column(name = "likely_root_cause", nullable = false, columnDefinition = "TEXT")
    private String likelyRootCause;

    @Column(name = "confidence", nullable = false)
    private double confidence;

    @Column(name = "diagnosis_json", nullable = false, columnDefinition = "TEXT")
    private String diagnosisJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Long getId() {
        return id;
    }

    public FailureRecordEntity getFailure() {
        return failure;
    }

    public void setFailure(FailureRecordEntity failure) {
        this.failure = failure;
    }

    public String getProviderName() {
        return providerName;
    }

    public void setProviderName(String providerName) {
        this.providerName = providerName;
    }

    public String getModelName() {
        return modelName;
    }

    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    public String getVerificationStatus() {
        return verificationStatus;
    }

    public void setVerificationStatus(String verificationStatus) {
        this.verificationStatus = verificationStatus;
    }

    public String getSummary() {
        return summary;
    }

    public void setSummary(String summary) {
        this.summary = summary;
    }

    public String getLikelyRootCause() {
        return likelyRootCause;
    }

    public void setLikelyRootCause(String likelyRootCause) {
        this.likelyRootCause = likelyRootCause;
    }

    public double getConfidence() {
        return confidence;
    }

    public void setConfidence(double confidence) {
        this.confidence = confidence;
    }

    public String getDiagnosisJson() {
        return diagnosisJson;
    }

    public void setDiagnosisJson(String diagnosisJson) {
        this.diagnosisJson = diagnosisJson;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }
}
