import { useEffect, useState } from 'react';
import { patchwiseApi } from '../api/client';
import type { DiagnosisReport, PatchProposalView } from '../api/types';
import { EmptyState, ErrorState, LoadingState } from '../components/StateBanner';

interface PatchVerificationViewProps {
  repositoryId: number | null;
  activeDiagnosis: DiagnosisReport | null;
}

export function PatchVerificationView({ repositoryId, activeDiagnosis }: PatchVerificationViewProps) {
  const [patches, setPatches] = useState<PatchProposalView[]>([]);
  const [selected, setSelected] = useState<PatchProposalView | null>(null);
  const [diffText, setDiffText] = useState<string>('');
  const [runFullSuite, setRunFullSuite] = useState(true);
  const [loading, setLoading] = useState(false);
  const [busyAction, setBusyAction] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = async () => {
    if (!repositoryId) return;
    setLoading(true);
    setError(null);
    try {
      const page = await patchwiseApi.listPatches(repositoryId, 0, 20);
      setPatches(page.items);
      if (page.items.length > 0) {
        const target = selected
          ? page.items.find((p) => p.id === selected.id) ?? page.items[0]
          : page.items[0];
        setSelected(target);
        const diff = await patchwiseApi.getPatchDiff(target.id);
        setDiffText(diff);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load patch proposals');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    setSelected(null);
    setDiffText('');
    void load();
  }, [repositoryId]);

  if (!repositoryId) {
    return <EmptyState title="No repository selected" description="Select or ingest a repository first." />;
  }

  const handleGenerate = async () => {
    if (!activeDiagnosis) {
      setError('Select or create a diagnosis in the Failure Diagnosis tab first.');
      return;
    }
    setBusyAction('Generating patch proposal...');
    setError(null);
    try {
      const created = await patchwiseApi.generatePatch(activeDiagnosis.id, 'mock');
      setSelected(created);
      setDiffText(await patchwiseApi.getPatchDiff(created.id));
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Patch generation failed');
    } finally {
      setBusyAction(null);
    }
  };

  const handleVerify = async () => {
    if (!selected) return;
    setBusyAction('Verifying patch in isolated workspace...');
    setError(null);
    try {
      const updated = await patchwiseApi.verifyPatch(selected.id, runFullSuite, false);
      setSelected(updated);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Patch verification failed');
    } finally {
      setBusyAction(null);
    }
  };

  const handleReject = async () => {
    if (!selected) return;
    setBusyAction('Rejecting patch...');
    setError(null);
    try {
      const updated = await patchwiseApi.rejectPatch(selected.id);
      setSelected(updated);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Reject failed');
    } finally {
      setBusyAction(null);
    }
  };

  const handleManualApprove = async () => {
    if (!selected) return;
    setBusyAction('Recording manual approval...');
    setError(null);
    try {
      const updated = await patchwiseApi.approvePatchManually(selected.id);
      setSelected(updated);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Manual approval failed');
    } finally {
      setBusyAction(null);
    }
  };

  const badgeClass = (verdict: string) => {
    if (verdict === 'VERIFIED') return 'ok';
    if (verdict === 'TEST_FAILURE' || verdict === 'DOES_NOT_COMPILE' || verdict === 'REJECTED') return 'err';
    return 'warn';
  };

  return (
    <div className="stack">
      <section className="card">
        <div className="card-header">
          <div>
            <h2>Patch Proposals &amp; Isolated Verification</h2>
            <p className="muted">
              Patches are verified only in isolated Git worktrees or disposable copies and are never auto-applied.
            </p>
          </div>
          <button type="button" onClick={() => void handleGenerate()} disabled={busyAction !== null}>
            {activeDiagnosis ? `Generate Patch for Diagnosis #${activeDiagnosis.id}` : 'Generate Patch'}
          </button>
        </div>
        {busyAction && <LoadingState label={busyAction} />}
        {error && <ErrorState message={error} onRetry={() => void load()} />}
      </section>

      {loading && <LoadingState label="Loading patches..." />}

      {!loading && patches.length === 0 && (
        <EmptyState
          title="No patch proposals yet"
          description="Generate a patch proposal from an active diagnosis above."
        />
      )}

      {selected && (
        <section className="card">
          <div className="card-header">
            <div>
              <h3>Patch #{selected.id}</h3>
              <p className="muted">
                Files: {selected.changedFiles.join(', ')} (+{selected.changedLineSummary.linesAdded}/-
                {selected.changedLineSummary.linesRemoved})
              </p>
            </div>
            <div className="row-actions">
              <span className={`badge ${badgeClass(selected.verificationStatus)}`}>
                {selected.verificationStatus}
              </span>
              {selected.manualApproved && <span className="badge ok">MANUALLY APPROVED</span>}
            </div>
          </div>

          <div className="filters">
            <label className="checkbox-label">
              <input
                type="checkbox"
                checked={runFullSuite}
                onChange={(e) => setRunFullSuite(e.target.checked)}
              />
              Run full suite for regression check
            </label>
            <button type="button" onClick={() => void handleVerify()} disabled={busyAction !== null}>
              Verify in Isolation
            </button>
            <button
              type="button"
              className="btn-secondary"
              onClick={() => void handleManualApprove()}
              disabled={busyAction !== null || selected.verificationStatus === 'REJECTED'}
            >
              Approve for Manual Apply
            </button>
            <button
              type="button"
              className="btn-danger"
              onClick={() => void handleReject()}
              disabled={busyAction !== null}
            >
              Reject
            </button>
          </div>

          <h4>Unified Diff</h4>
          <pre className="code-block">{diffText}</pre>

          <h4>Verification Runs ({selected.verifications.length})</h4>
          {selected.verifications.length === 0 ? (
            <p className="muted">Not yet verified in an isolated workspace.</p>
          ) : (
            <table className="data-table">
              <thead>
                <tr>
                  <th>Verdict</th>
                  <th>Isolation</th>
                  <th>Compile</th>
                  <th>Selected Tests</th>
                  <th>Regression</th>
                  <th>Summary</th>
                </tr>
              </thead>
              <tbody>
                {selected.verifications.map((v) => (
                  <tr key={v.id}>
                    <td>
                      <span className={`badge ${badgeClass(v.verdict)}`}>{v.verdict}</span>
                    </td>
                    <td>{v.isolationMode}</td>
                    <td>{v.compileExitCode === 0 ? 'OK' : `Exit ${v.compileExitCode}`}</td>
                    <td>
                      {v.selectedTestsPassed}/{v.selectedTestsTotal} passed
                    </td>
                    <td>{v.regressionDetected ? 'Yes' : 'No'}</td>
                    <td>{v.patchedSummary}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </section>
      )}
    </div>
  );
}
