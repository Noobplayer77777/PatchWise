package dev.patchwise.patch.provider;

import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import org.springframework.stereotype.Component;

/**
 * Deterministic mock patch provider for tests and offline verification.
 */
@Component
public class MockPatchProvider implements PatchGenerationProvider {

    @Override
    public String providerName() {
        return "mock";
    }

    @Override
    public String modelName() {
        return "patchwise-mock-patch-v1";
    }

    @Override
    public GeneratedPatch generatePatch(PatchPrompt prompt) {
        long startNanos = System.nanoTime();
        if (prompt.customPatchText() != null && !prompt.customPatchText().isBlank()) {
            long durationMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
            return new GeneratedPatch(prompt.customPatchText(), durationMs);
        }

        // Generate a deterministic unified diff for the primary stack-frame evidence if recognized
        for (EvidenceFragment fragment : prompt.evidenceFragments()) {
            if ("STACK_FRAME".equals(fragment.sourceKind()) && fragment.filePath() != null
                    && fragment.filePath().endsWith("TaxCalculator.java")) {
                String diff = """
                        --- a/%s
                        +++ b/%s
                        @@ -3,6 +3,6 @@
                         public class TaxCalculator {
                         
                             public int computeTax(int subtotalCents) {
                        -        return 0;
                        +        return (subtotalCents * 10) / 100;
                             }
                         }
                        """.formatted(fragment.filePath(), fragment.filePath());
                long durationMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
                return new GeneratedPatch(diff, durationMs);
            }
        }

        long durationMs = Math.max(1L, (System.nanoTime() - startNanos) / 1_000_000L);
        return new GeneratedPatch("", durationMs);
    }
}
