import type {
  AnalyticsOverview,
  ComparisonReport,
  DiagnosisReport,
  EdgeRelationship,
  GraphPageResponse,
  HealthResponse,
  ImpactReport,
  NodeKind,
  PageResult,
  PatchProposalView,
  RepositoryListItem,
  RepositoryOverview,
  SelectionMode,
  TestCaseView,
  TestFramework,
  TestRunReport,
  TestSelectionResult,
} from './types';

export class ApiError extends Error {
  readonly status: number;

  constructor(status: number, message: string) {
    super(message);
    this.status = status;
  }
}

async function requestJson<T>(url: string, init?: RequestInit): Promise<T> {
  const response = await fetch(url, {
    ...init,
    headers: {
      'Content-Type': 'application/json',
      ...(init?.headers ?? {}),
    },
  });

  if (!response.ok) {
    let message = `HTTP ${response.status}`;
    try {
      const body = (await response.json()) as { message?: string; error?: string };
      if (body.message) {
        message = body.message;
      } else if (body.error) {
        message = body.error;
      }
    } catch {
      // Keep default HTTP status message
    }
    throw new ApiError(response.status, message);
  }

  return (await response.json()) as T;
}

async function requestText(url: string): Promise<string> {
  const response = await fetch(url);
  if (!response.ok) {
    throw new ApiError(response.status, `HTTP ${response.status}`);
  }
  return response.text();
}

export const patchwiseApi = {
  getHealth: () => requestJson<HealthResponse>('/api/health'),

  listRepositories: (page = 0, size = 20) =>
    requestJson<PageResult<RepositoryListItem>>(`/api/repositories?page=${page}&size=${size}`),

  ingestRepository: (path: string) =>
    requestJson<RepositoryListItem>('/api/repositories/ingest', {
      method: 'POST',
      body: JSON.stringify({ path }),
    }),

  getRepositoryOverview: (id: number) =>
    requestJson<RepositoryOverview>(`/api/repositories/${id}/overview`),

  analyzeRepository: (id: number) =>
    requestJson<unknown>(`/api/repositories/${id}/analyze`, { method: 'POST' }),

  queryGraph: (
    id: number,
    params: {
      kind?: NodeKind | '';
      relationship?: EdgeRelationship | '';
      search?: string;
      page?: number;
      size?: number;
    },
  ) => {
    const qs = new URLSearchParams();
    if (params.kind) qs.set('kind', params.kind);
    if (params.relationship) qs.set('relationship', params.relationship);
    if (params.search) qs.set('search', params.search);
    qs.set('page', String(params.page ?? 0));
    qs.set('size', String(params.size ?? 80));
    return requestJson<GraphPageResponse>(`/api/repositories/${id}/graph/query?${qs.toString()}`);
  },

  analyzeImpact: (
    id: number,
    body: {
      changedSymbols?: string[];
      basePath?: string;
      targetPath?: string;
      baseRevision?: string;
      targetRevision?: string;
      algorithm?: 'BFS' | 'DFS';
      direction?: 'FORWARD' | 'REVERSE';
      maxDepth?: number;
    },
  ) =>
    requestJson<ImpactReport>(`/api/repositories/${id}/impact`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  discoverTests: (id: number) =>
    requestJson<{ discoveredTestCount: number }>(`/api/repositories/${id}/tests/discover`, {
      method: 'POST',
    }),

  listTests: (
    id: number,
    params: { framework?: TestFramework | ''; search?: string; page?: number; size?: number },
  ) => {
    const qs = new URLSearchParams();
    if (params.framework) qs.set('framework', params.framework);
    if (params.search) qs.set('search', params.search);
    qs.set('page', String(params.page ?? 0));
    qs.set('size', String(params.size ?? 50));
    return requestJson<PageResult<TestCaseView>>(`/api/repositories/${id}/tests?${qs.toString()}`);
  },

  selectTests: (
    id: number,
    body: { changedFiles: string[]; changedSymbols: string[]; mode: SelectionMode },
  ) =>
    requestJson<TestSelectionResult>(`/api/repositories/${id}/tests/select`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  runTests: (
    id: number,
    body: { changedFiles: string[]; changedSymbols: string[]; mode: SelectionMode },
  ) =>
    requestJson<TestRunReport>(`/api/repositories/${id}/tests/run`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  compareTests: (
    id: number,
    body: { changedFiles: string[]; changedSymbols: string[]; mode: SelectionMode },
  ) =>
    requestJson<ComparisonReport>(`/api/repositories/${id}/tests/compare`, {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  listDiagnoses: (id: number, page = 0, size = 20) =>
    requestJson<PageResult<DiagnosisReport>>(`/api/repositories/${id}/diagnoses?page=${page}&size=${size}`),

  createDiagnosis: (body: {
    repositoryId: number;
    failedTestName: string;
    exceptionType?: string;
    errorMessage?: string;
    stackTrace?: string;
    changedFiles?: string[];
    provider?: string;
  }) =>
    requestJson<DiagnosisReport>('/api/diagnoses', {
      method: 'POST',
      body: JSON.stringify(body),
    }),

  rerunDiagnosis: (id: number, provider?: string) =>
    requestJson<DiagnosisReport>(`/api/diagnoses/${id}/rerun`, {
      method: 'POST',
      body: JSON.stringify({ provider }),
    }),

  listPatches: (id: number, page = 0, size = 20) =>
    requestJson<PageResult<PatchProposalView>>(`/api/repositories/${id}/patches?page=${page}&size=${size}`),

  generatePatch: (diagnosisId: number, provider?: string, customPatchText?: string) =>
    requestJson<PatchProposalView>(`/api/diagnoses/${diagnosisId}/patches`, {
      method: 'POST',
      body: JSON.stringify({ provider, customPatchText }),
    }),

  getPatchDiff: (patchId: number) => requestText(`/api/patches/${patchId}/diff`),

  verifyPatch: (patchId: number, runFullSuite: boolean, skipTests = false) =>
    requestJson<PatchProposalView>(`/api/patches/${patchId}/verify`, {
      method: 'POST',
      body: JSON.stringify({ runFullSuite, skipTests }),
    }),

  rejectPatch: (patchId: number) =>
    requestJson<PatchProposalView>(`/api/patches/${patchId}/reject`, { method: 'POST' }),

  approvePatchManually: (patchId: number) =>
    requestJson<PatchProposalView>(`/api/patches/${patchId}/approve`, { method: 'POST' }),

  getAnalytics: (repositoryId?: number) =>
    requestJson<AnalyticsOverview>(
      repositoryId ? `/api/analytics?repositoryId=${repositoryId}` : '/api/analytics',
    ),
};
