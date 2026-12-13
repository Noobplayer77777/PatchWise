package dev.patchwise.patch.provider;

import dev.patchwise.diagnosis.provider.DiagnosisAiProperties;
import dev.patchwise.diagnosis.provider.ProviderUnavailableException;
import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Local Ollama unified-diff patch generator behind configuration.
 */
@Component
public class OllamaPatchProvider implements PatchGenerationProvider {

    private final DiagnosisAiProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OllamaPatchProvider(DiagnosisAiProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    @Override
    public String providerName() {
        return "ollama";
    }

    @Override
    public String modelName() {
        return properties.getOllama().getModel();
    }

    @Override
    public GeneratedPatch generatePatch(PatchPrompt prompt) {
        String baseUrl = properties.getOllama().getBaseUrl().replaceAll("/+$", "");
        URI endpoint = URI.create(baseUrl + "/api/generate");
        long startNanos = System.nanoTime();

        StringBuilder rendered = new StringBuilder();
        rendered.append("Return ONLY a valid unified diff (--- a/... +++ b/... @@ ... @@) with no markdown fences.\n");
        rendered.append("Failed test: ").append(prompt.failedTestName()).append('\n');
        rendered.append("Root cause: ").append(prompt.likelyRootCause()).append('\n');
        rendered.append("Proposed fix: ").append(prompt.proposedFixDescription()).append("\n\n");
        for (EvidenceFragment frag : prompt.evidenceFragments()) {
            rendered.append("[").append(frag.evidenceId()).append("] ").append(frag.filePath()).append('\n');
            rendered.append(frag.content()).append("\n\n");
        }

        try {
            String requestBody = objectMapper.writeValueAsString(Map.of(
                    "model", modelName(),
                    "prompt", rendered.toString(),
                    "stream", false));

            HttpRequest request = HttpRequest.newBuilder(endpoint)
                    .timeout(Duration.ofSeconds(properties.getOllama().getTimeoutSeconds()))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new ProviderUnavailableException(
                        "Ollama returned HTTP " + response.statusCode() + " from " + endpoint);
            }

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode out = root.get("response");
            if (out == null || out.asText().isBlank()) {
                throw new ProviderUnavailableException("Ollama returned an empty patch response");
            }
            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            return new GeneratedPatch(out.asText(), durationMs);
        } catch (ProviderUnavailableException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ProviderUnavailableException(
                    "Ollama is unavailable at " + baseUrl + ": " + ex.getMessage(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ProviderUnavailableException("Interrupted while calling Ollama at " + baseUrl, ex);
        }
    }
}
