package dev.patchwise.diagnosis.provider;

import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/**
 * Deterministic mock AI provider for offline development and automated tests.
 */
@Component
public class MockDiagnosisProvider implements DiagnosisAiProvider {

    private final ObjectMapper objectMapper;

    public MockDiagnosisProvider(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public String providerName() {
        return "mock";
    }

    @Override
    public String modelName() {
        return "patchwise-deterministic-mock-v1";
    }

    @Override
    public ProviderResponse diagnose(DiagnosisPrompt prompt) {
        long startNanos = System.nanoTime();
        List<EvidenceFragment> fragments = prompt.evidenceFragments();
        String primaryEv = fragments.isEmpty() ? null : fragments.get(0).evidenceId();

        List<MockEvidenceItem> evidenceItems = new ArrayList<>();
        List<String> affectedSymbols = new ArrayList<>();
        for (EvidenceFragment fragment : fragments) {
            String desc = fragment.filePath() != null
                    ? "Observed " + fragment.sourceKind() + " in " + fragment.filePath()
                    + " (lines " + fragment.startLine() + "-" + fragment.endLine() + ")"
                    : "Observed " + fragment.sourceKind();
            evidenceItems.add(new MockEvidenceItem(fragment.evidenceId(), desc));
            if (fragment.filePath() != null) {
                affectedSymbols.add(fragment.filePath());
            }
        }

        if (affectedSymbols.isEmpty() && prompt.failedTestName() != null) {
            affectedSymbols.add(prompt.failedTestName());
        }

        String exceptionLabel = prompt.exceptionType() != null ? prompt.exceptionType() : "TestFailure";
        String summary = "Test " + prompt.failedTestName() + " failed with " + exceptionLabel
                + (primaryEv != null ? " (grounded in " + primaryEv + ")" : "") + ".";

        String likelyRootCause = primaryEv != null
                ? "Hypothesis based on " + primaryEv + ": behavior in the referenced code path diverged from the test assertion."
                : "Insufficient repository source evidence; inspect test output and stack trace.";

        MockDiagnosisPayload payload = new MockDiagnosisPayload(
                summary,
                likelyRootCause,
                primaryEv != null ? 0.72 : 0.35,
                evidenceItems,
                affectedSymbols,
                List.of(
                        "Inspect the failing assertion and stack frame source lines.",
                        "Verify recent changes to dependent production methods."),
                "Proposed fix (unverified): align the production return value or test expectation after manual inspection.");

        try {
            String json = objectMapper.writeValueAsString(payload);
            long durationMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
            return new ProviderResponse(json, durationMs);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to serialize mock diagnosis payload", ex);
        }
    }

    private record MockDiagnosisPayload(
            String summary,
            String likelyRootCause,
            double confidence,
            List<MockEvidenceItem> evidenceItems,
            List<String> affectedSymbols,
            List<String> suggestedNextInvestigationSteps,
            String proposedFixDescription) {
    }

    private record MockEvidenceItem(
            String evidenceId,
            String claim) {
    }
}
