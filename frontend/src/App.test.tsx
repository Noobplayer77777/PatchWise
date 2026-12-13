import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import App from './App';

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

function jsonResponse(data: unknown, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' },
  });
}

describe('PATCHWISE Dashboard', () => {
  it('renders error and retry state when backend is unreachable', async () => {
    vi.spyOn(globalThis, 'fetch').mockRejectedValue(new Error('Network down'));

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText(/BACKEND DISCONNECTED/i)).toBeInTheDocument();
      expect(screen.getByRole('button', { name: /Retry/i })).toBeInTheDocument();
    });
  });

  it('executes main workflow smoke test across overview, test selection, diagnosis, patch verification, and analytics', async () => {
    const fetchMock = vi.spyOn(globalThis, 'fetch').mockImplementation(async (input, init) => {
      const url = typeof input === 'string' ? input : input.toString();
      const method = init?.method ?? 'GET';

      if (url === '/api/health') {
        return jsonResponse({ status: 'UP', service: 'patchwise-backend', version: '0.1.0-SNAPSHOT', timestamp: '2026-12-13T00:00:00Z' });
      }
      if (url.startsWith('/api/repositories?')) {
        return jsonResponse({
          items: [
            {
              id: 1,
              name: 'billing-service',
              rootPath: '../samples/billing-service',
              lastIngestedAt: '2026-12-13T00:00:00Z',
              totalFiles: 7,
              totalTypes: 7,
              totalMethods: 10,
              totalImports: 8,
              totalTests: 4,
            },
          ],
          page: 0,
          size: 50,
          totalItems: 1,
          hasMore: false,
        });
      }
      if (url === '/api/repositories/1/overview') {
        return jsonResponse({
          id: 1,
          name: 'billing-service',
          rootPath: '../samples/billing-service',
          lastIngestedAt: '2026-12-13T00:00:00Z',
          totalFiles: 7,
          parsedFiles: 7,
          failedFiles: 0,
          totalTypes: 7,
          totalMethods: 10,
          totalFields: 2,
          totalImports: 8,
          totalTests: 4,
          graphNodeCount: 25,
          graphEdgeCount: 42,
          graphCycleCount: 0,
          recentRuns: [],
          recentFailures: [],
        });
      }
      if (url === '/api/repositories/1/tests/select' && method === 'POST') {
        return jsonResponse({
          repositoryId: 1,
          mode: 'TRANSITIVE',
          totalDiscoveredTests: 4,
          selectedCount: 3,
          excludedCount: 1,
          selectedTests: [
            {
              testId: 1,
              className: 'com.example.billing.TaxCalculatorTest',
              methodName: 'computesTenPercentTax',
              filePath: 'src/test/java/com/example/billing/TaxCalculatorTest.java',
              framework: 'JUNIT5',
              score: 80,
              graphDistance: 1,
              matchedChangedSymbolCount: 1,
              historicalFailureCount: 0,
              reasons: ['Directly references changed symbol com.example.billing.TaxCalculator'],
              dependencyPaths: [],
            },
          ],
          excludedTests: [
            {
              testId: 4,
              className: 'com.example.billing.AuditLoggerTest',
              methodName: 'formatsAuditEntry',
              filePath: 'src/test/java/com/example/billing/AuditLoggerTest.java',
              reason: 'Not reachable from changed files or symbols in dependency graph',
            },
          ],
        });
      }
      if (url.startsWith('/api/repositories/1/diagnoses')) {
        return jsonResponse({ items: [], page: 0, size: 20, totalItems: 0, hasMore: false });
      }
      if (url === '/api/diagnoses' && method === 'POST') {
        return jsonResponse({
          id: 10,
          providerName: 'mock',
          modelName: 'patchwise-deterministic-mock-v1',
          verificationStatus: 'UNVERIFIED_HYPOTHESIS',
          createdAt: '2026-12-13T00:00:00Z',
          observedFacts: {
            failureId: 5,
            repositoryId: 1,
            failedTestName: 'com.example.billing.TaxCalculatorTest#computesTenPercentTax',
            exceptionType: 'AssertionFailedError',
            errorMessage: 'expected 100 but was 0',
            durationMs: 12,
            failedAt: '2026-12-13T00:00:00Z',
            parsedStackFrames: [],
            evidenceFragments: [
              {
                evidenceId: 'EV-1',
                sourceKind: 'STACK_FRAME',
                filePath: 'src/main/java/com/example/billing/TaxCalculator.java',
                startLine: 1,
                endLine: 8,
                content: 'return 0;',
                truncated: false,
              },
            ],
          },
          modelHypotheses: {
            summary: 'Test failed (grounded in EV-1).',
            likelyRootCause: 'TaxCalculator returned 0.',
            confidence: 0.72,
            evidenceItems: [{ evidenceId: 'EV-1', claim: 'Observed return 0' }],
            affectedSymbols: ['src/main/java/com/example/billing/TaxCalculator.java'],
          },
          recommendations: {
            suggestedNextInvestigationSteps: ['Inspect computeTax'],
            proposedFixDescription: 'Return 10% tax.',
          },
        });
      }
      if (url.startsWith('/api/repositories/1/patches')) {
        return jsonResponse({ items: [], page: 0, size: 20, totalItems: 0, hasMore: false });
      }
      if (url === '/api/diagnoses/10/patches' && method === 'POST') {
        return jsonResponse({
          id: 20,
          diagnosisId: 10,
          changedFiles: ['src/main/java/com/example/billing/TaxCalculator.java'],
          changedLineSummary: { linesAdded: 1, linesRemoved: 1, hunkCount: 1 },
          providerName: 'mock',
          modelName: 'patchwise-mock-patch-v1',
          verificationStatus: 'NOT_APPLIED',
          baseIdentity: null,
          manualApproved: false,
          approvedAt: null,
          createdAt: '2026-12-13T00:00:00Z',
          verifications: [],
        });
      }
      if (url === '/api/patches/20/diff') {
        return new Response('--- a/TaxCalculator.java\n+++ b/TaxCalculator.java\n-return 0;\n+return (subtotalCents * 10) / 100;', {
          status: 200,
        });
      }
      if (url === '/api/patches/20/verify' && method === 'POST') {
        return jsonResponse({
          id: 20,
          diagnosisId: 10,
          changedFiles: ['src/main/java/com/example/billing/TaxCalculator.java'],
          changedLineSummary: { linesAdded: 1, linesRemoved: 1, hunkCount: 1 },
          providerName: 'mock',
          modelName: 'patchwise-mock-patch-v1',
          verificationStatus: 'VERIFIED',
          baseIdentity: 'abc123',
          manualApproved: false,
          approvedAt: null,
          createdAt: '2026-12-13T00:00:00Z',
          verifications: [
            {
              id: 1,
              verdict: 'VERIFIED',
              baseIdentity: 'abc123',
              isolationMode: 'GIT_WORKTREE',
              compileExitCode: 0,
              compileDurationMs: 250,
              testExitCode: 0,
              testDurationMs: 400,
              selectedTestsTotal: 3,
              selectedTestsPassed: 3,
              selectedTestsFailed: 0,
              fullSuiteRan: true,
              regressionDetected: false,
              baselineSummary: 'Failed',
              patchedSummary: 'Verified 3/3',
              failureDetails: null,
              verifiedAt: '2026-12-13T00:00:00Z',
            },
          ],
        });
      }
      if (url.startsWith('/api/analytics')) {
        return jsonResponse({
          testSelectionEfficiency: [],
          failureFrequencyByModule: [{ module: 'com.example.billing', failureCount: 1 }],
          averageDiagnosisLatencyMs: 12.0,
          completedDiagnosisCount: 1,
          patchVerificationSuccessRate: 1.0,
          totalVerificationCount: 1,
          repositoryHealthSummary: [],
        });
      }
      return jsonResponse({});
    });

    render(<App />);

    await waitFor(() => {
      expect(screen.getByText('BACKEND UP (0.1.0-SNAPSHOT)')).toBeInTheDocument();
      expect(screen.getByText('billing-service')).toBeInTheDocument();
    });

    // Test Selection tab
    fireEvent.click(screen.getByRole('tab', { name: 'Test Selection' }));
    fireEvent.click(screen.getByRole('button', { name: 'Select Tests' }));
    await waitFor(() => {
      expect(screen.getByText(/Selected Tests \(3 \/ 4\)/i)).toBeInTheDocument();
    });

    // Failure Diagnosis tab
    fireEvent.click(screen.getByRole('tab', { name: 'Failure Diagnosis' }));
    fireEvent.change(screen.getByPlaceholderText(/TaxCalculatorTest/i), {
      target: { value: 'com.example.billing.TaxCalculatorTest#computesTenPercentTax' },
    });
    fireEvent.click(screen.getByRole('button', { name: 'Diagnose Failure' }));
    await waitFor(() => {
      expect(screen.getByText('Observed Facts (Verified Evidence)')).toBeInTheDocument();
      expect(screen.getByText('AI Hypotheses (Unverified)')).toBeInTheDocument();
    });

    // Patch Verification tab
    fireEvent.click(screen.getByRole('tab', { name: 'Patch Verification' }));
    fireEvent.click(screen.getByRole('button', { name: /Generate Patch for Diagnosis #10/i }));
    await waitFor(() => {
      expect(screen.getByText('Patch #20')).toBeInTheDocument();
    });
    fireEvent.click(screen.getByRole('button', { name: 'Verify in Isolation' }));
    await waitFor(() => {
      expect(screen.getAllByText('VERIFIED').length).toBeGreaterThan(0);
    });

    // Analytics tab
    fireEvent.click(screen.getByRole('tab', { name: 'Analytics' }));
    await waitFor(() => {
      expect(screen.getByText('12 ms')).toBeInTheDocument();
      expect(screen.getByText('100%')).toBeInTheDocument();
    });

    expect(fetchMock).toHaveBeenCalled();
  });
});
