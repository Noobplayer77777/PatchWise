package dev.patchwise.diagnosis.provider;

import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import java.util.List;

public interface DiagnosisAiProvider {

    String providerName();

    String modelName();

    ProviderResponse diagnose(DiagnosisPrompt prompt);

    record DiagnosisPrompt(
            String failedTestName,
            String exceptionType,
            String redactedErrorMessage,
            String redactedStackTrace,
            List<EvidenceFragment> evidenceFragments,
            String renderedPrompt) {
    }

    record ProviderResponse(
            String rawJson,
            long durationMs) {
    }
}
