package dev.patchwise.diagnosis.service;

import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Redacts credentials, tokens, and sensitive environment variables from logs and prompts.
 */
@Component
public class SecretRedactor {

    private static final Pattern KEY_VALUE_SECRET = Pattern.compile(
            "(?i)\\b([A-Z0-9_]*(?:API_KEY|SECRET|TOKEN|PASSWORD|PASSWD|PRIVATE_KEY|ACCESS_KEY|CLIENT_SECRET|CREDENTIAL)[A-Z0-9_]*)\\s*([:=])\\s*([^\\s,;\"'}\\]]+)");

    private static final Pattern BEARER_TOKEN = Pattern.compile(
            "(?i)(Bearer\\s+)[A-Za-z0-9._\\-+/=]{8,}");

    private static final Pattern PREFIXED_TOKEN = Pattern.compile(
            "\\b(?:sk-[A-Za-z0-9_\\-]{12,}|ghp_[A-Za-z0-9]{20,}|AKIA[0-9A-Z]{16})\\b");

    private static final Pattern URI_CREDENTIALS = Pattern.compile(
            "(https?|jdbc:postgresql|postgres|mysql|redis)://([^:\\s/@]+):([^@\\s/]+)@");

    public String redact(String input) {
        if (input == null || input.isEmpty()) {
            return input;
        }
        String result = KEY_VALUE_SECRET.matcher(input).replaceAll("$1$2[REDACTED]");
        result = BEARER_TOKEN.matcher(result).replaceAll("$1[REDACTED]");
        result = PREFIXED_TOKEN.matcher(result).replaceAll("[REDACTED_TOKEN]");
        result = URI_CREDENTIALS.matcher(result).replaceAll("$1://[REDACTED]:[REDACTED]@");
        return result;
    }
}
