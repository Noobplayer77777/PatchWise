package dev.patchwise.patch.persistence;

import dev.patchwise.diagnosis.persistence.DiagnosisEntity;
import dev.patchwise.patch.model.PatchVerdict;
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
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(name = "patch_proposals")
public class PatchProposalEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "diagnosis_id", nullable = false)
    private DiagnosisEntity diagnosis;

    @Column(name = "patch_text", nullable = false, columnDefinition = "TEXT")
    private String patchText;

    @Column(name = "changed_files_json", nullable = false, columnDefinition = "TEXT")
    private String changedFilesJson;

    @Column(name = "lines_added", nullable = false)
    private int linesAdded;

    @Column(name = "lines_removed", nullable = false)
    private int linesRemoved;

    @Column(name = "hunk_count", nullable = false)
    private int hunkCount;

    @Column(name = "provider_name", nullable = false, length = 64)
    private String providerName;

    @Column(name = "model_name", nullable = false, length = 128)
    private String modelName;

    @Enumerated(EnumType.STRING)
    @Column(name = "verification_status", nullable = false, length = 32)
    private PatchVerdict verificationStatus;

    @Column(name = "base_identity", length = 255)
    private String baseIdentity;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "manual_approved", nullable = false)
    private boolean manualApproved;

    @Column(name = "approved_at")
    private Instant approvedAt;

    public Long getId() {
        return id;
    }

    public DiagnosisEntity getDiagnosis() {
        return diagnosis;
    }

    public void setDiagnosis(DiagnosisEntity diagnosis) {
        this.diagnosis = diagnosis;
    }

    public String getPatchText() {
        return patchText;
    }

    public void setPatchText(String patchText) {
        this.patchText = patchText;
    }

    public String getChangedFilesJson() {
        return changedFilesJson;
    }

    public void setChangedFilesJson(String changedFilesJson) {
        this.changedFilesJson = changedFilesJson;
    }

    public int getLinesAdded() {
        return linesAdded;
    }

    public void setLinesAdded(int linesAdded) {
        this.linesAdded = linesAdded;
    }

    public int getLinesRemoved() {
        return linesRemoved;
    }

    public void setLinesRemoved(int linesRemoved) {
        this.linesRemoved = linesRemoved;
    }

    public int getHunkCount() {
        return hunkCount;
    }

    public void setHunkCount(int hunkCount) {
        this.hunkCount = hunkCount;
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

    public PatchVerdict getVerificationStatus() {
        return verificationStatus;
    }

    public void setVerificationStatus(PatchVerdict verificationStatus) {
        this.verificationStatus = verificationStatus;
    }

    public String getBaseIdentity() {
        return baseIdentity;
    }

    public void setBaseIdentity(String baseIdentity) {
        this.baseIdentity = baseIdentity;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public boolean isManualApproved() {
        return manualApproved;
    }

    public void setManualApproved(boolean manualApproved) {
        this.manualApproved = manualApproved;
    }

    public Instant getApprovedAt() {
        return approvedAt;
    }

    public void setApprovedAt(Instant approvedAt) {
        this.approvedAt = approvedAt;
    }
}
