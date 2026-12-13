package dev.patchwise.risk.service;

import dev.patchwise.diagnosis.service.SecretRedactor;
import dev.patchwise.ingestion.persistence.RepositoryEntity;
import dev.patchwise.ingestion.persistence.RepositoryJpaRepository;
import dev.patchwise.ingestion.service.RepositoryNotFoundException;
import dev.patchwise.risk.persistence.EngineeringHistoryEntity;
import dev.patchwise.risk.persistence.EngineeringHistoryJpaRepository;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Records privacy-safe local engineering history events and exports them as JSON or CSV.
 */
@Service
public class HistoryDatasetService {

    private final RepositoryJpaRepository repositoryJpaRepository;
    private final EngineeringHistoryJpaRepository historyJpaRepository;
    private final SecretRedactor secretRedactor;
    private final ObjectMapper objectMapper;

    public HistoryDatasetService(
            RepositoryJpaRepository repositoryJpaRepository,
            EngineeringHistoryJpaRepository historyJpaRepository,
            SecretRedactor secretRedactor,
            ObjectMapper objectMapper) {
        this.repositoryJpaRepository = repositoryJpaRepository;
        this.historyJpaRepository = historyJpaRepository;
        this.secretRedactor = secretRedactor;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public HistoryEventView recordEvent(
            Long repositoryId,
            String eventType,
            List<String> changedSymbols,
            List<String> selectedTests,
            int failureCount,
            boolean verificationFailed,
            Double riskScore,
            long durationMs,
            boolean synthetic) {
        RepositoryEntity repo = repositoryJpaRepository.findById(repositoryId)
                .orElseThrow(() -> new RepositoryNotFoundException(repositoryId));

        List<String> sanitizedSymbols = sanitizeList(changedSymbols, repo.getRootPath());
        List<String> sanitizedTests = sanitizeList(selectedTests, repo.getRootPath());

        EngineeringHistoryEntity entity = new EngineeringHistoryEntity();
        entity.setRepository(repo);
        entity.setEventType(eventType);
        entity.setChangedSymbolsJson(serialize(sanitizedSymbols));
        entity.setSelectedTestsJson(serialize(sanitizedTests));
        entity.setFailureCount(Math.max(0, failureCount));
        entity.setVerificationFailed(verificationFailed);
        entity.setRiskScore(riskScore);
        entity.setDurationMs(Math.max(0L, durationMs));
        entity.setSynthetic(synthetic);
        entity.setRecordedAt(Instant.now());

        EngineeringHistoryEntity saved = historyJpaRepository.save(entity);
        return toView(saved, sanitizedSymbols, sanitizedTests);
    }

    @Transactional(readOnly = true)
    public List<HistoryEventView> listHistory(Long repositoryId) {
        if (!repositoryJpaRepository.existsById(repositoryId)) {
            throw new RepositoryNotFoundException(repositoryId);
        }
        return historyJpaRepository.findByRepositoryIdOrderByRecordedAtDesc(repositoryId).stream()
                .map(e -> toView(e, deserialize(e.getChangedSymbolsJson()), deserialize(e.getSelectedTestsJson())))
                .toList();
    }

    @Transactional(readOnly = true)
    public String exportCsv(Long repositoryId) {
        List<HistoryEventView> events = listHistory(repositoryId);
        StringBuilder sb = new StringBuilder();
        sb.append("id,repositoryId,eventType,changedSymbolCount,selectedTestCount,failureCount,verificationFailed,riskScore,durationMs,synthetic,recordedAt\n");
        for (HistoryEventView e : events) {
            sb.append(e.id()).append(',')
                    .append(e.repositoryId()).append(',')
                    .append(escapeCsv(e.eventType())).append(',')
                    .append(e.changedSymbols().size()).append(',')
                    .append(e.selectedTests().size()).append(',')
                    .append(e.failureCount()).append(',')
                    .append(e.verificationFailed()).append(',')
                    .append(e.riskScore() != null ? e.riskScore() : "").append(',')
                    .append(e.durationMs()).append(',')
                    .append(e.synthetic()).append(',')
                    .append(e.recordedAt()).append('\n');
        }
        return sb.toString();
    }

    private List<String> sanitizeList(List<String> raw, String repoRoot) {
        if (raw == null) {
            return List.of();
        }
        String normRoot = repoRoot != null ? repoRoot.replace('\\', '/') : "";
        return raw.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> {
                    String clean = secretRedactor.redact(s.trim().replace('\\', '/'));
                    if (!normRoot.isEmpty() && clean.startsWith(normRoot)) {
                        clean = clean.substring(normRoot.length()).replaceFirst("^/+", "");
                    } else if (!normRoot.isEmpty() && (clean.matches("^[A-Za-z]:/.*") || clean.startsWith("/"))) {
                        try {
                            Path realClean = Path.of(clean).toRealPath();
                            Path realRoot = Path.of(normRoot).toRealPath();
                            if (realClean.startsWith(realRoot)) {
                                clean = realRoot.relativize(realClean).toString().replace('\\', '/');
                            }
                        } catch (Exception ignored) {
                            // keep redacted string if path does not exist on disk
                        }
                    }
                    return clean;
                })
                .distinct()
                .sorted()
                .toList();
    }

    private String serialize(List<String> list) {
        try {
            return objectMapper.writeValueAsString(list);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private List<String> deserialize(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String escapeCsv(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private HistoryEventView toView(
            EngineeringHistoryEntity entity,
            List<String> symbols,
            List<String> tests) {
        return new HistoryEventView(
                entity.getId(),
                entity.getRepository().getId(),
                entity.getEventType(),
                symbols,
                tests,
                entity.getFailureCount(),
                entity.isVerificationFailed(),
                entity.getRiskScore(),
                entity.getDurationMs(),
                entity.isSynthetic(),
                entity.getRecordedAt());
    }

    public record HistoryEventView(
            Long id,
            Long repositoryId,
            String eventType,
            List<String> changedSymbols,
            List<String> selectedTests,
            int failureCount,
            boolean verificationFailed,
            Double riskScore,
            long durationMs,
            boolean synthetic,
            Instant recordedAt) {
    }
}
