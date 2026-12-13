import { useState } from 'react';
import { patchwiseApi } from '../api/client';
import type { ComparisonReport, SelectionMode, TestRunReport, TestSelectionResult } from '../api/types';
import { EmptyState, ErrorState, LoadingState } from '../components/StateBanner';

interface TestSelectionViewProps {
  repositoryId: number | null;
}

export function TestSelectionView({ repositoryId }: TestSelectionViewProps) {
  const [changedFilesText, setChangedFilesText] = useState('');
  const [mode, setMode] = useState<SelectionMode>('TRANSITIVE');
  const [selection, setSelection] = useState<TestSelectionResult | null>(null);
  const [runReport, setRunReport] = useState<TestRunReport | null>(null);
  const [comparison, setComparison] = useState<ComparisonReport | null>(null);
  const [loadingAction, setLoadingAction] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  if (!repositoryId) {
    return <EmptyState title="No repository selected" description="Select or ingest a repository first." />;
  }

  const parseChangedFiles = () =>
    changedFilesText
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);

  const handleSelect = async () => {
    setLoadingAction('Selecting tests...');
    setError(null);
    try {
      const res = await patchwiseApi.selectTests(repositoryId, {
        changedFiles: parseChangedFiles(),
        changedSymbols: [],
        mode,
      });
      setSelection(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Test selection failed');
    } finally {
      setLoadingAction(null);
    }
  };

  const handleRun = async () => {
    setLoadingAction('Executing selected tests via Maven...');
    setError(null);
    try {
      const res = await patchwiseApi.runTests(repositoryId, {
        changedFiles: parseChangedFiles(),
        changedSymbols: [],
        mode,
      });
      setRunReport(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Test execution failed');
    } finally {
      setLoadingAction(null);
    }
  };

  const handleCompare = async () => {
    setLoadingAction('Comparing selected vs full-suite execution...');
    setError(null);
    try {
      const res = await patchwiseApi.compareTests(repositoryId, {
        changedFiles: parseChangedFiles(),
        changedSymbols: [],
        mode,
      });
      setComparison(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Comparison failed');
    } finally {
      setLoadingAction(null);
    }
  };

  return (
    <div className="stack">
      <section className="card">
        <h2>Intelligent Test Selection</h2>
        <div className="filters">
          <label className="grow">
            Changed files (comma-separated)
            <input
              type="text"
              value={changedFilesText}
              onChange={(e) => setChangedFilesText(e.target.value)}
              placeholder="src/main/java/com/example/billing/TaxCalculator.java"
            />
          </label>
          <label>
            Mode
            <select value={mode} onChange={(e) => setMode(e.target.value as SelectionMode)}>
              <option value="DIRECT">DIRECT</option>
              <option value="TRANSITIVE">TRANSITIVE</option>
              <option value="FULL_SUITE">FULL_SUITE</option>
            </select>
          </label>
          <button type="button" onClick={() => void handleSelect()} disabled={loadingAction !== null}>
            Select Tests
          </button>
          <button
            type="button"
            className="btn-secondary"
            onClick={() => void handleRun()}
            disabled={loadingAction !== null}
          >
            Run Selected
          </button>
          <button
            type="button"
            className="btn-secondary"
            onClick={() => void handleCompare()}
            disabled={loadingAction !== null}
          >
            Compare vs Full Suite
          </button>
        </div>

        {loadingAction && <LoadingState label={loadingAction} />}
        {error && <ErrorState message={error} onRetry={() => void handleSelect()} />}
      </section>

      {selection && (
        <div className="two-col">
          <section className="card">
            <h3>Selected Tests ({selection.selectedCount} / {selection.totalDiscoveredTests})</h3>
            {selection.selectedTests.length === 0 ? (
              <EmptyState title="No tests selected" description="Try TRANSITIVE or FULL_SUITE mode." />
            ) : (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Test</th>
                    <th>Score</th>
                    <th>Dist</th>
                    <th>Reasons</th>
                  </tr>
                </thead>
                <tbody>
                  {selection.selectedTests.map((t) => (
                    <tr key={t.testId}>
                      <td className="mono">{t.className}#{t.methodName}</td>
                      <td>{t.score}</td>
                      <td>{t.graphDistance}</td>
                      <td>{t.reasons.join('; ')}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>

          <section className="card">
            <h3>Excluded Tests ({selection.excludedCount})</h3>
            {selection.excludedTests.length === 0 ? (
              <p className="muted">No tests excluded.</p>
            ) : (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Test</th>
                    <th>Reason</th>
                  </tr>
                </thead>
                <tbody>
                  {selection.excludedTests.map((t) => (
                    <tr key={t.testId}>
                      <td className="mono">{t.className}#{t.methodName}</td>
                      <td>{t.reason}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
        </div>
      )}

      {runReport && (
        <section className="card">
          <h3>Execution Result (Run #{runReport.runId})</h3>
          <p className="muted">
            Mode: {runReport.mode} | Total: {runReport.totalTests} | Passed: {runReport.passedTests} |
            Failed: {runReport.failedTests} | Duration: {runReport.durationMs} ms
          </p>
        </section>
      )}

      {comparison ? (
        <section className="card">
          <h3>Measured Selection vs Full-Suite Metrics</h3>
          <div className="kpi-grid">
            <div className="kpi">
              <span className="kpi-label">Test Reduction</span>
              <span className="kpi-value">{comparison.metrics.testReductionPercent}%</span>
            </div>
            <div className="kpi">
              <span className="kpi-label">Time Reduction</span>
              <span className="kpi-value">{comparison.metrics.executionTimeReductionPercent}%</span>
            </div>
            <div className="kpi">
              <span className="kpi-label">Missed Failures</span>
              <span className="kpi-value">{comparison.metrics.missedFailureCount}</span>
            </div>
            <div className="kpi">
              <span className="kpi-label">Recall</span>
              <span className="kpi-value">{comparison.metrics.selectionRecall}</span>
            </div>
            <div className="kpi">
              <span className="kpi-label">Precision</span>
              <span className="kpi-value">{comparison.metrics.precision}</span>
            </div>
          </div>
        </section>
      ) : (
        <section className="card">
          <h3>Comparison Metrics</h3>
          <p className="muted">
            Measured reduction, recall, and precision are unavailable until you run &ldquo;Compare vs Full Suite&rdquo;.
          </p>
        </section>
      )}
    </div>
  );
}
