import { useEffect, useState } from 'react';
import { patchwiseApi } from './api/client';
import type { DiagnosisReport, HealthResponse, RepositoryListItem } from './api/types';
import { ErrorState } from './components/StateBanner';
import { AnalyticsView } from './views/AnalyticsView';
import { ChangeImpactView } from './views/ChangeImpactView';
import { DependencyGraphView } from './views/DependencyGraphView';
import { FailureDiagnosisView } from './views/FailureDiagnosisView';
import { OverviewView } from './views/OverviewView';
import { PatchVerificationView } from './views/PatchVerificationView';
import { TestSelectionView } from './views/TestSelectionView';

type TabId =
  | 'overview'
  | 'graph'
  | 'impact'
  | 'tests'
  | 'diagnosis'
  | 'patches'
  | 'analytics';

const TABS: { id: TabId; label: string }[] = [
  { id: 'overview', label: 'Overview' },
  { id: 'graph', label: 'Dependency Graph' },
  { id: 'impact', label: 'Change Impact' },
  { id: 'tests', label: 'Test Selection' },
  { id: 'diagnosis', label: 'Failure Diagnosis' },
  { id: 'patches', label: 'Patch Verification' },
  { id: 'analytics', label: 'Analytics' },
];

export default function App() {
  const [activeTab, setActiveTab] = useState<TabId>('overview');
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [healthError, setHealthError] = useState<string | null>(null);
  const [repos, setRepos] = useState<RepositoryListItem[]>([]);
  const [selectedRepoId, setSelectedRepoId] = useState<number | null>(null);
  const [ingestPath, setIngestPath] = useState('../samples/billing-service');
  const [ingesting, setIngesting] = useState(false);
  const [ingestError, setIngestError] = useState<string | null>(null);
  const [highlightedSymbols, setHighlightedSymbols] = useState<Set<string>>(new Set());
  const [activeDiagnosis, setActiveDiagnosis] = useState<DiagnosisReport | null>(null);

  const loadInitial = async () => {
    setHealthError(null);
    try {
      const [h, repoPage] = await Promise.all([
        patchwiseApi.getHealth(),
        patchwiseApi.listRepositories(0, 50),
      ]);
      setHealth(h);
      setRepos(repoPage.items);
      if (repoPage.items.length > 0 && selectedRepoId === null) {
        setSelectedRepoId(repoPage.items[0].id);
      }
    } catch (err) {
      setHealth(null);
      setHealthError(err instanceof Error ? err.message : 'Backend unavailable');
    }
  };

  useEffect(() => {
    void loadInitial();
  }, []);

  const handleIngest = async () => {
    if (!ingestPath.trim()) {
      setIngestError('Repository path is required.');
      return;
    }
    setIngesting(true);
    setIngestError(null);
    try {
      const created = await patchwiseApi.ingestRepository(ingestPath.trim());
      await patchwiseApi.analyzeRepository(created.id);
      await patchwiseApi.discoverTests(created.id);
      const repoPage = await patchwiseApi.listRepositories(0, 50);
      setRepos(repoPage.items);
      setSelectedRepoId(created.id);
      setActiveTab('overview');
    } catch (err) {
      setIngestError(err instanceof Error ? err.message : 'Ingestion failed');
    } finally {
      setIngesting(false);
    }
  };

  const handleTabKeyDown = (idx: number, key: string) => {
    if (key === 'ArrowRight') {
      const next = TABS[(idx + 1) % TABS.length];
      setActiveTab(next.id);
    } else if (key === 'ArrowLeft') {
      const prev = TABS[(idx - 1 + TABS.length) % TABS.length];
      setActiveTab(prev.id);
    }
  };

  return (
    <div className="app-shell">
      <header className="topbar">
        <div className="topbar-inner">
          <div>
            <h1>PATCHWISE</h1>
            <p className="subtitle">Local-first Java codebase intelligence, test selection &amp; verified repair</p>
          </div>
          <div className="health-pill">
            {health ? (
              <span className="badge ok">BACKEND {health.status} ({health.version})</span>
            ) : (
              <span className="badge err">BACKEND DISCONNECTED</span>
            )}
          </div>
        </div>

        <div className="repo-bar">
          <label>
            Active Repository
            <select
              value={selectedRepoId ?? ''}
              onChange={(e) => setSelectedRepoId(e.target.value ? Number(e.target.value) : null)}
            >
              <option value="">-- Select repository --</option>
              {repos.map((r) => (
                <option key={r.id} value={r.id}>
                  #{r.id} {r.name} ({r.totalFiles} files, {r.totalTests} tests)
                </option>
              ))}
            </select>
          </label>

          <label className="grow">
            Ingest Local Repository Path
            <input
              type="text"
              value={ingestPath}
              onChange={(e) => setIngestPath(e.target.value)}
              placeholder="../samples/billing-service"
            />
          </label>
          <button type="button" onClick={() => void handleIngest()} disabled={ingesting}>
            {ingesting ? 'Ingesting...' : 'Ingest & Analyze'}
          </button>
        </div>

        {healthError && <ErrorState message={`Backend connection failed (${healthError})`} onRetry={() => void loadInitial()} />}
        {ingestError && <ErrorState message={ingestError} onRetry={() => void handleIngest()} />}

        <nav className="tabs" role="tablist" aria-label="PATCHWISE Dashboard Views">
          {TABS.map((tab, idx) => (
            <button
              key={tab.id}
              type="button"
              role="tab"
              aria-selected={activeTab === tab.id}
              className={`tab-btn ${activeTab === tab.id ? 'active' : ''}`}
              onClick={() => setActiveTab(tab.id)}
              onKeyDown={(e) => handleTabKeyDown(idx, e.key)}
            >
              {tab.label}
            </button>
          ))}
        </nav>
      </header>

      <main className="main-content" role="tabpanel">
        {activeTab === 'overview' && (
          <OverviewView repositoryId={selectedRepoId} onRepositoryUpdated={() => void loadInitial()} />
        )}
        {activeTab === 'graph' && (
          <DependencyGraphView repositoryId={selectedRepoId} highlightedSymbols={highlightedSymbols} />
        )}
        {activeTab === 'impact' && (
          <ChangeImpactView
            repositoryId={selectedRepoId}
            onImpactComputed={(keys) => setHighlightedSymbols(new Set(keys))}
          />
        )}
        {activeTab === 'tests' && <TestSelectionView repositoryId={selectedRepoId} />}
        {activeTab === 'diagnosis' && (
          <FailureDiagnosisView
            repositoryId={selectedRepoId}
            onDiagnosisSelected={(diag) => setActiveDiagnosis(diag)}
          />
        )}
        {activeTab === 'patches' && (
          <PatchVerificationView repositoryId={selectedRepoId} activeDiagnosis={activeDiagnosis} />
        )}
        {activeTab === 'analytics' && <AnalyticsView repositoryId={selectedRepoId} />}
      </main>
    </div>
  );
}
