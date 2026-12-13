package dev.patchwise.diagnosis.service;

import dev.patchwise.diagnosis.service.DiagnosisContextRetriever.EvidenceFragment;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Validates AI provider JSON against the required diagnosis schema and ensures every claim cites supplied evidence.
 */
@Component
public class DiagnosisResponseValidator {

    private final ObjectMapper objectMapper;

    public DiagnosisResponseValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public ValidatedDiagnosis validate(String rawJson, List<EvidenceFragment> suppliedEvidence) {
        if (rawJson == null || rawJson.isBlank()) {
            throw new DiagnosisValidationException("Model output is empty");
        }

        JsonNode root;
        try {
            root = objectMapper.readTree(rawJson);
        } catch (Exception ex) {
            throw new DiagnosisValidationException("Model output is not valid JSON: " + ex.getMessage(), ex);
        }

        if (!root.isObject()) {
            throw new DiagnosisValidationException("Model output must be a JSON object");
        }

        String summary = requireNonBlankText(root, "summary");
        String likelyRootCause = requireNonBlankText(root, "likelyRootCause");
        double confidence = requireConfidence(root);
        String proposedFixDescription = requireNonBlankText(root, "proposedFixDescription");

        Set<String> validEvidenceIds = new HashSet<>();
        for (EvidenceFragment fragment : suppliedEvidence) {
            validEvidenceIds.add(fragment.evidenceId());
        }

        JsonNode evidenceNode = root.get("evidenceItems");
        if (evidenceNode == null || !evidenceNode.isArray()) {
            throw new DiagnosisValidationException("Missing or invalid 'evidenceItems' array");
        }
        if (!suppliedEvidence.isEmpty() && evidenceNode.isEmpty()) {
            throw new DiagnosisValidationException("Diagnosis must cite at least one supplied evidence item");
        }

        List<EvidenceClaim> evidenceItems = new ArrayList<>();
        for (JsonNode item : evidenceNode) {
            if (!item.isObject()) {
                throw new DiagnosisValidationException("Each item in 'evidenceItems' must be an object");
            }
            String evId = requireNonBlankText(item, "evidenceId");
            String claim = requireNonBlankText(item, "claim");
            if (!validEvidenceIds.contains(evId)) {
                throw new DiagnosisValidationException(
                        "Unsupported claim: references unknown evidenceId '" + evId + "'");
            }
            evidenceItems.add(new EvidenceClaim(evId, claim));
        }

        List<String> affectedSymbols = requireStringArray(root, "affectedSymbols");
        List<String> nextSteps = requireStringArray(root, "suggestedNextInvestigationSteps");
        if (nextSteps.isEmpty()) {
            throw new DiagnosisValidationException("'suggestedNextInvestigationSteps' must not be empty");
        }

        return new ValidatedDiagnosis(
                summary,
                likelyRootCause,
                confidence,
                evidenceItems,
                affectedSymbols,
                nextSteps,
                proposedFixDescription);
    }

    private String requireNonBlankText(JsonNode obj, String field) {
        JsonNode node = obj.get(field);
        if (node == null || !node.isString() || node.asText().isBlank()) {
            throw new DiagnosisValidationException("Missing or blank required field '" + field + "'");
        }
        return node.asText().trim();
    }

    private double requireConfidence(JsonNode obj) {
        JsonNode node = obj.get("confidence");
        if (node == null || !node.isNumber()) {
            throw new DiagnosisValidationException("Missing or non-numeric 'confidence'");
        }
        double value = node.asDouble();
        if (Double.isNaN(value) || value < 0.0 || value > 1.0) {
            throw new DiagnosisValidationException("'confidence' must be between 0.0 and 1.0");
        }
        return value;
    }

    private List<String> requireStringArray(JsonNode obj, String field) {
        JsonNode node = obj.get(field);
        if (node == null || !node.isArray()) {
            throw new DiagnosisValidationException("Missing or invalid array field '" + field + "'");
        }
        List<String> values = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isString() || item.asText().isBlank()) {
                throw new DiagnosisValidationException("Field '" + field + "' must contain non-blank strings");
            }
            values.add(item.asText().trim());
        }
        return values;
    }

    public record ValidatedDiagnosis(
            String summary,
            String likelyRootCause,
            double confidence,
            List<EvidenceClaim> evidenceItems,
            List<String> affectedSymbols,
            List<String> suggestedNextInvestigationSteps,
            String proposedFixDescription) {
    }

    public record EvidenceClaim(
            String evidenceId,
            String claim) {
    }
}
