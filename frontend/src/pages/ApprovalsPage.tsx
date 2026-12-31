import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { CheckCircle2, CheckSquare, ShieldAlert } from 'lucide-react';
import { apiRequest, formatRelativeTime } from '../lib/api';
import type { PendingApprovalItem } from '../types/api';
import { Banner, EmptyState, Modal, RiskBadge, Spinner } from '../components/Ui';

export function ApprovalsPage() {
  const [items, setItems] = useState<PendingApprovalItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  const [target, setTarget] = useState<PendingApprovalItem | null>(null);
  const [decision, setDecision] = useState<'APPROVED' | 'REJECTED' | 'CHANGES_REQUESTED'>('APPROVED');
  const [comment, setComment] = useState('');
  const [overrideCritical, setOverrideCritical] = useState(false);
  const [submitting, setSubmitting] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      const list = await apiRequest<PendingApprovalItem[]>('/approvals/pending');
      setItems(list);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load approval queue.');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    void load();
  }, [load]);

  async function handleSubmitDecision(e: React.FormEvent) {
    e.preventDefault();
    if (!target) return;
    setSubmitting(true);
    setError(null);
    try {
      await apiRequest(`/migrations/${target.migrationId}/approvals`, {
        method: 'POST',
        body: {
          revisionId: target.revisionId,
          contentHash: target.contentHash,
          decision,
          comment: comment.trim() || null,
          overrideCritical,
        },
      });
      setNotice(`Recorded ${decision} for "${target.title}" (bound to checksum ${target.contentHash.slice(0, 12)}…).`);
      setTarget(null);
      setComment('');
      setOverrideCritical(false);
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to submit approval decision.');
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <div className="mx-auto max-w-6xl space-y-5 p-6">
      <div>
        <h1 className="text-lg font-semibold tracking-tight">Approvals Queue</h1>
        <p className="text-xs text-zinc-500">
          Every decision is cryptographically bound to the exact analyzed SQL SHA-256 checksum. Editing SQL resets approval.
        </p>
      </div>

      {error && <Banner message={error} />}
      {notice && <Banner tone="success" message={notice} />}
      {loading && <Spinner label="Loading pending approvals..." />}

      {!loading && items.length === 0 ? (
        <EmptyState
          icon={<CheckSquare className="h-8 w-8" />}
          title="Queue is clear"
          description="No migrations are currently awaiting review across your projects."
        />
      ) : (
        <div className="overflow-x-auto rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60">
          <table className="w-full text-left text-xs">
            <thead className="border-b border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950 text-[10px] uppercase tracking-wider text-zinc-500">
              <tr>
                <th className="px-4 py-2.5">Migration</th>
                <th className="px-4 py-2.5">Project</th>
                <th className="px-4 py-2.5">Risk</th>
                <th className="px-4 py-2.5">Checksum</th>
                <th className="px-4 py-2.5">Submitted</th>
                <th className="px-4 py-2.5 text-right">Action</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-zinc-200 dark:divide-zinc-800">
              {items.map((item) => (
                <tr key={item.migrationId} className="hover:bg-zinc-50 dark:hover:bg-zinc-800/40">
                  <td className="px-4 py-3">
                    <Link
                      to={item.latestJobId ? `/analysis/${item.latestJobId}` : `/workbench/${item.migrationId}`}
                      className="font-medium text-zinc-900 dark:text-zinc-100 hover:underline"
                    >
                      {item.title}
                    </Link>
                    <p className="font-mono text-[10px] text-zinc-500">rev #{item.revisionNumber}</p>
                  </td>
                  <td className="px-4 py-3 text-zinc-500">{item.projectName}</td>
                  <td className="px-4 py-3">
                    <RiskBadge severity={item.severity} score={item.riskScore} />
                  </td>
                  <td className="px-4 py-3 font-mono text-[11px] text-zinc-500">
                    {item.contentHash.slice(0, 12)}…
                  </td>
                  <td className="px-4 py-3 text-zinc-500">{formatRelativeTime(item.updatedAt)}</td>
                  <td className="px-4 py-3 text-right">
                    <button
                      type="button"
                      onClick={() => {
                        setTarget(item);
                        setDecision('APPROVED');
                        setComment('');
                        setOverrideCritical(false);
                      }}
                      className="inline-flex items-center gap-1 rounded-md bg-zinc-900 dark:bg-zinc-100 px-2.5 py-1 text-[11px] font-medium text-white dark:text-zinc-950 hover:opacity-90"
                    >
                      <CheckCircle2 className="h-3 w-3" /> Review
                    </button>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      <Modal
        open={target !== null}
        title={target ? `Review: ${target.title}` : ''}
        description={target ? `Revision #${target.revisionNumber} · SHA-256 ${target.contentHash.slice(0, 16)}…` : ''}
        onClose={() => setTarget(null)}
      >
        {target && (
          <form onSubmit={handleSubmitDecision} className="space-y-3.5">
            {target.severity === 'CRITICAL' && (
              <Banner
                tone="error"
                title="CRITICAL risk migration"
                message="Approving requires an ADMIN or OWNER role with explicit override checked and a written justification."
              />
            )}

            <div>
              <label className="block text-xs font-medium">Decision</label>
              <select
                value={decision}
                onChange={(e) => setDecision(e.target.value as typeof decision)}
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-3 py-1.5 text-xs outline-none focus:border-indigo-500"
              >
                <option value="APPROVED">Approve</option>
                <option value="CHANGES_REQUESTED">Request Changes</option>
                <option value="REJECTED">Reject</option>
              </select>
            </div>

            {target.severity === 'CRITICAL' && decision === 'APPROVED' && (
              <label className="flex items-start gap-2 rounded border border-rose-500/30 bg-rose-500/5 p-2.5 text-xs">
                <input
                  type="checkbox"
                  checked={overrideCritical}
                  onChange={(e) => setOverrideCritical(e.target.checked)}
                  className="mt-0.5"
                />
                <span className="flex items-center gap-1.5 text-rose-700 dark:text-rose-300">
                  <ShieldAlert className="h-3.5 w-3.5 shrink-0" />
                  Explicitly override CRITICAL risk gate (Admin/Owner only)
                </span>
              </label>
            )}

            <div>
              <label className="block text-xs font-medium">
                Reviewer comment {target.severity === 'CRITICAL' && decision === 'APPROVED' ? '(required)' : '(optional)'}
              </label>
              <textarea
                rows={3}
                required={target.severity === 'CRITICAL' && decision === 'APPROVED'}
                value={comment}
                onChange={(e) => setComment(e.target.value)}
                placeholder="Document maintenance window, backup verification, or required changes..."
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-3 py-2 text-xs outline-none focus:border-indigo-500"
              />
            </div>

            <div className="flex justify-end gap-2 pt-2">
              <button
                type="button"
                onClick={() => setTarget(null)}
                className="rounded-md border border-zinc-300 dark:border-zinc-700 px-3 py-1.5 text-xs font-medium"
              >
                Cancel
              </button>
              <button
                type="submit"
                disabled={submitting}
                className="rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-semibold text-white dark:text-zinc-950 disabled:opacity-50"
              >
                {submitting ? 'Recording...' : `Submit ${decision.replace(/_/g, ' ')}`}
              </button>
            </div>
          </form>
        )}
      </Modal>
    </div>
  );
}
