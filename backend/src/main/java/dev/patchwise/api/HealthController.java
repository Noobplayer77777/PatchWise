package dev.patchwise.api;

import dev.patchwise.diagnosis.provider.DiagnosisAiProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = "http://localhost:5173")
public class HealthController {

    private final String applicationName;
    private final String version;
    private final JdbcTemplate jdbcTemplate;
    private final DiagnosisAiProperties diagnosisProperties;
    private final HttpClient httpClient;

    public HealthController(
            @Value("${spring.application.name:patchwise-backend}") String applicationName,
            @Value("${patchwise.version:0.1.0-SNAPSHOT}") String version,
            JdbcTemplate jdbcTemplate,
            DiagnosisAiProperties diagnosisProperties) {
        this.applicationName = applicationName;
        this.version = version;
        this.jdbcTemplate = jdbcTemplate;
        this.diagnosisProperties = diagnosisProperties;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(800))
                .build();
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        String dbStatus = checkDatabase();
        String ollamaStatus = checkOllama();

        Map<String, String> checks = new LinkedHashMap<>();
        checks.put("backend", "UP");
        checks.put("database", dbStatus);
        checks.put("ollama", ollamaStatus);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", "UP".equals(dbStatus) ? "UP" : "DEGRADED");
        response.put("service", applicationName);
        response.put("version", version);
        response.put("timestamp", Instant.now().toString());
        response.put("checks", checks);
        return response;
    }

    private String checkDatabase() {
        try {
            Integer result = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            return result != null && result == 1 ? "UP" : "DOWN";
        } catch (Exception ex) {
            return "DOWN";
        }
    }

    private String checkOllama() {
        String baseUrl = diagnosisProperties.getOllama().getBaseUrl().replaceAll("/+$", "");
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(baseUrl + "/api/tags"))
                    .timeout(Duration.ofMillis(800))
                    .GET()
                    .build();
            HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
            return (resp.statusCode() >= 200 && resp.statusCode() < 300) ? "UP" : "UNAVAILABLE";
        } catch (Exception ex) {
            return "UNAVAILABLE";
        }
    }
}
