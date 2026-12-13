package dev.patchwise.tests.service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import org.springframework.stereotype.Component;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * Safely executes Maven tests using a project Maven wrapper or an explicitly configured Maven command.
 */
@Component
public class MavenTestRunner implements TestRunner {

    private static final Pattern SAFE_SELECTOR_PATTERN = Pattern.compile("^[A-Za-z0-9_.$#+,]+$");
    private static final int MAX_OUTPUT_CHARS = 65_536;

    private final TestRunnerProperties properties;

    public MavenTestRunner(TestRunnerProperties properties) {
        this.properties = properties;
    }

    @Override
    public RunnerExecutionResult compile(Path projectRoot) {
        Path normalizedRoot = projectRoot.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedRoot.resolve("pom.xml"))) {
            throw new IllegalArgumentException("No pom.xml found in repository: " + normalizedRoot);
        }

        String executable = resolveMavenExecutable(normalizedRoot);
        List<String> command = List.of(executable, "test-compile");
        return executeMavenCommand(normalizedRoot, command, false);
    }

    @Override
    public RunnerExecutionResult runTests(Path projectRoot, List<String> testSelectors) {
        Path normalizedRoot = projectRoot.toAbsolutePath().normalize();
        if (!Files.isRegularFile(normalizedRoot.resolve("pom.xml"))) {
            throw new IllegalArgumentException("No pom.xml found in repository: " + normalizedRoot);
        }

        String executable = resolveMavenExecutable(normalizedRoot);
        List<String> command = new ArrayList<>();
        command.add(executable);
        command.add("test");
        command.add("-Dsurefire.failIfNoSpecifiedTests=false");

        if (testSelectors != null && !testSelectors.isEmpty()) {
            for (String selector : testSelectors) {
                if (!SAFE_SELECTOR_PATTERN.matcher(selector).matches()) {
                    throw new IllegalArgumentException("Unsafe test selector rejected: " + selector);
                }
            }
            command.add("-Dtest=" + String.join(",", testSelectors));
        }

        return executeMavenCommand(normalizedRoot, command, true);
    }

    private RunnerExecutionResult executeMavenCommand(
            Path normalizedRoot,
            List<String> command,
            boolean parseReports) {

        long startNanos = System.nanoTime();
        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(normalizedRoot.toFile());
        String javaHome = System.getProperty("java.home");
        if (javaHome != null && !javaHome.isBlank()) {
            pb.environment().putIfAbsent("JAVA_HOME", javaHome);
        }

        try {
            Process process = pb.start();
            byte[] stdoutBytes = process.getInputStream().readAllBytes();
            byte[] stderrBytes = process.getErrorStream().readAllBytes();
            boolean finished = process.waitFor(properties.getTimeoutSeconds(), TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException("Maven test execution timed out after "
                        + properties.getTimeoutSeconds() + "s");
            }

            long durationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
            String stdout = truncateOutput(new String(stdoutBytes, StandardCharsets.UTF_8));
            String stderr = truncateOutput(new String(stderrBytes, StandardCharsets.UTF_8));
            List<ExecutedTestCase> parsedCases = parseReports
                    ? parseSurefireReports(normalizedRoot.resolve("target/surefire-reports"))
                    : List.of();

            return new RunnerExecutionResult(process.exitValue(), durationMs, stdout, stderr, parsedCases);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to start Maven test runner: " + ex.getMessage(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while running Maven tests", ex);
        }
    }

    private String resolveMavenExecutable(Path projectRoot) {
        boolean isWindows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        Path wrapper = projectRoot.resolve(isWindows ? "mvnw.cmd" : "mvnw");
        if (Files.isRegularFile(wrapper)) {
            return wrapper.toString();
        }
        String configured = properties.getCommand();
        if (configured != null && !configured.isBlank()) {
            Path configuredPath = Path.of(configured.trim());
            if (Files.isRegularFile(configuredPath)) {
                return configuredPath.toAbsolutePath().normalize().toString();
            }
            throw new IllegalStateException("Configured Maven executable does not exist: " + configured);
        }
        throw new IllegalStateException(
                "No project Maven wrapper (mvnw/mvnw.cmd) or explicit patchwise.tests.runner.command configured");
    }

    private List<ExecutedTestCase> parseSurefireReports(Path reportsDir) {
        List<ExecutedTestCase> results = new ArrayList<>();
        if (!Files.isDirectory(reportsDir)) {
            return results;
        }

        try (var stream = Files.list(reportsDir)) {
            List<Path> xmlFiles = stream
                    .filter(p -> p.getFileName().toString().startsWith("TEST-") && p.toString().endsWith(".xml"))
                    .sorted()
                    .toList();

            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            DocumentBuilder builder = factory.newDocumentBuilder();

            for (Path xmlFile : xmlFiles) {
                Document doc = builder.parse(xmlFile.toFile());
                NodeList testCases = doc.getElementsByTagName("testcase");
                for (int i = 0; i < testCases.getLength(); i++) {
                    Element tc = (Element) testCases.item(i);
                    String className = tc.getAttribute("classname");
                    String methodName = tc.getAttribute("name");
                    long durationMs = parseDurationMs(tc.getAttribute("time"));

                    String status = "PASSED";
                    String failureMessage = null;
                    String stackTrace = null;

                    NodeList failures = tc.getElementsByTagName("failure");
                    NodeList errors = tc.getElementsByTagName("error");
                    NodeList skipped = tc.getElementsByTagName("skipped");

                    if (failures.getLength() > 0) {
                        status = "FAILED";
                        Element f = (Element) failures.item(0);
                        failureMessage = f.getAttribute("message");
                        stackTrace = f.getTextContent();
                    } else if (errors.getLength() > 0) {
                        status = "ERROR";
                        Element e = (Element) errors.item(0);
                        failureMessage = e.getAttribute("message");
                        stackTrace = e.getTextContent();
                    } else if (skipped.getLength() > 0) {
                        status = "SKIPPED";
                    }

                    results.add(new ExecutedTestCase(
                            className,
                            stripParameterizedSuffix(methodName),
                            status,
                            durationMs,
                            failureMessage,
                            stackTrace));
                }
            }
        } catch (Exception ignored) {
            // If XML parsing fails, caller still has stdout/stderr and exitCode.
        }
        return results;
    }

    private long parseDurationMs(String secondsAttr) {
        if (secondsAttr == null || secondsAttr.isBlank()) {
            return 0L;
        }
        try {
            return Math.round(Double.parseDouble(secondsAttr.trim()) * 1000.0);
        } catch (NumberFormatException ex) {
            return 0L;
        }
    }

    private String stripParameterizedSuffix(String name) {
        int bracket = name.indexOf('(');
        return bracket > 0 ? name.substring(0, bracket) : name;
    }

    private String truncateOutput(String text) {
        if (text == null || text.length() <= MAX_OUTPUT_CHARS) {
            return text;
        }
        return text.substring(0, MAX_OUTPUT_CHARS) + "\n...[OUTPUT TRUNCATED]";
    }
}
