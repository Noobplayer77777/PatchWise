export interface HealthResponse {
  status: string;
  service: string;
  version: string;
  timestamp: string;
}

export interface PageResult<T> {
  items: T[];
  page: number;
  size: number;
  totalItems: number;
  hasMore: boolean;
}

export interface RepositoryListItem {
  id: number;
  name: string;
  rootPath: string;
  lastIngestedAt: string;
  totalFiles: number;
  totalTypes: number;
  totalMethods: number;
  totalImports: number;
  totalTests: number;
}

export interface RecentRunSummary {
  id: number;
  executedAt: string;
  mode: SelectionMode;
  totalTests: number;
  passedTests: number;
  failedTests: number;
  durationMs: number;
}

export interface RecentFailureSummary {
  id: number;
  failedTestName: string;
  exceptionType: string | null;
  errorMessage: string | null;
  durationMs: number;
  failedAt: string;
}

export interface RepositoryOverview {
  id: number;
  name: string;
  rootPath: string;
  lastIngestedAt: string;
  totalFiles: number;
  parsedFiles: number;
  failedFiles: number;
  totalTypes: number;
  totalMethods: number;
  totalFields: number;
  totalImports: number;
  totalTests: number;
  graphNodeCount: number;
  graphEdgeCount: number;
  graphCycleCount: number;
  recentRuns: RecentRunSummary[];
  recentFailures: RecentFailureSummary[];
}

export interface SourceLocation {
  startLine: number;
  startColumn: number;
  endLine: number;
  endColumn: number;
}

export type NodeKind = 'REPOSITORY' | 'FILE' | 'TYPE' | 'METHOD' | 'TEST';
export type EdgeRelationship =
  | 'CONTAINS'
  | 'IMPORTS'
  | 'EXTENDS'
  | 'IMPLEMENTS'
  | 'REFERENCES_TYPE'
  | 'CALLS';

export interface GraphNode {
  id: string;
  kind: NodeKind;
  label: string;
  qualifiedName: string;
  filePath: string | null;
  location: SourceLocation | null;
}

export interface GraphEdge {
  source: string;
  target: string;
  relationship: EdgeRelationship;
  startLine: number | null;
}

export interface GraphPageResponse {
  repositoryId: number;
  repositoryName: string;
  nodes: GraphNode[];
  edges: GraphEdge[];
  cycles: string[][];
  totalMatchingNodes: number;
  totalGraphEdges: number;
  page: number;
  size: number;
  hasMore: boolean;
}

export interface AffectedSymbol {
  nodeKey: string;
  kind: NodeKind;
  label: string;
  filePath: string | null;
  depth: number;
  relationshipType: EdgeRelationship | null;
  relationshipPath: string[];
  location: SourceLocation | null;
}

export interface ChangeSet {
  addedFiles: string[];
  removedFiles: string[];
  modifiedFiles: string[];
  changedClasses: string[];
  changedMethods: string[];
}

export interface RiskIndicators {
  affectedSymbolCount: number;
  affectedFileCount: number;
  affectedTestCount: number;
  maxDepthReached: number;
  hasCyclesInImpact: boolean;
  riskLevel: 'LOW' | 'MEDIUM' | 'HIGH';
}

export interface RiskComponent {
  feature: string;
  rawValue: number;
  normalizedValue: number;
  effectiveWeight: number;
  contributionPoints: number;
  explanation: string;
}

export interface ChangeRiskScore {
  totalScore: number;
  riskBand: 'LOW' | 'MEDIUM' | 'HIGH';
  coldStart: boolean;
  ablatedFeature: string | null;
  components: RiskComponent[];
  disclaimer: string;
}

export interface ImpactReport {
  repositoryId: number;
  algorithm: 'BFS' | 'DFS';
  direction: 'FORWARD' | 'REVERSE';
  seedSymbols: string[];
  changeSet: ChangeSet | null;
  affectedFiles: string[];
  affectedSymbols: AffectedSymbol[];
  riskIndicators: RiskIndicators;
  riskScore?: ChangeRiskScore;
}

export type SelectionMode = 'DIRECT' | 'TRANSITIVE' | 'FULL_SUITE';
export type TestFramework = 'JUNIT4' | 'JUNIT5';

export interface TestCaseView {
  id: number;
  className: string;
  methodName: string;
  filePath: string;
  framework: TestFramework;
  startLine: number | null;
  endLine: number | null;
  historicalFailureCount: number;
  mappedSymbols: string[];
}

export interface SelectedTest {
  testId: number;
  className: string;
  methodName: string;
  filePath: string;
  framework: TestFramework;
  score: number;
  graphDistance: number;
  matchedChangedSymbolCount: number;
  historicalFailureCount: number;
  reasons: string[];
  dependencyPaths: string[][];
}

