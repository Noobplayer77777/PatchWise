import { useEffect, useState } from 'react';
import { patchwiseApi } from '../api/client';
import type { AnalyticsOverview } from '../api/types';
import { EmptyState, ErrorState, LoadingState } from '../components/StateBanner';

interface AnalyticsViewProps {
  repositoryId: number | null;
}

export function AnalyticsView({ repositoryId }: AnalyticsViewProps) {
  const [analytics, setAnalytics] = useState<AnalyticsOverview | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = async () => {
    setLoading(true);
    setError(null);
    try {
      const data = await patchwiseApi.getAnalytics(repositoryId ?? undefined);
      setAnalytics(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load analytics');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void load();
  }, [repositoryId]);

  if (loading) return <LoadingState label="Loading engineering analytics..." />;
  if (error) return <ErrorState message={error} onRetry={() => void load()} />;
  if (!analytics) return null;

  return (
    <div className="stack">
      <section className="card">
        <div className="card-header">
          <h2>Engineering Analytics (Measured Backend Data)</h2>
          <button type="button" className="btn-secondary" onClick={() => void load()}>
            Refresh
          </button>
        </div>

        <div className="kpi-grid">
          <div className="kpi">
            <span className="kpi-label">Avg Diagnosis Latency</span>
            <span className="kpi-value">
              {analytics.averageDiagnosisLatencyMs !== null
                ? `${Math.round(analytics.averageDiagnosisLatencyMs)} ms`
                : 'N/A'}
            </span>
            <span className="kpi-sub">{analytics.completedDiagnosisCount} completed runs</span>
          </div>
          <div className="kpi">
            <span className="kpi-label">Patch Verification Rate</span>
            <span className="kpi-value">
              {analytics.patchVerificationSuccessRate !== null
                ? `${Math.round(analytics.patchVerificationSuccessRate * 100)}%`
                : 'N/A'}
            </span>
            <span className="kpi-sub">{analytics.totalVerificationCount} verifications</span>
          </div>
        </div>
      </section>

      <div className="two-col">
        <section className="card">
          <h3>Test-Selection Runs Over Time</h3>
          {analytics.testSelectionEfficiency.length === 0 ? (
            <EmptyState title="No test runs recorded" description="Run tests to record selection metrics." />
          ) : (
            <>
              <div className="stack" style={{ marginBottom: '0.75rem' }}>
                {analytics.testSelectionEfficiency.map((r) => (
                  <div key={`bar-${r.id}`} className="risk-bar-row">
                    <div className="risk-bar-label">
                      <span>Run #{r.id} ({r.mode})</span>
                      <span>{r.totalTests} tests / {r.durationMs} ms</span>
                    </div>
                    <div className="risk-bar-track">
                      <div
                        className="risk-bar-fill"
                        style={{
                          width: `${Math.min(100, Math.max(8, (r.passedTests / Math.max(1, r.totalTests)) * 100))}%`,
                        }}
                      />
                    </div>
                  </div>
                ))}
              </div>
              <table className="data-table">
              <thead>
                <tr>
                  <th>Run</th>
                  <th>Mode</th>
                  <th>Tests</th>
                  <th>Duration</th>
                </tr>
              </thead>
              <tbody>
                {analytics.testSelectionEfficiency.map((r) => (
                  <tr key={r.id}>
                    <td>#{r.id}</td>
                    <td>{r.mode}</td>
                    <td>{r.totalTests}</td>
                    <td>{r.durationMs} ms</td>
                  </tr>
                ))}
              </tbody>
              </table>
            </>
          )}
        </section>

        <section className="card">
          <h3>Failure Frequency by Module</h3>
          {analytics.failureFrequencyByModule.length === 0 ? (
            <EmptyState title="No failures recorded" description="Failures appear here after diagnosis." />
          ) : (
            <table className="data-table">
              <thead>
                <tr>
                  <th>Module</th>
                  <th>Failures</th>
                </tr>
              </thead>
              <tbody>
                {analytics.failureFrequencyByModule.map((m) => (
                  <tr key={m.module}>
                    <td className="mono">{m.module}</td>
                    <td>{m.failureCount}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </section>
      </div>

      <section className="card">
        <h3>Repository Health Summary</h3>
        {analytics.repositoryHealthSummary.length === 0 ? (
          <EmptyState title="No repositories ingested" description="Ingest a repository to see health metrics." />
        ) : (
          <table className="data-table">
            <thead>
              <tr>
                <th>Repository</th>
                <th>Files</th>
                <th>Tests</th>
                <th>Failures</th>
                <th>Verified Patches</th>
              </tr>
            </thead>
            <tbody>
              {analytics.repositoryHealthSummary.map((r) => (
                <tr key={r.repositoryId}>
                  <td>{r.name}</td>
                  <td>{r.totalFiles}</td>
                  <td>{r.totalTests}</td>
                  <td>{r.failureCount}</td>
                  <td>{r.verifiedPatchCount}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </section>
    </div>
  );
}
