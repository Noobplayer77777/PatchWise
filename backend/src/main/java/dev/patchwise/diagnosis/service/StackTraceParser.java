package dev.patchwise.diagnosis.service;

import dev.patchwise.ingestion.persistence.SourceFileEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Parses Java stack traces into structured frames and explicitly marks unresolved frames.
 */
@Component
public class StackTraceParser {

    private static final Pattern FRAME_PATTERN = Pattern.compile(
            "^\\s*at\\s+(?:[A-Za-z0-9_.-]+/)?([A-Za-z0-9_$.]+)\\.([A-Za-z0-9_$<>]+)\\(([^:)]+)(?::(\\d+))?\\)");

    public ParsedStackTrace parse(String stackTrace, List<SourceFileEntity> repoFiles) {
        if (stackTrace == null || stackTrace.isBlank()) {
            return new ParsedStackTrace(null, null, List.of());
        }

        String[] lines = stackTrace.split("\\R");
        String exceptionType = null;
        String message = null;
        List<StackFrame> frames = new ArrayList<>();

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            Matcher matcher = FRAME_PATTERN.matcher(trimmed);
            if (matcher.find()) {
                String className = matcher.group(1);
                String methodName = matcher.group(2);
                String fileName = matcher.group(3);
                Integer lineNumber = matcher.group(4) != null ? Integer.parseInt(matcher.group(4)) : null;

                String resolvedPath = resolveFilePath(className, fileName, repoFiles);
                boolean resolved = resolvedPath != null && lineNumber != null;

                frames.add(new StackFrame(
                        trimmed,
                        className,
                        methodName,
                        fileName,
                        lineNumber,
                        resolvedPath,
                        resolved));
            } else if (exceptionType == null && !trimmed.startsWith("Caused by:") && !trimmed.startsWith("...")) {
                int colonIdx = trimmed.indexOf(':');
                if (colonIdx > 0) {
                    exceptionType = trimmed.substring(0, colonIdx).trim();
                    message = trimmed.substring(colonIdx + 1).trim();
                } else {
                    exceptionType = trimmed;
                }
            }
        }

        return new ParsedStackTrace(exceptionType, message, frames);
    }

    private String resolveFilePath(String className, String fileName, List<SourceFileEntity> repoFiles) {
        if (fileName == null || fileName.equals("Unknown Source") || fileName.equals("Native Method")) {
            return null;
        }
        String cleanClass = className.contains("$")
                ? className.substring(0, className.indexOf('$'))
                : className;
        String packageSuffix = cleanClass.replace('.', '/') + ".java";

        for (SourceFileEntity file : repoFiles) {
            String rel = file.getRelativePath().replace('\\', '/');
            if (rel.endsWith(packageSuffix)) {
                return rel;
            }
        }
        return null;
    }

    public record ParsedStackTrace(
            String exceptionType,
            String message,
            List<StackFrame> frames) {
    }

    public record StackFrame(
            String rawLine,
            String className,
            String methodName,
            String fileName,
            Integer lineNumber,
            String resolvedFilePath,
            boolean resolved) {
    }
}
