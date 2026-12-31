import { useCallback, useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  AlertTriangle,
  ArrowLeft,
  Bot,
  CheckCircle2,
  Cpu,
  Download,
  GitPullRequest,
  ShieldCheck,
  XCircle,
} from 'lucide-react';
import { apiRequest, downloadTextFile } from '../lib/api';
import { useApp } from '../lib/context';
import type {
  AnalysisReport,
  ExportMigrationResponse,
  MigrationDetail,
  SaferRecommendation,
  SchemaSnapshot,
} from '../types/api';
import { Banner, EmptyState, RiskBadge, ScoreBar, Spinner, StatusPill } from '../components/Ui';
import { FindingList } from '../components/FindingList';
import { SqlDiffViewer } from '../components/SqlDiffViewer';
import { SchemaImpactGraph } from '../components/SchemaImpactGraph';

type TabKey = 'overview' | 'findings' | 'recommendations' | 'impact' | 'compatibility';

export function AnalysisReportPage() {
  const { jobId } = useParams<{ jobId: string }>();
  const navigate = useNavigate();
  const { theme } = useApp();

  const [report, setReport] = useState<AnalysisReport | null>(null);
  const [migration, setMigration] = useState<MigrationDetail | null>(null);
  const [snapshot, setSnapshot] = useState<SchemaSnapshot | null>(null);
  const [tab, setTab] = useState<TabKey>('overview');
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const loadAll = useCallback(async () => {
    if (!jobId) return;
    setLoading(true);
    setError(null);
    try {
      const rep = await apiRequest<AnalysisReport>(`/analysis-jobs/${jobId}/report`);
      setReport(rep);
      const detail = await apiRequest<MigrationDetail>(`/migrations/${rep.migrationId}`);
      setMigration(detail);
      if (detail.migration.connectionId) {
        apiRequest<SchemaSnapshot>(
          `/projects/${detail.migration.projectId}/connections/${detail.migration.connectionId}/schema`,
        )
          .then(setSnapshot)
          .catch(() => setSnapshot(null));
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load analysis report.');
    } finally {
      setLoading(false);
    }
  }, [jobId]);

  useEffect(() => {
    void loadAll();
  }, [loadAll]);

  async function handleSubmitForApproval() {
    if (!report) return;
    setBusy(true);
    setError(null);
    try {
      await apiRequest(`/migrations/${report.migrationId}/submit`, { method: 'POST' });
      setNotice('Submitted for human approval.');
      await loadAll();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to submit.');
    } finally {
      setBusy(false);
    }
  }

  async function handleApplyRecommendation(rec: SaferRecommendation) {
    if (!report) return;
    if (!window.confirm('Apply this recommendation as a new DRAFT revision? It will NOT execute automatically and requires fresh analysis & approval.')) {
      return;
    }
    setBusy(true);
    setError(null);
    try {
      const updated = await apiRequest<MigrationDetail>(`/migrations/${report.migrationId}/revisions`, {
        method: 'POST',
        body: {
          sqlContent: rec.recommendedSql,
          connectionId: migration?.migration.connectionId || null,
          appCodeSnippets: migration?.latestRevision.appCodeSnippets || [],
          changeNote: `Applied AI recommendation: ${rec.title}`,
        },
      });
      navigate(`/workbench/${updated.migration.id}`);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to apply recommendation.');
    } finally {
      setBusy(false);
    }
  }

  async function handleExport() {
    if (!report) return;
    setError(null);
    try {
      const exp = await apiRequest<ExportMigrationResponse>(`/migrations/${report.migrationId}/export`);
      const header = [
        `-- SchemaSentry AI Approved Export`,
        `-- Title: ${exp.title}`,
        `-- Revision: #${exp.revisionNumber}`,
        `-- Approved SHA-256: ${exp.contentHash}`,
        `-- Risk: ${exp.riskScore ?? 'N/A'} (${exp.severity ?? 'N/A'})`,
        `-- Safety Checklist:`,
        ...exp.safetyChecklist.map((c) => `--   [ ] ${c}`),
        '',
      ].join('\n');
      downloadTextFile(`${exp.title.toLowerCase().replace(/[^a-z0-9]+/g, '-')}-r${exp.revisionNumber}.sql`, header + exp.sqlContent);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Approval required before export.');
    }
  }

  if (loading) return <Spinner label="Loading analysis report..." />;
  if (!report) {
    return (
      <div className="mx-auto max-w-4xl p-6 space-y-3">
        {error && <Banner message={error} />}
        <Link to="/workbench" className="text-xs text-indigo-500 hover:underline">← Back to Workbench</Link>
      </div>
    );
  }

  const recs = Array.isArray(report.recommendations) ? report.recommendations : [];
  const originalSql = migration?.latestRevision.sqlContent ?? '';
  const canSubmit = ['ANALYZED', 'CHANGES_REQUESTED', 'REJECTED'].includes(report.migrationStatus);
  const canExport = report.migrationStatus === 'APPROVED' || report.migrationStatus === 'EXECUTED_EXTERNALLY';

  return (
    <div className="mx-auto max-w-7xl space-y-5 p-6">
      {/* Header */}
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <Link
            to={`/workbench/${report.migrationId}`}
            className="inline-flex items-center gap-1 text-[11px] text-zinc-500 hover:text-zinc-900 dark:hover:text-zinc-100"
          >
            <ArrowLeft className="h-3 w-3" /> Back to Workbench
          </Link>
          <div className="mt-1.5 flex flex-wrap items-center gap-2.5">
            <h1 className="text-lg font-semibold tracking-tight">{report.migrationTitle}</h1>
            <StatusPill status={report.migrationStatus} />
            <span className="rounded border border-zinc-200 dark:border-zinc-800 px-1.5 py-0.5 font-mono text-[10px] text-zinc-500">
              rev #{report.revisionNumber}
            </span>
          </div>
          <p className="mt-1 font-mono text-[11px] text-zinc-500">
            SHA-256: {report.contentHash.slice(0, 16)}… · Ruleset v{report.rulesetVersion || '—'} ·{' '}
            {report.durationMs ?? 0}ms
            {report.modelVersion ? ` · Model: ${report.modelVersion}` : ''}
          </p>
        </div>

        <div className="flex flex-wrap items-center gap-2">
          {canSubmit && (
            <button
              type="button"
              disabled={busy}
              onClick={handleSubmitForApproval}
              className="inline-flex items-center gap-1.5 rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-semibold text-white dark:text-zinc-950 hover:opacity-90 disabled:opacity-50"
            >
              <GitPullRequest className="h-3.5 w-3.5" /> Submit for Approval
            </button>
          )}
          <Link
            to="/approvals"
            className="rounded-md border border-zinc-300 dark:border-zinc-700 px-3 py-1.5 text-xs font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800"
          >
            Approvals Queue
          </Link>
          {canExport && (
            <button
              type="button"
              onClick={handleExport}
              className="inline-flex items-center gap-1.5 rounded-md border border-emerald-500/40 bg-emerald-500/10 px-3 py-1.5 text-xs font-medium text-emerald-700 dark:text-emerald-400 hover:bg-emerald-500/20"
            >
              <Download className="h-3.5 w-3.5" /> Export Approved SQL
            </button>
          )}
        </div>
      </div>

      {error && <Banner message={error} />}
      {notice && <Banner tone="success" message={notice} />}
      {report.aiProviderStatus === 'FALLBACK_RULE_ONLY' && (
        <Banner
          tone="warn"
          title="Deterministic-only report (FALLBACK_RULE_ONLY)"
          message="Gemini AI was unavailable, unconfigured, or timed out. All deterministic pglast risk findings, lock checks, and schema impacts remain intact."
        />
      )}

      {/* Score Banner */}
      <div className="grid gap-3 md:grid-cols-4">
        <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4 md:col-span-2">
          <div className="flex items-center justify-between">
            <span className="text-xs font-medium text-zinc-500">Final Hybrid Risk Score</span>
            <RiskBadge severity={report.severity} score={report.finalScore} />
          </div>
          <div className="mt-3">
            {report.finalScore !== null && report.severity && (
              <ScoreBar score={report.finalScore} severity={report.severity} />
            )}
          </div>
          <div className="mt-3 flex flex-wrap gap-4 font-mono text-[11px] text-zinc-500">
            <span className="inline-flex items-center gap-1">
              <Cpu className="h-3 w-3" /> Deterministic: {report.deterministicScore ?? 0}
            </span>
            <span className="inline-flex items-center gap-1">
              <Bot className="h-3 w-3" /> AI Adjustment:{' '}
              {report.aiAdjustment !== null && report.aiAdjustment > 0
                ? `+${report.aiAdjustment}`
                : report.aiAdjustment ?? 0}
            </span>
            <span>AI Status: {report.aiProviderStatus}</span>
          </div>
        </div>

        <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
          <p className="text-[11px] font-medium text-zinc-500">Highest Lock Level</p>
          <p className="mt-1.5 font-mono text-sm font-semibold">
            {report.lockAnalysis?.highestLockLevel || 'NONE'}
          </p>
          <p className="mt-1 text-[11px] text-zinc-500">
            {report.lockAnalysis?.hasTableRewrite ? 'Table rewrite possible' : 'No table rewrite detected'}
          </p>
        </div>

        <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
          <p className="text-[11px] font-medium text-zinc-500">Findings &amp; Alternatives</p>
          <p className="mt-1.5 font-mono text-sm font-semibold">
            {report.findings.length} finding{report.findings.length === 1 ? '' : 's'}
          </p>
          <p className="mt-1 text-[11px] text-zinc-500">
            {recs.length} recommendation{recs.length === 1 ? '' : 's'}
          </p>
        </div>
      </div>

      {/* Tabs */}
      <div className="flex flex-wrap gap-1 border-b border-zinc-200 dark:border-zinc-800">
        {(
          [
            { key: 'overview', label: 'Overview' },
            { key: 'findings', label: `Findings (${report.findings.length})` },
            { key: 'recommendations', label: `Safer SQL (${recs.length})` },
            { key: 'impact', label: 'Schema Impact' },
            { key: 'compatibility', label: 'App Compatibility' },
          ] as { key: TabKey; label: string }[]
        ).map((t) => (
          <button
            key={t.key}
            type="button"
            onClick={() => setTab(t.key)}
            className={`border-b-2 px-3 py-2 text-xs font-medium transition-colors ${
              tab === t.key
                ? 'border-zinc-900 dark:border-white text-zinc-900 dark:text-white'
                : 'border-transparent text-zinc-500 hover:text-zinc-800 dark:hover:text-zinc-200'
            }`}
          >
            {t.label}
          </button>
        ))}
      </div>

      {/* Tab Content */}
      {tab === 'overview' && (
        <div className="grid gap-4 lg:grid-cols-3">
          <div className="space-y-4 lg:col-span-2">
            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
              <h2 className="flex items-center gap-1.5 text-xs font-semibold">
                {report.aiProviderStatus === 'OK' ? (
                  <Bot className="h-3.5 w-3.5 text-indigo-500" />
                ) : (
                  <Cpu className="h-3.5 w-3.5 text-zinc-500" />
                )}
                {report.aiProviderStatus === 'OK' ? 'AI Risk Explanation' : 'Deterministic Summary'}
              </h2>
              <p className="mt-2 whitespace-pre-wrap text-xs leading-relaxed text-zinc-700 dark:text-zinc-300">
                {report.summaryExplanation || 'No summary generated.'}
              </p>
            </div>

            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
              <h2 className="text-xs font-semibold">Execution Notes &amp; Rollout Safety</h2>
              <p className="mt-2 whitespace-pre-wrap text-xs leading-relaxed text-zinc-700 dark:text-zinc-300">
                {report.executionNotes || 'Review manually and test on staging before production execution.'}
              </p>
            </div>
          </div>

          <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4 space-y-2.5">
            <h2 className="text-xs font-semibold">Safety Signals</h2>
            <ul className="space-y-2 text-xs">
              <li className="flex items-center justify-between">
                <span className="text-zinc-500">lock_timeout set</span>
                <span className="font-mono">{report.lockAnalysis?.hasLockTimeout ? 'YES' : 'NO'}</span>
              </li>
              <li className="flex items-center justify-between">
                <span className="text-zinc-500">Non-transactional DDL</span>
                <span className="font-mono">{report.lockAnalysis?.hasNonTransactionalDdl ? 'YES' : 'NO'}</span>
              </li>
              <li className="flex items-center justify-between">
                <span className="text-zinc-500">Table rewrite risk</span>
                <span className="font-mono">{report.lockAnalysis?.hasTableRewrite ? 'YES' : 'NO'}</span>
              </li>
              <li className="flex items-center justify-between">
                <span className="text-zinc-500">Live snapshot pinned</span>
                <span className="font-mono">{report.schemaImpact?.hasSnapshot ? 'YES' : 'NO'}</span>
              </li>
              <li className="flex items-center justify-between">
                <span className="text-zinc-500">Code context attached</span>
                <span className="font-mono">{report.appCompatibility?.hasCodeContext ? 'YES' : 'NO'}</span>
              </li>
            </ul>
          </div>
        </div>
      )}

      {tab === 'findings' && <FindingList findings={report.findings} />}

      {tab === 'recommendations' && (
        <div className="space-y-4">
          {recs.length === 0 ? (
            <EmptyState
              title="No AI recommendations available"
              description={
                report.aiProviderStatus === 'FALLBACK_RULE_ONLY'
                  ? 'Gemini API was unavailable for this analysis run. Configure GEMINI_API_KEY and re-analyze to receive safer SQL alternatives.'
                  : 'No safer rewrite alternatives were returned for this migration.'
              }
            />
          ) : (
            recs.map((rec, i) => (
              <div
                key={i}
                className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4 space-y-3"
              >
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div>
                    <div className="flex flex-wrap items-center gap-2">
                      <h3 className="text-sm font-semibold">{rec.title}</h3>
                      <span className="rounded border border-zinc-200 dark:border-zinc-700 px-1.5 py-0.5 font-mono text-[10px] text-zinc-500">
                        {rec.strategy}
                      </span>
                    </div>
                    <p className="mt-1 text-xs text-zinc-600 dark:text-zinc-400">{rec.rationale}</p>
                  </div>

                  <div className="flex items-center gap-2">
                    {rec.revalidationPassed ? (
                      <span className="inline-flex items-center gap-1 rounded border border-emerald-500/30 bg-emerald-500/10 px-2 py-0.5 text-[11px] font-medium text-emerald-700 dark:text-emerald-400">
                        <CheckCircle2 className="h-3.5 w-3.5" /> Re-validated
                      </span>
                    ) : (
                      <span className="inline-flex items-center gap-1 rounded border border-rose-500/30 bg-rose-500/10 px-2 py-0.5 text-[11px] font-medium text-rose-700 dark:text-rose-400">
                        <XCircle className="h-3.5 w-3.5" /> Failed Re-validation
                      </span>
                    )}
                    {rec.reanalysisSeverity && (
                      <RiskBadge severity={rec.reanalysisSeverity} score={rec.reanalysisScore} />
                    )}
                  </div>
                </div>

                <p className="flex items-center gap-1.5 text-[11px] text-zinc-500">
                  {rec.revalidationPassed ? (
                    <ShieldCheck className="h-3.5 w-3.5 text-emerald-500" />
                  ) : (
                    <AlertTriangle className="h-3.5 w-3.5 text-rose-500" />
                  )}
                  {rec.revalidationMessage}
                </p>

                <SqlDiffViewer
                  oldSql={originalSql}
                  newSql={rec.recommendedSql}
                  oldLabel={`Current (rev #${report.revisionNumber})`}
                  newLabel="Recommended Alternative"
                />

                {rec.rollbackSql && (
                  <details className="rounded border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950 p-2.5 text-xs">
                    <summary className="cursor-pointer font-medium text-zinc-600 dark:text-zinc-400">
                      Rollback SQL guidance
                    </summary>
                    <pre className="mt-2 overflow-x-auto font-mono text-[11px]">{rec.rollbackSql}</pre>
                  </details>
                )}

                <div className="flex items-center justify-between pt-1">
                  <span className="text-[11px] text-zinc-500">
                    AI-generated SQL is never executed automatically.
                  </span>
                  <button
                    type="button"
                    disabled={busy || !rec.revalidationPassed}
                    onClick={() => handleApplyRecommendation(rec)}
                    className="rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-medium text-white dark:text-zinc-950 hover:opacity-90 disabled:opacity-40"
                  >
                    Apply as New Draft Revision
                  </button>
                </div>
              </div>
            ))
          )}
        </div>
      )}

      {tab === 'impact' && (
        <div className="space-y-4">
          <SchemaImpactGraph
            tables={snapshot?.schema.tables || []}
            foreignKeys={snapshot?.schema.foreignKeys || []}
            impact={report.schemaImpact}
            dark={theme === 'dark'}
          />
          {report.schemaImpact && report.schemaImpact.impactedTables.length > 0 && (
            <div className="overflow-x-auto rounded-lg border border-zinc-200 dark:border-zinc-800">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-900 text-[10px] uppercase tracking-wider text-zinc-500">
                  <tr>
                    <th className="px-3 py-2">Object</th>
                    <th className="px-3 py-2">Change</th>
                    <th className="px-3 py-2">Approx Rows</th>
                    <th className="px-3 py-2">Dependent Views</th>
                    <th className="px-3 py-2">Inbound FKs</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-zinc-200 dark:divide-zinc-800 font-mono text-[11px]">
                  {report.schemaImpact.impactedTables.map((obj) => (
                    <tr key={`${obj.schemaName}.${obj.name}`}>
                      <td className="px-3 py-2 font-medium">{obj.schemaName}.{obj.name}</td>
                      <td className="px-3 py-2">{obj.changeType}</td>
                      <td className="px-3 py-2">~{obj.approxRows.toLocaleString()}</td>
                      <td className="px-3 py-2 text-zinc-500">{obj.dependentViews.join(', ') || '—'}</td>
                      <td className="px-3 py-2 text-zinc-500">{obj.inboundForeignKeys.join(', ') || '—'}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {tab === 'compatibility' && (
        <div className="space-y-3">
          {report.appCompatibility?.aiNotes && (
            <Banner tone="info" title="AI Compatibility Assessment" message={report.appCompatibility.aiNotes} />
          )}
          {!report.appCompatibility?.hasCodeContext ? (
            <EmptyState
              title="No application code context attached"
              description="Open this migration in the SQL Workbench and attach ORM models, SQL queries, or service files to detect breaking references."
            />
          ) : report.appCompatibility.matches.length === 0 ? (
            <EmptyState
              title="No breaking symbol matches found"
              description="None of the modified tables or columns matched identifiers inside the submitted code snippets."
            />
          ) : (
            <div className="space-y-2">
              {report.appCompatibility.matches.map((m, idx) => (
                <div
                  key={idx}
                  className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-3 text-xs"
                >
                  <div className="flex items-center justify-between gap-2 font-mono text-[11px]">
                    <span className="font-semibold text-orange-500">{m.symbol}</span>
                    <span className="text-zinc-500">
                      {m.filename}:{m.lineNumber}
                    </span>
                  </div>
                  <p className="mt-1 text-zinc-600 dark:text-zinc-400">{m.reason}</p>
                  <pre className="mt-2 overflow-x-auto rounded border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950 px-2.5 py-1.5 font-mono text-[11px]">
                    {m.excerpt}
                  </pre>
                </div>
              ))}
            </div>
          )}
        </div>
      )}
    </div>
  );
}
