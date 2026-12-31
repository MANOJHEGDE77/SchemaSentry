import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { CheckCircle2, GitCompare, Search } from 'lucide-react';
import { apiRequest, formatRelativeTime } from '../lib/api';
import { useApp } from '../lib/context';
import type {
  ApprovalRecord,
  AuditLogEntry,
  MigrationSummary,
  PageResponse,
  Revision,
} from '../types/api';
import { Banner, EmptyState, Modal, RiskBadge, Spinner, StatusPill } from '../components/Ui';
import { SqlDiffViewer } from '../components/SqlDiffViewer';

export function HistoryPage() {
  const { activeProject } = useApp();
  const [tab, setTab] = useState<'migrations' | 'audit'>('migrations');

  const [migrations, setMigrations] = useState<MigrationSummary[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditLogEntry[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [q, setQ] = useState('');
  const [statusFilter, setStatusFilter] = useState('');
  const [severityFilter, setSeverityFilter] = useState('');
  const [auditActionFilter, setAuditActionFilter] = useState('');

  // Version compare modal
  const [compareTarget, setCompareTarget] = useState<MigrationSummary | null>(null);
  const [revisions, setRevisions] = useState<Revision[]>([]);
  const [approvals, setApprovals] = useState<ApprovalRecord[]>([]);
  const [oldRevIdx, setOldRevIdx] = useState(1);
  const [newRevIdx, setNewRevIdx] = useState(0);

  const loadData = useCallback(async () => {
    if (!activeProject) return;
    setLoading(true);
    setError(null);
    try {
      if (tab === 'migrations') {
        const params = new URLSearchParams({ page: '0', size: '50' });
        if (q.trim()) params.set('q', q.trim());
        if (statusFilter) params.set('status', statusFilter);
        if (severityFilter) params.set('severity', severityFilter);
        const res = await apiRequest<PageResponse<MigrationSummary>>(
          `/projects/${activeProject.id}/migrations?${params.toString()}`,
        );
        setMigrations(res.content);
      } else {
        const params = new URLSearchParams({ page: '0', size: '50' });
        if (auditActionFilter.trim()) params.set('action', auditActionFilter.trim());
        const res = await apiRequest<PageResponse<AuditLogEntry>>(
          `/projects/${activeProject.id}/audit-logs?${params.toString()}`,
        );
        setAuditLogs(res.content);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load history.');
    } finally {
      setLoading(false);
    }
  }, [activeProject, tab, q, statusFilter, severityFilter, auditActionFilter]);

  useEffect(() => {
    void loadData();
  }, [loadData]);

  async function openHistory(m: MigrationSummary) {
    setCompareTarget(m);
    try {
      const [revs, apps] = await Promise.all([
        apiRequest<Revision[]>(`/migrations/${m.id}/revisions`),
        apiRequest<ApprovalRecord[]>(`/migrations/${m.id}/approvals`),
      ]);
      setRevisions(revs);
      setApprovals(apps);
      setNewRevIdx(0);
      setOldRevIdx(Math.min(1, Math.max(0, revs.length - 1)));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load revision history.');
    }
  }

  async function markExecuted(m: MigrationSummary) {
    if (!window.confirm(`Mark "${m.title}" as executed externally?`)) return;
    try {
      await apiRequest(`/migrations/${m.id}/mark-executed`, { method: 'POST' });
      setNotice(`Marked "${m.title}" as EXECUTED_EXTERNALLY.`);
      await loadData();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to update status.');
    }
  }

  return (
    <div className="mx-auto max-w-7xl space-y-5 p-6">
      <div>
        <h1 className="text-lg font-semibold tracking-tight">Migration History &amp; Audit Log</h1>
        <p className="text-xs text-zinc-500">
          Search past migrations, diff immutable revisions, and review append-only security events.
        </p>
      </div>

      <div className="flex gap-1 border-b border-zinc-200 dark:border-zinc-800">
        <button
          type="button"
          onClick={() => setTab('migrations')}
          className={`border-b-2 px-3 py-2 text-xs font-medium ${
            tab === 'migrations'
              ? 'border-zinc-900 dark:border-white text-zinc-900 dark:text-white'
              : 'border-transparent text-zinc-500'
          }`}
        >
          Migrations
        </button>
        <button
          type="button"
          onClick={() => setTab('audit')}
          className={`border-b-2 px-3 py-2 text-xs font-medium ${
            tab === 'audit'
              ? 'border-zinc-900 dark:border-white text-zinc-900 dark:text-white'
              : 'border-transparent text-zinc-500'
          }`}
        >
          Audit Log
        </button>
      </div>

      {error && <Banner message={error} />}
      {notice && <Banner tone="success" message={notice} />}

      {tab === 'migrations' ? (
        <>
          <div className="flex flex-wrap items-center gap-2">
            <div className="relative flex-1 min-w-[200px] max-w-xs">
              <Search className="pointer-events-none absolute left-2.5 top-2 h-3.5 w-3.5 text-zinc-400" />
              <input
                value={q}
                onChange={(e) => setQ(e.target.value)}
                placeholder="Search title..."
                className="w-full rounded-md border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900 pl-8 pr-3 py-1.5 text-xs outline-none focus:border-indigo-500"
              />
            </div>
            <select
              value={statusFilter}
              onChange={(e) => setStatusFilter(e.target.value)}
              className="rounded-md border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900 px-2.5 py-1.5 text-xs outline-none"
            >
              <option value="">All statuses</option>
              {[
                'DRAFT',
                'QUEUED',
                'ANALYZING',
                'ANALYZED',
                'ANALYSIS_FAILED',
                'PENDING_APPROVAL',
                'CHANGES_REQUESTED',
                'APPROVED',
                'REJECTED',
                'EXECUTED_EXTERNALLY',
              ].map((s) => (
                <option key={s} value={s}>
                  {s.replace(/_/g, ' ')}
                </option>
              ))}
            </select>
            <select
              value={severityFilter}
              onChange={(e) => setSeverityFilter(e.target.value)}
              className="rounded-md border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900 px-2.5 py-1.5 text-xs outline-none"
            >
              <option value="">All severities</option>
              {['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'].map((s) => (
                <option key={s} value={s}>
                  {s}
                </option>
              ))}
            </select>
          </div>

          {loading ? (
            <Spinner />
          ) : migrations.length === 0 ? (
            <EmptyState
              title="No migrations match"
              description="Adjust filters or create a new migration in the SQL Workbench."
            />
          ) : (
            <div className="overflow-x-auto rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950 text-[10px] uppercase tracking-wider text-zinc-500">
                  <tr>
                    <th className="px-4 py-2.5">Migration</th>
                    <th className="px-4 py-2.5">Target DB</th>
                    <th className="px-4 py-2.5">Risk</th>
                    <th className="px-4 py-2.5">Status</th>
                    <th className="px-4 py-2.5">Updated</th>
                    <th className="px-4 py-2.5 text-right">Actions</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-zinc-200 dark:divide-zinc-800">
                  {migrations.map((m) => (
                    <tr key={m.id} className="hover:bg-zinc-50 dark:hover:bg-zinc-800/40">
                      <td className="px-4 py-2.5">
                        <Link
                          to={m.latestJobId ? `/analysis/${m.latestJobId}` : `/workbench/${m.id}`}
                          className="font-medium hover:underline"
                        >
                          {m.title}
                        </Link>
                        <p className="font-mono text-[10px] text-zinc-500">
                          rev #{m.latestRevisionNumber ?? 1} · {m.createdByEmail}
                        </p>
                      </td>
                      <td className="px-4 py-2.5 text-zinc-500">
                        {m.connectionName ? `${m.connectionName} (${m.environment})` : 'Standalone'}
                      </td>
                      <td className="px-4 py-2.5">
                        <RiskBadge severity={m.severity} score={m.riskScore} />
                      </td>
                      <td className="px-4 py-2.5">
                        <StatusPill status={m.status} />
                      </td>
                      <td className="px-4 py-2.5 text-zinc-500">{formatRelativeTime(m.updatedAt)}</td>
                      <td className="px-4 py-2.5 text-right whitespace-nowrap">
                        <button
                          type="button"
                          onClick={() => openHistory(m)}
                          className="inline-flex items-center gap-1 rounded border border-zinc-200 dark:border-zinc-700 px-2 py-1 text-[11px] hover:bg-zinc-100 dark:hover:bg-zinc-800 mr-1.5"
                        >
                          <GitCompare className="h-3 w-3" /> Compare
                        </button>
                        {m.status === 'APPROVED' && (
                          <button
                            type="button"
                            onClick={() => markExecuted(m)}
                            className="inline-flex items-center gap-1 rounded border border-emerald-500/30 bg-emerald-500/10 px-2 py-1 text-[11px] text-emerald-700 dark:text-emerald-400"
                          >
                            <CheckCircle2 className="h-3 w-3" /> Mark Executed
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      ) : (
        <>
          <div className="flex items-center gap-2">
            <input
              value={auditActionFilter}
              onChange={(e) => setAuditActionFilter(e.target.value)}
              placeholder="Filter exact action (e.g. APPROVAL_APPROVED, CONNECTION_CREATED)..."
              className="w-full max-w-md rounded-md border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900 px-3 py-1.5 font-mono text-xs outline-none focus:border-indigo-500"
            />
          </div>

          {loading ? (
            <Spinner />
          ) : auditLogs.length === 0 ? (
            <EmptyState
              title="No audit events"
              description="Actions such as connection changes, analyses, approvals, and exports appear here."
            />
          ) : (
            <div className="overflow-x-auto rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60">
              <table className="w-full text-left text-xs">
                <thead className="border-b border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950 text-[10px] uppercase tracking-wider text-zinc-500">
                  <tr>
                    <th className="px-4 py-2.5">Action</th>
                    <th className="px-4 py-2.5">Actor</th>
                    <th className="px-4 py-2.5">Entity</th>
                    <th className="px-4 py-2.5">Metadata</th>
                    <th className="px-4 py-2.5">When</th>
                  </tr>
                </thead>
                <tbody className="divide-y divide-zinc-200 dark:divide-zinc-800 font-mono text-[11px]">
                  {auditLogs.map((a) => (
                    <tr key={a.id} className="align-top">
                      <td className="px-4 py-2.5 font-semibold">{a.action}</td>
                      <td className="px-4 py-2.5 text-zinc-500">
                        {a.actorEmail}
                        <span className="ml-1 text-[10px]">({a.actorRole})</span>
                      </td>
                      <td className="px-4 py-2.5 text-zinc-500">{a.entityType}</td>
                      <td className="px-4 py-2.5 max-w-xs">
                        <pre className="whitespace-pre-wrap break-all text-[10px] text-zinc-500">
                          {JSON.stringify(a.metadata)}
                        </pre>
                      </td>
                      <td className="px-4 py-2.5 text-zinc-500 whitespace-nowrap">
                        {formatRelativeTime(a.createdAt)}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </>
      )}

      <Modal
        open={compareTarget !== null}
        title={compareTarget ? `Revision History: ${compareTarget.title}` : ''}
        description="Compare any two immutable revisions and inspect approval records."
        onClose={() => setCompareTarget(null)}
        maxWidth="max-w-4xl"
      >
        {revisions.length > 0 && (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center gap-3 text-xs">
              <label className="flex items-center gap-1.5">
                <span className="text-zinc-500">Base:</span>
                <select
                  value={oldRevIdx}
                  onChange={(e) => setOldRevIdx(Number(e.target.value))}
                  className="rounded border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2 py-1 font-mono text-xs"
                >
                  {revisions.map((r, i) => (
                    <option key={r.id} value={i}>
                      rev #{r.revisionNumber} ({r.contentHash.slice(0, 8)})
                    </option>
                  ))}
                </select>
              </label>
              <label className="flex items-center gap-1.5">
                <span className="text-zinc-500">Compare:</span>
                <select
                  value={newRevIdx}
                  onChange={(e) => setNewRevIdx(Number(e.target.value))}
                  className="rounded border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2 py-1 font-mono text-xs"
                >
                  {revisions.map((r, i) => (
                    <option key={r.id} value={i}>
                      rev #{r.revisionNumber} ({r.contentHash.slice(0, 8)})
                    </option>
                  ))}
                </select>
              </label>
            </div>

            <SqlDiffViewer
              oldSql={revisions[oldRevIdx]?.sqlContent ?? ''}
              newSql={revisions[newRevIdx]?.sqlContent ?? ''}
              oldLabel={`rev #${revisions[oldRevIdx]?.revisionNumber ?? '?'}`}
              newLabel={`rev #${revisions[newRevIdx]?.revisionNumber ?? '?'}`}
            />

            {approvals.length > 0 && (
              <div className="rounded border border-zinc-200 dark:border-zinc-800 p-3">
                <h4 className="text-xs font-semibold mb-2">Approval History</h4>
                <div className="space-y-1.5 text-xs">
                  {approvals.map((app) => (
                    <div key={app.id} className="flex flex-wrap items-center justify-between gap-2 border-t border-zinc-200 dark:border-zinc-800 pt-1.5 first:border-0 first:pt-0">
                      <div>
                        <StatusPill status={app.decision} />
                        <span className="ml-2 text-zinc-600 dark:text-zinc-400">
                          {app.reviewerEmail}
                          {app.overrideCritical ? ' (CRITICAL OVERRIDE)' : ''}
                        </span>
                        {app.comment && <p className="mt-0.5 text-[11px] text-zinc-500">{app.comment}</p>}
                      </div>
                      <span className="font-mono text-[10px] text-zinc-500">
                        {app.approvedContentHash.slice(0, 10)} · {formatRelativeTime(app.createdAt)}
                      </span>
                    </div>
                  ))}
                </div>
              </div>
            )}
          </div>
        )}
      </Modal>
    </div>
  );
}
