export type OrgRole = 'OWNER' | 'ADMIN' | 'REVIEWER' | 'DEVELOPER';
export type Severity = 'LOW' | 'MEDIUM' | 'HIGH' | 'CRITICAL';
export type MigrationStatus =
  | 'DRAFT'
  | 'QUEUED'
  | 'ANALYZING'
  | 'ANALYZED'
  | 'ANALYSIS_FAILED'
  | 'PENDING_APPROVAL'
  | 'CHANGES_REQUESTED'
  | 'APPROVED'
  | 'REJECTED'
  | 'EXECUTED_EXTERNALLY';

export interface OrgMembership {
  organizationId: string;
  organizationName: string;
  organizationSlug: string;
  role: OrgRole;
}

export interface UserProfile {
  id: string;
  email: string;
  fullName: string;
  organizations: OrgMembership[];
  createdAt: string;
}

export interface MemberDto {
  id: string;
  userId: string;
  email: string;
  fullName: string;
  role: OrgRole;
  createdAt: string;
}

export interface Project {
  id: string;
  organizationId: string;
  name: string;
  slug: string;
  description: string | null;
  userRole: OrgRole;
  migrationCount: number;
  connectionCount: number;
  createdAt: string;
  updatedAt: string;
}

export interface PolicyInfo {
  mediumThreshold: number;
  highThreshold: number;
  criticalThreshold: number;
  requireApprovalScore: number;
  maxConcurrentJobs: number;
  rulesetVersion: string;
}

export interface RecentMigrationItem {
  id: string;
  projectId: string;
  projectName: string;
  title: string;
  status: MigrationStatus;
  riskScore: number | null;
  severity: Severity | null;
  latestJobId: string | null;
  updatedAt: string;
}

export interface DashboardData {
  totalMigrations: number;
  totalAnalyzed: number;
  highRiskCount: number;
  pendingApprovals: number;
  averageRiskScore: number;
  riskDistribution: Record<Severity, number>;
  recentActivity: RecentMigrationItem[];
  pendingQueue: RecentMigrationItem[];
  policy: PolicyInfo;
}

export interface DatabaseConnection {
  id: string;
  projectId: string;
  name: string;
  environment: 'DEV' | 'STAGING' | 'PROD';
  host: string;
  port: number;
  databaseName: string;
  username: string;
  sslMode: 'disable' | 'prefer' | 'require' | 'verify-ca' | 'verify-full';
  readOnlyVerified: boolean;
  lastTestStatus: 'UNTESTED' | 'OK' | 'FAILED';
  lastTestMessage: string | null;
  lastTestedAt: string | null;
  latestSnapshotAt: string | null;
  latestTableCount: number | null;
  createdAt: string;
  updatedAt: string;
}

export interface ConnectionTestResult {
  success: boolean;
  readOnlyVerified: boolean;
  postgresVersion: string | null;
  message: string;
  warnings: string[];
  testedAt: string;
}

export interface SchemaColumn {
  name: string;
  dataType: string;
  nullable: boolean;
  defaultValue: string | null;
  ordinal: number;
}

export interface SchemaConstraint {
  name: string;
  type: string;
  definition: string;
  columns: string[];
  referencedSchema?: string;
  referencedTable?: string;
  referencedColumns?: string[];
}

export interface SchemaIndex {
  name: string;
  unique: boolean;
  primary: boolean;
  definition: string;
  columns: string[];
}

export interface SchemaTable {
  schema: string;
  name: string;
  approxRows: number;
  totalBytes: number;
  columns: SchemaColumn[];
  constraints: SchemaConstraint[];
  indexes: SchemaIndex[];
  triggers: { name: string; definition: string }[];
}

export interface SchemaForeignKey {
  name: string;
  sourceSchema: string;
  sourceTable: string;
  referencedSchema: string;
  referencedTable: string;
  columns: string[];
  referencedColumns: string[];
  definition: string;
}

export interface SchemaView {
  schema: string;
  name: string;
  dependsOn: string[];
}

export interface SchemaSnapshot {
  id: string;
  connectionId: string;
  snapshotHash: string;
  tableCount: number;
  capturedAt: string;
  schema: {
    capturedAt: string;
    tables: SchemaTable[];
    foreignKeys: SchemaForeignKey[];
    views: SchemaView[];
  };
}

export interface AppCodeSnippet {
  filename: string;
  language?: string | null;
  content: string;
}

export interface MigrationSummary {
  id: string;
  projectId: string;
  connectionId: string | null;
  connectionName: string | null;
  environment: string | null;
  title: string;
  description: string | null;
  status: MigrationStatus;
  riskScore: number | null;
  severity: Severity | null;
  latestRevisionId: string | null;
  latestRevisionNumber: number | null;
  latestJobId: string | null;
  version: number;
  createdBy: string;
  createdByEmail: string;
  createdAt: string;
  updatedAt: string;
}

export interface Revision {
  id: string;
  migrationId: string;
  revisionNumber: number;
  sqlContent: string;
  contentHash: string;
  appCodeSnippets: AppCodeSnippet[];
  changeNote: string | null;
  createdBy: string;
  createdByEmail: string;
  createdAt: string;
}

export interface MigrationDetail {
  migration: MigrationSummary;
  latestRevision: Revision;
  userRole: OrgRole;
}

