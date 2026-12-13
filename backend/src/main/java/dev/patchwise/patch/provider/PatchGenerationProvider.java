package dev.patchwise.patch.provider;

import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import java.util.List;

public interface PatchGenerationProvider {

    String providerName();

    String modelName();

    GeneratedPatch generatePatch(PatchPrompt prompt);

    record PatchPrompt(
            Long diagnosisId,
            String failedTestName,
            String likelyRootCause,
            String proposedFixDescription,
            List<EvidenceFragment> evidenceFragments,
            String customPatchText) {
    }

    record GeneratedPatch(
            String unifiedDiff,
            long durationMs) {
    }
}
