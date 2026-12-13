package dev.patchwise.diagnosis.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.patchwise.diagnosis.provider.DiagnosisAiProperties;
import dev.patchwise.diagnosis.provider.DiagnosisAiProvider.DiagnosisPrompt;
import dev.patchwise.diagnosis.provider.OllamaDiagnosisProvider;
import dev.patchwise.diagnosis.provider.ProviderUnavailableException;
import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import dev.patchwise.diagnosis.service.StackTraceParser.ParsedStackTrace;
import dev.patchwise.ingestion.persistence.SourceFileEntity;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class DiagnosisUnitTest {

    private final SecretRedactor redactor = new SecretRedactor();
    private final StackTraceParser stackTraceParser = new StackTraceParser();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final DiagnosisResponseValidator validator = new DiagnosisResponseValidator(objectMapper);

    @Test
    void redactsSecretsTokensAndCredentials() {
        String raw = "API_KEY=supersecret123 Authorization: Bearer abcdef12345678 sk-1234567890abcdef "
                + "jdbc:postgresql://admin:mySecretPass@localhost:5433/patchwise";

        String redacted = redactor.redact(raw);

        assertThat(redacted).doesNotContain("supersecret123");
        assertThat(redacted).doesNotContain("abcdef12345678");
        assertThat(redacted).doesNotContain("sk-1234567890abcdef");
        assertThat(redacted).doesNotContain("mySecretPass");
        assertThat(redacted).contains("[REDACTED]");
    }

    @Test
    void parsesResolvedAndUnresolvedStackFrames() {
        SourceFileEntity calcFile = new SourceFileEntity();
        calcFile.setRelativePath("src/main/java/com/example/billing/TaxCalculator.java");

        String trace = """
                org.opentest4j.AssertionFailedError: expected: <100> but was: <0>
                \tat com.example.billing.TaxCalculator.computeTax(TaxCalculator.java:6)
                \tat org.junit.jupiter.api.Assertions.assertEquals(Assertions.java:545)
                \tat java.base/java.lang.reflect.Method.invoke(Native Method)
                """;

        ParsedStackTrace parsed = stackTraceParser.parse(trace, List.of(calcFile));

        assertThat(parsed.exceptionType()).isEqualTo("org.opentest4j.AssertionFailedError");
        assertThat(parsed.message()).isEqualTo("expected: <100> but was: <0>");
        assertThat(parsed.frames()).hasSize(3);

        assertThat(parsed.frames().get(0).resolved()).isTrue();
        assertThat(parsed.frames().get(0).resolvedFilePath())
                .isEqualTo("src/main/java/com/example/billing/TaxCalculator.java");
        assertThat(parsed.frames().get(0).lineNumber()).isEqualTo(6);

        assertThat(parsed.frames().get(1).resolved()).isFalse();
        assertThat(parsed.frames().get(1).resolvedFilePath()).isNull();
        assertThat(parsed.frames().get(2).resolved()).isFalse();
    }

    @Test
    void rejectsMalformedJsonAndUnsupportedEvidenceClaims() {
        List<EvidenceFragment> evidence = List.of(
                new EvidenceFragment("EV-1", "STACK_FRAME", "TaxCalculator.java", 1, 10, "code", false));

        assertThatThrownBy(() -> validator.validate("not-json", evidence))
                .isInstanceOf(DiagnosisValidationException.class)
                .hasMessageContaining("not valid JSON");

        String unsupportedClaimJson = """
                {
                  "summary": "Test failed",
                  "likelyRootCause": "Bug in tax",
                  "confidence": 0.8,
                  "evidenceItems": [{"evidenceId": "EV-999", "claim": "Fabricated reference"}],
                  "affectedSymbols": ["TaxCalculator"],
                  "suggestedNextInvestigationSteps": ["Check line 5"],
                  "proposedFixDescription": "Fix tax formula"
                }
                """;

        assertThatThrownBy(() -> validator.validate(unsupportedClaimJson, evidence))
                .isInstanceOf(DiagnosisValidationException.class)
                .hasMessageContaining("unknown evidenceId 'EV-999'");
    }

    @Test
    void failsClearlyWhenOllamaIsUnavailable() {
        DiagnosisAiProperties props = new DiagnosisAiProperties();
        props.getOllama().setBaseUrl("http://localhost:19999");
        props.getOllama().setTimeoutSeconds(2);
        OllamaDiagnosisProvider ollama = new OllamaDiagnosisProvider(props, objectMapper);

        DiagnosisPrompt prompt = new DiagnosisPrompt(
                "com.example.Test#m", "AssertionError", "boom", "trace", List.of(), "prompt");

        assertThatThrownBy(() -> ollama.diagnose(prompt))
                .isInstanceOf(ProviderUnavailableException.class)
                .hasMessageContaining("Ollama is unavailable");
    }
}
