import { useState } from 'react';
import { patchwiseApi } from '../api/client';
import type { ImpactReport } from '../api/types';
import { EmptyState, ErrorState, LoadingState } from '../components/StateBanner';

interface ChangeImpactViewProps {
  repositoryId: number | null;
  onImpactComputed: (affectedKeys: string[]) => void;
}

export function ChangeImpactView({ repositoryId, onImpactComputed }: ChangeImpactViewProps) {
  const [changedSymbolsText, setChangedSymbolsText] = useState('');
  const [algorithm, setAlgorithm] = useState<'BFS' | 'DFS'>('BFS');
  const [maxDepth, setMaxDepth] = useState(10);
  const [report, setReport] = useState<ImpactReport | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (!repositoryId) {
    return <EmptyState title="No repository selected" description="Select or ingest a repository first." />;
  }

  const runImpact = async () => {
    const changedSymbols = changedSymbolsText
      .split(',')
      .map((s) => s.trim())
      .filter(Boolean);
    if (changedSymbols.length === 0) {
      setError('Enter at least one changed file path or qualified symbol.');
      return;
    }
    setLoading(true);
    setError(null);
    try {
      const data = await patchwiseApi.analyzeImpact(repositoryId, {
        changedSymbols,
        algorithm,
        direction: 'REVERSE',
        maxDepth,
      });
      setReport(data);
      onImpactComputed([
        ...data.seedSymbols,
        ...data.affectedSymbols.map((s) => s.nodeKey),
      ]);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Impact analysis failed');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="stack">
      <section className="card">
        <h2>Change-Impact Analysis</h2>
        <div className="filters">
          <label className="grow">
            Changed files or symbols (comma-separated)
            <input
              type="text"
              value={changedSymbolsText}
              onChange={(e) => setChangedSymbolsText(e.target.value)}
              placeholder="src/main/java/com/example/billing/TaxCalculator.java"
            />
          </label>
          <label>
            Algorithm
            <select value={algorithm} onChange={(e) => setAlgorithm(e.target.value as 'BFS' | 'DFS')}>
              <option value="BFS">BFS</option>
              <option value="DFS">DFS</option>
            </select>
          </label>
          <label>
            Max Depth
            <input
              type="number"
              min={1}
              max={20}
              value={maxDepth}
              onChange={(e) => setMaxDepth(Number(e.target.value))}
            />
          </label>
          <button type="button" onClick={() => void runImpact()} disabled={loading}>
            Analyze Impact
          </button>
        </div>

        {loading && <LoadingState label="Computing downstream impact..." />}
        {error && <ErrorState message={error} onRetry={() => void runImpact()} />}
      </section>

      {report && (
        <>
          <section className="card">
            <div className="card-header">
              <h3>Risk Indicators</h3>
              <span
                className={`badge ${
                  report.riskIndicators.riskLevel === 'HIGH'
                    ? 'err'
                    : report.riskIndicators.riskLevel === 'MEDIUM'
                    ? 'warn'
                    : 'ok'
                }`}
              >
                {report.riskIndicators.riskLevel} RISK
              </span>
            </div>
            <div className="kpi-grid">
              <div className="kpi">
                <span className="kpi-label">Affected Symbols</span>
                <span className="kpi-value">{report.riskIndicators.affectedSymbolCount}</span>
              </div>
              <div className="kpi">
                <span className="kpi-label">Affected Files</span>
                <span className="kpi-value">{report.riskIndicators.affectedFileCount}</span>
              </div>
              <div className="kpi">
                <span className="kpi-label">Affected Tests</span>
                <span className="kpi-value">{report.riskIndicators.affectedTestCount}</span>
              </div>
              <div className="kpi">
                <span className="kpi-label">Max Depth</span>
                <span className="kpi-value">{report.riskIndicators.maxDepthReached}</span>
              </div>
              <div className="kpi">
                <span className="kpi-label">Cycles in Impact</span>
                <span className="kpi-value">
                  {report.riskIndicators.hasCyclesInImpact ? 'Yes' : 'No'}
                </span>
              </div>
            </div>
          </section>

          {report.riskScore && (
            <section className="card">
              <div className="card-header">
                <h3>History-Aware Risk Score Breakdown ({report.riskScore.totalScore} / 100)</h3>
                <span className="badge warn">
                  {report.riskScore.coldStart ? 'COLD START (NO HISTORY)' : report.riskScore.riskBand}
                </span>
              </div>
              <p className="muted">{report.riskScore.disclaimer}</p>
              <div className="stack">
                {report.riskScore.components.map((comp) => (
                  <div key={comp.feature} className="risk-bar-row">
                    <div className="risk-bar-label">
                      <strong className="mono">{comp.feature}</strong>
                      <span>
                        {comp.contributionPoints} pts (norm {comp.normalizedValue}, w={comp.effectiveWeight})
                      </span>
                    </div>
                    <div className="risk-bar-track" aria-label={`${comp.feature} contribution`}>
                      <div
                        className="risk-bar-fill"
                        style={{ width: `${Math.min(100, comp.normalizedValue * 100)}%` }}
                      />
                    </div>
                    <span className="muted">{comp.explanation}</span>
                  </div>
                ))}
              </div>
            </section>
          )}

          <section className="card">
            <h3>Affected Downstream Symbols ({report.affectedSymbols.length})</h3>
            {report.affectedSymbols.length === 0 ? (
              <EmptyState
                title="No downstream symbols reached"
                description="Either the symbol has no callers/importers or the identifier did not match a graph node."
              />
            ) : (
              <table className="data-table">
                <thead>
                  <tr>
                    <th>Depth</th>
                    <th>Kind</th>
                    <th>Symbol</th>
                    <th>Relationship</th>
                    <th>Dependency Path</th>
                  </tr>
                </thead>
                <tbody>
                  {report.affectedSymbols.map((sym) => (
                    <tr key={sym.nodeKey}>
                      <td>{sym.depth}</td>
                      <td>{sym.kind}</td>
                      <td className="mono">{sym.label}</td>
                      <td>{sym.relationshipType ?? '-'}</td>
                      <td className="mono truncate">{sym.relationshipPath.join(' → ')}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </section>
        </>
      )}
    </div>
  );
}
