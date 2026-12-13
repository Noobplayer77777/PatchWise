import { useEffect, useState } from 'react';
import { patchwiseApi } from '../api/client';
import type { RepositoryOverview } from '../api/types';
import { EmptyState, ErrorState, LoadingState } from '../components/StateBanner';

interface OverviewViewProps {
  repositoryId: number | null;
  onRepositoryUpdated: () => void;
}

export function OverviewView({ repositoryId, onRepositoryUpdated }: OverviewViewProps) {
  const [overview, setOverview] = useState<RepositoryOverview | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [busyAction, setBusyAction] = useState<string | null>(null);

  const load = async () => {
    if (!repositoryId) {
      setOverview(null);
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const data = await patchwiseApi.getRepositoryOverview(repositoryId);
      setOverview(data);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load repository overview');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void load();
  }, [repositoryId]);

  const handleAnalyzeAndDiscover = async () => {
    if (!repositoryId) return;
    setBusyAction('Analyzing graph and discovering tests...');
    setError(null);
    try {
      await patchwiseApi.analyzeRepository(repositoryId);
      await patchwiseApi.discoverTests(repositoryId);
      await load();
      onRepositoryUpdated();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Analysis failed');
    } finally {
      setBusyAction(null);
    }
  };

  if (!repositoryId) {
    return (
      <EmptyState
        title="No repository selected"
        description="Ingest a local Java repository path above (for example ../samples/billing-service) to begin."
      />
    );
  }

  if (loading) return <LoadingState label="Loading repository overview..." />;
  if (error) return <ErrorState message={error} onRetry={() => void load()} />;
  if (!overview) return null;

  return (
    <div className="stack">
      <section className="card">
        <div className="card-header">
          <div>
            <h2>{overview.name}</h2>
            <p className="muted mono">{overview.rootPath}</p>
          </div>
          <div className="row-actions">
            <span className="badge ok">INGESTED</span>
            <button
              type="button"
              onClick={() => void handleAnalyzeAndDiscover()}
              disabled={busyAction !== null}
            >
              {busyAction ? busyAction : 'Analyze Graph & Discover Tests'}
            </button>
          </div>
        </div>

        <p className="muted">
          Last ingested: <strong>{new Date(overview.lastIngestedAt).toLocaleString()}</strong>
        </p>

        <div className="kpi-grid">
          <div className="kpi">
            <span className="kpi-label">Java Files</span>
            <span className="kpi-value">{overview.totalFiles}</span>
            <span className="kpi-sub">
              {overview.parsedFiles} parsed / {overview.failedFiles} failed
            </span>
          </div>
          <div className="kpi">
            <span className="kpi-label">Types</span>
            <span className="kpi-value">{overview.totalTypes}</span>
            <span className="kpi-sub">{overview.totalImports} imports</span>
          </div>
          <div className="kpi">
            <span className="kpi-label">Methods</span>
            <span className="kpi-value">{overview.totalMethods}</span>
            <span className="kpi-sub">{overview.totalFields} fields</span>
          </div>
          <div className="kpi">
            <span className="kpi-label">Tests</span>
            <span className="kpi-value">{overview.totalTests}</span>
            <span className="kpi-sub">JUnit 4 &amp; 5</span>
          </div>
          <div className="kpi">
            <span className="kpi-label">Graph Edges</span>
            <span className="kpi-value">{overview.graphEdgeCount}</span>
            <span className="kpi-sub">
              {overview.graphNodeCount} nodes / {overview.graphCycleCount} cycles
            </span>
          </div>
        </div>
      </section>

      <div className="two-col">
        <section className="card">
          <h3>Recent Test Runs</h3>
          {overview.recentRuns.length === 0 ? (
            <EmptyState
              title="No test runs yet"
              description="Run selected or full-suite tests from the Test Selection tab."
            />
          ) : (
            <table className="data-table">
              <thead>
                <tr>
                  <th>Run</th>
                  <th>Mode</th>
                  <th>Pass / Fail</th>
                  <th>Duration</th>
                </tr>
              </thead>
              <tbody>
                {overview.recentRuns.map((run) => (
                  <tr key={run.id}>
                    <td>#{run.id}</td>
                    <td>{run.mode}</td>
                    <td>
                      {run.passedTests} / {run.failedTests} (of {run.totalTests})
                    </td>
                    <td>{run.durationMs} ms</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </section>

        <section className="card">
          <h3>Recent Failures</h3>
          {overview.recentFailures.length === 0 ? (
            <EmptyState
              title="No recorded failures"
              description="Create a failure diagnosis from the Failure Diagnosis tab."
            />
          ) : (
            <table className="data-table">
              <thead>
                <tr>
                  <th>Test</th>
                  <th>Exception</th>
                  <th>Message</th>
                </tr>
              </thead>
              <tbody>
                {overview.recentFailures.map((f) => (
                  <tr key={f.id}>
                    <td className="mono">{f.failedTestName}</td>
                    <td>{f.exceptionType ?? 'Unknown'}</td>
                    <td className="truncate">{f.errorMessage ?? '-'}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </section>
      </div>
    </div>
  );
}
