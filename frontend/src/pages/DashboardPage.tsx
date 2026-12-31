import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { ArrowRight, CheckSquare, FileCode2, FolderPlus, ShieldAlert } from 'lucide-react';
import { apiRequest, formatRelativeTime } from '../lib/api';
import { useApp } from '../lib/context';
import type { DashboardData, Severity } from '../types/api';
import { Banner, EmptyState, RiskBadge, Spinner, StatusPill, severityBarColor } from '../components/Ui';

export function DashboardPage() {
  const { activeProject } = useApp();
  const [data, setData] = useState<DashboardData | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!activeProject) {
      setData(null);
      return;
    }
    let cancelled = false;
    setLoading(true);
    setError(null);
    apiRequest<DashboardData>(`/projects/${activeProject.id}/dashboard`)
      .then((res) => {
        if (!cancelled) setData(res);
      })
      .catch((err) => {
        if (!cancelled) setError(err instanceof Error ? err.message : 'Failed to load dashboard.');
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [activeProject?.id]);

  if (!activeProject) {
    return (
      <div className="mx-auto max-w-4xl p-8">
        <EmptyState
          icon={<FolderPlus className="h-8 w-8" />}
          title="No project yet"
          description="Create your first project from the sidebar to connect PostgreSQL databases and analyze SQL migrations."
        />
      </div>
    );
  }

  const severities: Severity[] = ['LOW', 'MEDIUM', 'HIGH', 'CRITICAL'];
  const totalDist = data ? severities.reduce((sum, s) => sum + (data.riskDistribution[s] || 0), 0) : 0;

  return (
    <div className="mx-auto max-w-7xl space-y-6 p-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-lg font-semibold tracking-tight">{activeProject.name}</h1>
          <p className="text-xs text-zinc-500">Live migration safety telemetry from PostgreSQL</p>
        </div>
        <div className="flex items-center gap-2">
          <Link
            to="/connections"
            className="rounded-md border border-zinc-200 dark:border-zinc-800 px-3 py-1.5 text-xs font-medium hover:bg-zinc-100 dark:hover:bg-zinc-900"
          >
            Connections
          </Link>
          <Link
            to="/workbench"
            className="inline-flex items-center gap-1.5 rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-medium text-white dark:text-zinc-950 hover:opacity-90"
          >
            <FileCode2 className="h-3.5 w-3.5" /> New Analysis
          </Link>
        </div>
      </div>

      {error && <Banner message={error} />}
      {loading && !data && <Spinner label="Loading dashboard metrics..." />}

      {data && (
        <>
          {/* KPI Strip */}
          <div className="grid grid-cols-2 gap-3 lg:grid-cols-4">
            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
              <p className="text-[11px] font-medium text-zinc-500">Migrations Analyzed</p>
              <p className="mt-1.5 font-mono text-2xl font-semibold tracking-tight">{data.totalAnalyzed}</p>
              <p className="mt-0.5 text-[11px] text-zinc-500">{data.totalMigrations} total in project</p>
            </div>
            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
              <p className="text-[11px] font-medium text-zinc-500">High / Critical Risk</p>
              <p className="mt-1.5 font-mono text-2xl font-semibold tracking-tight text-rose-500">
                {data.highRiskCount}
              </p>
              <p className="mt-0.5 text-[11px] text-zinc-500">
                Score ≥ {data.policy.highThreshold} threshold
              </p>
            </div>
            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
              <p className="text-[11px] font-medium text-zinc-500">Pending Approvals</p>
              <p className="mt-1.5 font-mono text-2xl font-semibold tracking-tight text-amber-500">
                {data.pendingApprovals}
              </p>
              <p className="mt-0.5 text-[11px] text-zinc-500">Awaiting human review</p>
            </div>
            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
              <p className="text-[11px] font-medium text-zinc-500">Average Risk Score</p>
              <p className="mt-1.5 font-mono text-2xl font-semibold tracking-tight">{data.averageRiskScore}</p>
              <p className="mt-0.5 text-[11px] text-zinc-500">Ruleset v{data.policy.rulesetVersion}</p>
            </div>
          </div>

          {/* Risk Distribution */}
          <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4">
            <div className="flex items-center justify-between">
              <h2 className="text-xs font-semibold">Risk Distribution</h2>
              <span className="font-mono text-[11px] text-zinc-500">{totalDist} scored</span>
            </div>
            <div className="mt-3 flex h-2.5 w-full overflow-hidden rounded-full bg-zinc-200 dark:bg-zinc-800">
              {totalDist > 0 &&
                severities.map((sev) => {
                  const count = data.riskDistribution[sev] || 0;
                  if (count === 0) return null;
                  const pct = (count / totalDist) * 100;
                  return (
                    <div
                      key={sev}
                      className={`${severityBarColor(sev)} transition-all`}
                      style={{ width: `${pct}%` }}
                      title={`${sev}: ${count}`}
                    />
                  );
                })}
            </div>
            <div className="mt-3 grid grid-cols-2 gap-2 sm:grid-cols-4">
              {severities.map((sev) => (
                <div key={sev} className="flex items-center justify-between rounded border border-zinc-200 dark:border-zinc-800 px-2.5 py-1.5 text-[11px]">
                  <span className="flex items-center gap-1.5 text-zinc-600 dark:text-zinc-400">
                    <span className={`h-2 w-2 rounded-full ${severityBarColor(sev)}`} />
                    {sev}
                  </span>
                  <span className="font-mono font-medium">{data.riskDistribution[sev] || 0}</span>
                </div>
              ))}
            </div>
          </div>

          {/* Two columns: Recent Activity & Pending Review */}
          <div className="grid gap-4 lg:grid-cols-3">
            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 lg:col-span-2">
              <div className="flex items-center justify-between border-b border-zinc-200 dark:border-zinc-800 px-4 py-3">
                <h2 className="text-xs font-semibold">Recent Analysis Activity</h2>
                <Link to="/history" className="inline-flex items-center gap-1 text-[11px] text-zinc-500 hover:text-zinc-900 dark:hover:text-zinc-100">
                  View all <ArrowRight className="h-3 w-3" />
                </Link>
              </div>
              {data.recentActivity.length === 0 ? (
                <div className="p-6 text-center text-xs text-zinc-500">
                  No migrations analyzed yet. Open the SQL Workbench to run your first check.
                </div>
              ) : (
                <div className="divide-y divide-zinc-200 dark:divide-zinc-800">
                  {data.recentActivity.map((item) => (
                    <Link
                      key={item.id}
                      to={item.latestJobId ? `/analysis/${item.latestJobId}` : `/workbench/${item.id}`}
                      className="flex flex-wrap items-center justify-between gap-2 px-4 py-2.5 text-xs hover:bg-zinc-50 dark:hover:bg-zinc-800/40"
                    >
                      <div className="min-w-0 flex-1">
                        <p className="truncate font-medium text-zinc-900 dark:text-zinc-100">{item.title}</p>
                        <p className="mt-0.5 text-[11px] text-zinc-500">Updated {formatRelativeTime(item.updatedAt)}</p>
                      </div>
                      <div className="flex items-center gap-2">
                        <RiskBadge severity={item.severity} score={item.riskScore} />
                        <StatusPill status={item.status} />
                      </div>
                    </Link>
                  ))}
                </div>
              )}
            </div>

            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60">
              <div className="flex items-center justify-between border-b border-zinc-200 dark:border-zinc-800 px-4 py-3">
                <h2 className="flex items-center gap-1.5 text-xs font-semibold">
                  <CheckSquare className="h-3.5 w-3.5 text-amber-500" /> Needs Review
                </h2>
                <Link to="/approvals" className="text-[11px] text-zinc-500 hover:text-zinc-900 dark:hover:text-zinc-100">
                  Queue
                </Link>
              </div>
              {data.pendingQueue.length === 0 ? (
                <div className="p-6 text-center text-xs text-zinc-500">No pending approvals.</div>
              ) : (
                <div className="divide-y divide-zinc-200 dark:divide-zinc-800">
                  {data.pendingQueue.map((item) => (
                    <Link
                      key={item.id}
                      to={item.latestJobId ? `/analysis/${item.latestJobId}` : `/approvals`}
                      className="block px-4 py-2.5 text-xs hover:bg-zinc-50 dark:hover:bg-zinc-800/40"
                    >
                      <div className="flex items-center justify-between gap-2">
                        <span className="truncate font-medium">{item.title}</span>
                        <RiskBadge severity={item.severity} score={item.riskScore} />
                      </div>
                      <p className="mt-0.5 flex items-center gap-1 text-[11px] text-zinc-500">
                        {item.severity === 'CRITICAL' && <ShieldAlert className="h-3 w-3 text-rose-500" />}
                        Submitted {formatRelativeTime(item.updatedAt)}
                      </p>
                    </Link>
                  ))}
                </div>
              )}
            </div>
          </div>
        </>
      )}
    </div>
  );
}
