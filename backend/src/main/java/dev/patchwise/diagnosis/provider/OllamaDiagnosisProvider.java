package dev.patchwise.diagnosis.provider;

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
 * Local Ollama provider behind configuration. Fails clearly when Ollama is unavailable.
 */
@Component
public class OllamaDiagnosisProvider implements DiagnosisAiProvider {

    private final DiagnosisAiProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public OllamaDiagnosisProvider(DiagnosisAiProperties properties, ObjectMapper objectMapper) {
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
    public ProviderResponse diagnose(DiagnosisPrompt prompt) {
        String baseUrl = properties.getOllama().getBaseUrl().replaceAll("/+$", "");
        URI endpoint = URI.create(baseUrl + "/api/generate");
        long startNanos = System.nanoTime();

        try {
            String requestBody = objectMapper.writeValueAsString(Map.of(
                    "model", modelName(),
                    "prompt", prompt.renderedPrompt(),
                    "stream", false,
                    "format", "json"));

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
            JsonNode modelOutput = root.get("response");
            if (modelOutput == null || modelOutput.asText().isBlank()) {
                throw new ProviderUnavailableException("Ollama returned an empty response payload");
            }

            long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
            return new ProviderResponse(modelOutput.asText(), durationMs);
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
