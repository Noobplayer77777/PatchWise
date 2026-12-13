package dev.patchwise.tests.service;

import java.nio.file.Path;
import java.util.List;

public interface TestRunner {

    RunnerExecutionResult compile(Path projectRoot);

    RunnerExecutionResult runTests(Path projectRoot, List<String> testSelectors);

    record RunnerExecutionResult(
            int exitCode,
            long durationMs,
            String stdout,
            String stderr,
            List<ExecutedTestCase> testCases) {
    }

    record ExecutedTestCase(
            String className,
            String methodName,
            String status,
            long durationMs,
            String failureMessage,
            String failureStackTrace) {
    }
}