export interface Finding {
  id?: string;
  ruleCode: string;
  category: string;
  severity: Severity;
  source: 'DETERMINISTIC' | 'AI';
  lineStart: number | null;
  lineEnd: number | null;
  affectedObject: string | null;
  title: string;
  description: string;
  evidenceSql: string | null;
  mitigation: string | null;
  scoreImpact: number;
}

export interface StatementSummary {
  index: number;
  statementType: string;
  lineStart: number;
  lineEnd: number;
  targetObjects: string[];
  lockLevel: string;
  rewritesTable: boolean;
  nonTransactional: boolean;
  snippet: string;
}

export interface LockAnalysis {
  highestLockLevel: string;
  hasTableRewrite: boolean;
  hasNonTransactionalDdl: boolean;
  hasLockTimeout: boolean;
  hasStatementTimeout: boolean;
  statements: StatementSummary[];
}

export interface ImpactedObject {
  schemaName: string;
  name: string;
  objectType: string;
  changeType: string;
  existsInSnapshot: boolean;
  approxRows: number;
  totalBytes: number;
  dependentViews: string[];
  inboundForeignKeys: string[];
  triggers: string[];
}

export interface SchemaImpact {
  hasSnapshot: boolean;
  impactedTables: ImpactedObject[];
  impactedViews: string[];
  addedTables: string[];
  droppedTables: string[];
  modifiedTables: string[];
  dependentTables: string[];
}

export interface AppCompatibilityMatch {
  filename: string;
  lineNumber: number;
  symbol: string;
  reason: string;
  excerpt: string;
  source: 'DETERMINISTIC' | 'AI';
}

export interface AppCompatibility {
  hasCodeContext: boolean;
  matches: AppCompatibilityMatch[];
  aiNotes?: string | null;
}

export interface SaferRecommendation {
  title: string;
  rationale: string;
  strategy: string;
  recommendedSql: string;
  rollbackSql?: string | null;
  reanalysisScore: number | null;
  reanalysisSeverity: Severity | null;
  revalidationPassed: boolean;
  revalidationMessage: string;
}

export interface ValidateSqlResponse {
  valid: boolean;
  syntaxError: string | null;
  syntaxErrorLine: number | null;
  deterministicScore: number;
  severity: Severity;
  hasCriticalDestructive: boolean;
  findings: Finding[];
  lockAnalysis: LockAnalysis;
  schemaImpact: SchemaImpact;
  appCompatibility: AppCompatibility;
  categoryScores: Record<string, number>;
  rulesetVersion: string;
}

export interface TriggerAnalysisResponse {
  jobId: string;
  migrationId: string;
  revisionId: string;
  status: 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED';
  cacheHit: boolean;
  deduplicated: boolean;
  correlationId: string;
}

export interface JobStatusDto {
  jobId: string;
  migrationId: string;
  revisionId: string;
  status: 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED';
  attemptCount: number;
  maxAttempts: number;
  aiProviderStatus: 'PENDING' | 'OK' | 'FALLBACK_RULE_ONLY' | 'SKIPPED';
  errorCode: string | null;
  errorMessage: string | null;
  correlationId: string;
  startedAt: string | null;
  completedAt: string | null;
  updatedAt: string;
}

export interface AnalysisReport {
  jobId: string;
  migrationId: string;
  migrationTitle: string;
  migrationStatus: MigrationStatus;
  revisionId: string;
  revisionNumber: number;
  contentHash: string;
  schemaSnapshotId: string | null;
  status: 'QUEUED' | 'RUNNING' | 'COMPLETED' | 'FAILED';
  aiProviderStatus: 'PENDING' | 'OK' | 'FALLBACK_RULE_ONLY' | 'SKIPPED';
  deterministicScore: number | null;
  aiAdjustment: number | null;
  finalScore: number | null;
  severity: Severity | null;
  summaryExplanation: string | null;
  findings: Finding[];
  lockAnalysis: LockAnalysis | null;
  schemaImpact: SchemaImpact | null;
  appCompatibility: AppCompatibility | null;
  recommendations: SaferRecommendation[] | null;
  executionNotes: string | null;
  modelVersion: string | null;
  rulesetVersion: string | null;
  durationMs: number | null;
  correlationId: string;
  completedAt: string | null;
}

export interface ApprovalRecord {
  id: string;
  migrationId: string;
  revisionId: string;
  approvedContentHash: string;
  reviewerId: string;
  reviewerEmail: string;
  reviewerName: string;
  decision: 'APPROVED' | 'REJECTED' | 'CHANGES_REQUESTED';
  overrideCritical: boolean;
  comment: string | null;
  createdAt: string;
}

export interface PendingApprovalItem {
  migrationId: string;
  projectId: string;
  projectName: string;
  title: string;
  revisionId: string;
  revisionNumber: number;
  contentHash: string;
  riskScore: number | null;
  severity: Severity | null;
  latestJobId: string | null;
  version: number;
  updatedAt: string;
}

export interface AuditLogEntry {
  id: string;
  projectId: string | null;
  actorId: string | null;
  actorEmail: string;
  actorRole: string;
  entityType: string;
  entityId: string | null;
  action: string;
  metadata: Record<string, unknown>;
  correlationId: string;
  createdAt: string;
}

export interface ExportMigrationResponse {
  migrationId: string;
  title: string;
  revisionNumber: number;
  contentHash: string;
  status: string;
  riskScore: number | null;
  severity: Severity | null;
  sqlContent: string;
  safetyChecklist: string[];
}

export interface PageResponse<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number;
  size: number;
}
