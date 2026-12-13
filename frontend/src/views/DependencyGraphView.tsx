import { useEffect, useMemo, useState } from 'react';
import { patchwiseApi } from '../api/client';
import type { EdgeRelationship, GraphNode, GraphPageResponse, NodeKind } from '../api/types';
import { EmptyState, ErrorState, LoadingState } from '../components/StateBanner';

interface DependencyGraphViewProps {
  repositoryId: number | null;
  highlightedSymbols: Set<string>;
}

export function DependencyGraphView({ repositoryId, highlightedSymbols }: DependencyGraphViewProps) {
  const [graphPage, setGraphPage] = useState<GraphPageResponse | null>(null);
  const [kind, setKind] = useState<NodeKind | ''>('');
  const [relationship, setRelationship] = useState<EdgeRelationship | ''>('');
  const [search, setSearch] = useState('');
  const [page, setPage] = useState(0);
  const [selectedNode, setSelectedNode] = useState<GraphNode | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const load = async (targetPage = page) => {
    if (!repositoryId) return;
    setLoading(true);
    setError(null);
    try {
      const data = await patchwiseApi.queryGraph(repositoryId, {
        kind,
        relationship,
        search,
        page: targetPage,
        size: 60,
      });
      setGraphPage(data);
      if (data.nodes.length > 0 && !selectedNode) {
        setSelectedNode(data.nodes[0]);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load dependency graph');
    } finally {
      setLoading(false);
    }
  };

  useEffect(() => {
    setPage(0);
    setSelectedNode(null);
    void load(0);
  }, [repositoryId, kind, relationship]);

  const layoutPositions = useMemo(() => {
    const nodes = graphPage?.nodes ?? [];
    const cols = Math.max(1, Math.ceil(Math.sqrt(nodes.length)));
    const map = new Map<string, { x: number; y: number }>();
    nodes.forEach((node, idx) => {
      const col = idx % cols;
      const row = Math.floor(idx / cols);
      map.set(node.id, { x: 80 + col * 140, y: 60 + row * 85 });
    });
    return { map, width: Math.max(640, cols * 140 + 80), height: Math.max(260, Math.ceil(nodes.length / cols) * 85 + 80) };
  }, [graphPage]);

  const selectedEdges = useMemo(() => {
    if (!graphPage || !selectedNode) return [];
    return graphPage.edges.filter(
      (e) => e.source === selectedNode.id || e.target === selectedNode.id,
    );
  }, [graphPage, selectedNode]);

  if (!repositoryId) {
    return <EmptyState title="No repository selected" description="Select or ingest a repository first." />;
  }

  return (
    <div className="stack">
      <section className="card">
        <div className="card-header">
          <h2>Dependency Graph</h2>
          <div className="filters">
            <label>
              Kind
              <select value={kind} onChange={(e) => setKind(e.target.value as NodeKind | '')}>
                <option value="">All</option>
                <option value="REPOSITORY">REPOSITORY</option>
                <option value="FILE">FILE</option>
                <option value="TYPE">TYPE</option>
                <option value="METHOD">METHOD</option>
                <option value="TEST">TEST</option>
              </select>
            </label>
            <label>
              Relationship
              <select
                value={relationship}
                onChange={(e) => setRelationship(e.target.value as EdgeRelationship | '')}
              >
                <option value="">All</option>
                <option value="CONTAINS">CONTAINS</option>
                <option value="IMPORTS">IMPORTS</option>
                <option value="EXTENDS">EXTENDS</option>
                <option value="IMPLEMENTS">IMPLEMENTS</option>
                <option value="REFERENCES_TYPE">REFERENCES_TYPE</option>
                <option value="CALLS">CALLS</option>
              </select>
            </label>
            <label>
              Search
              <input
                type="search"
                value={search}
                onChange={(e) => setSearch(e.target.value)}
                placeholder="Symbol or file..."
              />
            </label>
            <button type="button" onClick={() => { setPage(0); void load(0); }}>
              Apply
            </button>
          </div>
        </div>

        {loading && <LoadingState label="Loading dependency graph..." />}
        {error && <ErrorState message={error} onRetry={() => void load()} />}

        {!loading && !error && graphPage && graphPage.nodes.length === 0 && (
          <EmptyState
            title="No matching graph nodes"
            description="Try clearing filters or run Analyze Graph & Discover Tests on the Overview tab."
          />
        )}

        {!loading && !error && graphPage && graphPage.nodes.length > 0 && (
          <>
            <p className="muted">
              Showing {graphPage.nodes.length} of {graphPage.totalMatchingNodes} matching nodes (
              {graphPage.edges.length} visible edges, {graphPage.cycles.length} cycles detected).
            </p>

            <div className="graph-canvas-wrap">
              <svg
                className="graph-svg"
                viewBox={`0 0 ${layoutPositions.width} ${layoutPositions.height}`}
                role="img"
                aria-label="Dependency graph visualization"
              >
                {graphPage.edges.map((edge, idx) => {
                  const from = layoutPositions.map.get(edge.source);
                  const to = layoutPositions.map.get(edge.target);
                  if (!from || !to) return null;
                  return (
                    <line
                      key={`${edge.source}-${edge.target}-${edge.relationship}-${idx}`}
                      x1={from.x}
                      y1={from.y}
                      x2={to.x}
                      y2={to.y}
                      stroke={edge.relationship === 'CONTAINS' ? '#334155' : '#38bdf8'}
                      strokeWidth={edge.relationship === 'CONTAINS' ? 1 : 1.7}
                      strokeOpacity={0.65}
                    />
                  );
                })}
                {graphPage.nodes.map((node) => {
                  const pos = layoutPositions.map.get(node.id);
                  if (!pos) return null;
                  const isSelected = selectedNode?.id === node.id;
                  const isImpacted = highlightedSymbols.has(node.id) || highlightedSymbols.has(node.qualifiedName);
                  return (
                    <g
                      key={node.id}
                      transform={`translate(${pos.x}, ${pos.y})`}
                      onClick={() => setSelectedNode(node)}
                      style={{ cursor: 'pointer' }}
                      tabIndex={0}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          setSelectedNode(node);
                        }
                      }}
                    >
                      <circle
                        r={isSelected ? 18 : 14}
                        fill={isImpacted ? '#b45309' : node.kind === 'TEST' ? '#065f46' : '#1d4ed8'}
                        stroke={isSelected ? '#f8fafc' : '#94a3b8'}
                        strokeWidth={isSelected ? 3 : 1.2}
                      />
                      <text y={28} textAnchor="middle" fill="#e2e8f0" fontSize="10">
                        {node.label.slice(0, 18)}
                      </text>
                    </g>
                  );
                })}
              </svg>
            </div>

            <div className="pagination">
              <button
                type="button"
                className="btn-secondary"
                disabled={page === 0}
                onClick={() => {
                  const next = Math.max(0, page - 1);
                  setPage(next);
                  void load(next);
                }}
              >
                Previous Page
              </button>
              <span>Page {graphPage.page + 1}</span>
              <button
                type="button"
                className="btn-secondary"
                disabled={!graphPage.hasMore}
                onClick={() => {
                  const next = page + 1;
                  setPage(next);
                  void load(next);
                }}
              >
                Next Page
              </button>
            </div>
          </>
        )}
      </section>

      {selectedNode && (
        <section className="card">
          <h3>Selected Node: {selectedNode.label}</h3>
          <dl className="status-grid">
            <dt>ID</dt>
            <dd className="mono">{selectedNode.id}</dd>
            <dt>Kind</dt>
            <dd>{selectedNode.kind}</dd>
            <dt>File</dt>
            <dd className="mono">{selectedNode.filePath ?? '-'}</dd>
            <dt>Location</dt>
            <dd>
              {selectedNode.location
                ? `Lines ${selectedNode.location.startLine}-${selectedNode.location.endLine}`
                : 'N/A'}
            </dd>
          </dl>
          <h4>Visible Dependencies ({selectedEdges.length})</h4>
          {selectedEdges.length === 0 ? (
            <p className="muted">No edges within current page/filter.</p>
          ) : (
            <ul className="plain-list mono">
              {selectedEdges.slice(0, 20).map((e, idx) => (
                <li key={idx}>
                  {e.source} —[{e.relationship}]→ {e.target}
                </li>
              ))}
            </ul>
          )}
        </section>
      )}
    </div>
  );
}
