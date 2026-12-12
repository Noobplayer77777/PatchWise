import { useEffect, useState } from 'react';

interface HealthResponse {
  status: string;
  service: string;
  version: string;
  timestamp: string;
}

export default function App() {
  const [health, setHealth] = useState<HealthResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState<boolean>(true);

  const checkHealth = async () => {
    setLoading(true);
    setError(null);
    try {
      const response = await fetch('/api/health');
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const data: HealthResponse = await response.json();
      setHealth(data);
    } catch (err) {
      setHealth(null);
      setError(err instanceof Error ? err.message : 'Unable to reach backend');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    void checkHealth();
  }, []);

  return (
    <main className="container">
      <header className="header">
        <h1>PATCHWISE</h1>
        <p className="subtitle">Local-first Java codebase intelligence &amp; debugging platform</p>
      </header>

      <section className="card">
        <div className="card-header">
          <h2>Backend Connection</h2>
          <button type="button" onClick={() => void checkHealth()} disabled={loading}>
            {loading ? 'Checking...' : 'Refresh'}
          </button>
        </div>

        {loading && <p className="muted">Checking `/api/health`...</p>}

        {!loading && health && (
          <dl className="status-grid">
            <dt>Status</dt>
            <dd className="badge ok">{health.status}</dd>
            <dt>Service</dt>
            <dd>{health.service}</dd>
            <dt>Version</dt>
            <dd>{health.version}</dd>
            <dt>Timestamp</dt>
            <dd>{health.timestamp}</dd>
          </dl>
        )}

        {!loading && error && (
          <div className="error-box">
            <p className="badge err">DISCONNECTED</p>
            <p className="muted">
              Backend unreachable ({error}). Start the Spring Boot server on port 8080 to connect.
            </p>
          </div>
        )}
      </section>
    </main>
  );
}