export interface ExcludedTest {
  testId: number;
  className: string;
  methodName: string;
  filePath: string;
  reason: string;
}

export interface TestSelectionResult {
  repositoryId: number;
  mode: SelectionMode;
  totalDiscoveredTests: number;
  selectedCount: number;
  excludedCount: number;
  selectedTests: SelectedTest[];
  excludedTests: ExcludedTest[];
}

export interface ExecutedTestCase {
  className: string;
  methodName: string;
  status: string;
  durationMs: number;
  failureMessage: string | null;
  failureStackTrace: string | null;
}

export interface TestRunReport {
  runId: number;
  repositoryId: number;
  mode: SelectionMode;
  totalTests: number;
  passedTests: number;
  failedTests: number;
  durationMs: number;
  exitCode: number;
  stdout: string;
  stderr: string;
  testCases: ExecutedTestCase[];
}

export interface ComparisonMetrics {
  fullSuiteTestCount: number;
  selectedTestCount: number;
  fullSuiteDurationMs: number;
  selectedDurationMs: number;
  testReductionPercent: number;
  executionTimeReductionPercent: number;
  missedFailureCount: number;
  selectionRecall: number;
  precision: number;
}

export interface ComparisonReport {
  repositoryId: number;
  selectedMode: SelectionMode;
  selectedRun: TestRunReport;
  fullSuiteRun: TestRunReport;
  metrics: ComparisonMetrics;
}

export interface StackFrame {
  rawLine: string;
  className: string;
  methodName: string;
  fileName: string;
  lineNumber: number | null;
  resolvedFilePath: string | null;
  resolved: boolean;
}

export interface EvidenceFragment {
  evidenceId: string;
  sourceKind: string;
  filePath: string | null;
  startLine: number | null;
  endLine: number | null;
  content: string;
  truncated: boolean;
}

export interface EvidenceClaim {
  evidenceId: string;
  claim: string;
}

export interface DiagnosisReport {
  id: number;
  providerName: string;
  modelName: string;
  verificationStatus: string;
  createdAt: string;
  observedFacts: {
    failureId: number;
    repositoryId: number;
    failedTestName: string;
    exceptionType: string | null;
    errorMessage: string | null;
    durationMs: number;
    failedAt: string;
    parsedStackFrames: StackFrame[];
    evidenceFragments: EvidenceFragment[];
  };
  modelHypotheses: {
    summary: string;
    likelyRootCause: string;
    confidence: number;
    evidenceItems: EvidenceClaim[];
    affectedSymbols: string[];
  };
  recommendations: {
    suggestedNextInvestigationSteps: string[];
    proposedFixDescription: string;
  };
}

export type PatchVerdict =
  | 'VERIFIED'
  | 'COMPILES_ONLY'
  | 'TEST_FAILURE'
  | 'DOES_NOT_COMPILE'
  | 'NOT_APPLIED'
  | 'REJECTED';

export interface VerificationSummary {
  id: number;
  verdict: PatchVerdict;
  baseIdentity: string;
  isolationMode: string;
  compileExitCode: number | null;
  compileDurationMs: number | null;
  testExitCode: number | null;
  testDurationMs: number | null;
  selectedTestsTotal: number;
  selectedTestsPassed: number;
  selectedTestsFailed: number;
  fullSuiteRan: boolean;
  regressionDetected: boolean;
  baselineSummary: string | null;
  patchedSummary: string | null;
  failureDetails: string | null;
  verifiedAt: string;
}

export interface PatchProposalView {
  id: number;
  diagnosisId: number;
  changedFiles: string[];
  changedLineSummary: {
    linesAdded: number;
    linesRemoved: number;
    hunkCount: number;
  };
  providerName: string;
  modelName: string;
  verificationStatus: PatchVerdict;
  baseIdentity: string | null;
  manualApproved: boolean;
  approvedAt: string | null;
  createdAt: string;
  verifications: VerificationSummary[];
}

export interface ModuleFailureCount {
  module: string;
  failureCount: number;
}

export interface RepositoryHealthItem {
  repositoryId: number;
  name: string;
  totalFiles: number;
  totalTests: number;
  failureCount: number;
  verifiedPatchCount: number;
}

export interface AnalyticsOverview {
  testSelectionEfficiency: RecentRunSummary[];
  failureFrequencyByModule: ModuleFailureCount[];
  averageDiagnosisLatencyMs: number | null;
  completedDiagnosisCount: number;
  patchVerificationSuccessRate: number | null;
  totalVerificationCount: number;
  repositoryHealthSummary: RepositoryHealthItem[];
}
