import { useEffect, useState } from 'react';
import { patchwiseApi } from '../api/client';
import type { DiagnosisReport } from '../api/types';
import { EmptyState, ErrorState, LoadingState } from '../components/StateBanner';

interface FailureDiagnosisViewProps {
  repositoryId: number | null;
  onDiagnosisSelected: (diagnosis: DiagnosisReport) => void;
}

export function FailureDiagnosisView({
  repositoryId,
  onDiagnosisSelected,
}: FailureDiagnosisViewProps) {
  const [diagnoses, setDiagnoses] = useState<DiagnosisReport[]>([]);
  const [selected, setSelected] = useState<DiagnosisReport | null>(null);
  const [failedTestName, setFailedTestName] = useState('');
  const [errorMessage, setErrorMessage] = useState('');
  const [stackTrace, setStackTrace] = useState('');
  const [provider, setProvider] = useState<'mock' | 'ollama'>('mock');
  const [loading, setLoading] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = async () => {
    if (!repositoryId) return;
    setLoading(true);
    setError(null);
    try {
      const page = await patchwiseApi.listDiagnoses(repositoryId, 0, 20);
      setDiagnoses(page.items);
      if (page.items.length > 0 && !selected) {
        setSelected(page.items[0]);
        onDiagnosisSelected(page.items[0]);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load diagnoses');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    setSelected(null);
    void load();
  }, [repositoryId]);

  if (!repositoryId) {
    return <EmptyState title="No repository selected" description="Select or ingest a repository first." />;
  }

  const handleDiagnose = async () => {
    if (!failedTestName.trim()) {
      setError('Failed test name is required.');
      return;
    }
    setSubmitting(true);
    setError(null);
    try {
      const created = await patchwiseApi.createDiagnosis({
        repositoryId,
        failedTestName: failedTestName.trim(),
        errorMessage,
        stackTrace,
        provider,
      });
      setSelected(created);
      onDiagnosisSelected(created);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Diagnosis failed');
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div className="stack">
      <section className="card">
        <h2>AI-Assisted Failure Diagnosis</h2>
        <div className="filters">
          <label className="grow">
            Failed Test (Class#method)
            <input
              type="text"
              value={failedTestName}
              onChange={(e) => setFailedTestName(e.target.value)}
              placeholder="com.example.billing.TaxCalculatorTest#computesTenPercentTax"
            />
          </label>
          <label>
            Provider
            <select value={provider} onChange={(e) => setProvider(e.target.value as 'mock' | 'ollama')}>
              <option value="mock">mock (deterministic)</option>
              <option value="ollama">ollama (local)</option>
            </select>
          </label>
        </div>
        <div className="filters">
          <label className="grow">
            Error Message
            <input
              type="text"
              value={errorMessage}
              onChange={(e) => setErrorMessage(e.target.value)}
              placeholder="expected: <100> but was: <0>"
            />
          </label>
        </div>
        <div className="filters">
          <label className="grow">
            Stack Trace
            <textarea
              rows={3}
              value={stackTrace}
              onChange={(e) => setStackTrace(e.target.value)}
              placeholder="at com.example.billing.TaxCalculator.computeTax(TaxCalculator.java:6)"
            />
          </label>
          <button type="button" onClick={() => void handleDiagnose()} disabled={submitting}>
            {submitting ? 'Diagnosing...' : 'Diagnose Failure'}
          </button>
        </div>
        {error && <ErrorState message={error} onRetry={() => void handleDiagnose()} />}
      </section>

      {loading && <LoadingState label="Loading diagnoses..." />}

      {!loading && diagnoses.length === 0 && (
        <EmptyState
          title="No diagnoses yet"
          description="Submit a failing test above to generate an evidence-grounded diagnosis."
        />
      )}

      {selected && (
        <div className="stack">
          <section className="card">
            <div className="card-header">
              <div>
                <h3>Diagnosis #{selected.id}</h3>
                <p className="muted">
                  Provider: <strong>{selected.providerName}</strong> ({selected.modelName}) | Confidence:{' '}
                  <strong>{Math.round(selected.modelHypotheses.confidence * 100)}%</strong>
                </p>
              </div>
              <span className="badge warn">{selected.verificationStatus}</span>
            </div>
            {diagnoses.length > 1 && (
              <label>
                Switch Diagnosis
                <select
                  value={selected.id}
                  onChange={(e) => {
                    const found = diagnoses.find((d) => d.id === Number(e.target.value));
                    if (found) {
                      setSelected(found);
                      onDiagnosisSelected(found);
                    }
                  }}
                >
                  {diagnoses.map((d) => (
                    <option key={d.id} value={d.id}>
                      #{d.id} — {d.observedFacts.failedTestName} ({d.providerName})
                    </option>
                  ))}
                </select>
              </label>
            )}
          </section>

          <section className="card callout-facts">
            <h3>Observed Facts (Verified Evidence)</h3>
            <p className="mono">{selected.observedFacts.failedTestName}</p>
            <p>
              <strong>Exception:</strong> {selected.observedFacts.exceptionType ?? 'Unknown'} —{' '}
              {selected.observedFacts.errorMessage ?? '-'}
            </p>
            <h4>Evidence Fragments ({selected.observedFacts.evidenceFragments.length})</h4>
            {selected.observedFacts.evidenceFragments.map((ev) => (
              <div key={ev.evidenceId} className="evidence-item">
                <div className="evidence-head">
                  <strong>{ev.evidenceId}</strong> ({ev.sourceKind})
                  {ev.filePath && (
                    <span className="mono">
                      {' '}
                      {ev.filePath}:{ev.startLine}-{ev.endLine}
                    </span>
                  )}
                  {ev.truncated && <span className="badge warn">TRUNCATED</span>}
                </div>
                <pre className="code-block">{ev.content}</pre>
              </div>
            ))}
          </section>

          <section className="card callout-hypothesis">
            <h3>AI Hypotheses (Unverified)</h3>
            <p><strong>Summary:</strong> {selected.modelHypotheses.summary}</p>
            <p><strong>Likely Root Cause:</strong> {selected.modelHypotheses.likelyRootCause}</p>
            <ul>
              {selected.modelHypotheses.evidenceItems.map((item, idx) => (
                <li key={idx}>
                  <strong>[{item.evidenceId}]</strong> {item.claim}
                </li>
              ))}
            </ul>
          </section>

          <section className="card callout-rec">
            <h3>Recommendations</h3>
            <ul>
              {selected.recommendations.suggestedNextInvestigationSteps.map((step, idx) => (
                <li key={idx}>{step}</li>
              ))}
            </ul>
            <p><strong>Proposed Fix Description:</strong> {selected.recommendations.proposedFixDescription}</p>
          </section>
        </div>
      )}
    </div>
  );
}
