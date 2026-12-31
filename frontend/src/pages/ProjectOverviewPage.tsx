import { Link } from 'react-router-dom';
import { ArrowUpRight, CheckSquare, Database, FileCode2, History, Settings } from 'lucide-react';
import { useApp } from '../lib/context';
import { formatRelativeTime } from '../lib/api';
import { EmptyState } from '../components/Ui';

export function ProjectOverviewPage() {
  const { projects, activeProject, setActiveProjectId } = useApp();

  if (projects.length === 0) {
    return (
      <div className="mx-auto max-w-4xl p-8">
        <EmptyState
          title="No projects yet"
          description="Use the sidebar New button to create your first project."
        />
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-6xl space-y-6 p-6">
      <div>
        <h1 className="text-lg font-semibold tracking-tight">Projects</h1>
        <p className="text-xs text-zinc-500">Select an active workspace or jump straight to migrations and database schemas.</p>
      </div>

      <div className="grid gap-3 md:grid-cols-2 lg:grid-cols-3">
        {projects.map((p) => {
          const isSelected = activeProject?.id === p.id;
          return (
            <button
              key={p.id}
              type="button"
              onClick={() => setActiveProjectId(p.id)}
              className={`rounded-lg border p-4 text-left transition-colors ${
                isSelected
                  ? 'border-indigo-500/60 bg-indigo-500/5'
                  : 'border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 hover:border-zinc-300 dark:hover:border-zinc-700'
              }`}
            >
              <div className="flex items-start justify-between gap-2">
                <h2 className="text-sm font-semibold text-zinc-900 dark:text-zinc-100">{p.name}</h2>
                <span className="rounded border border-zinc-200 dark:border-zinc-700 px-1.5 py-0.5 font-mono text-[10px] text-zinc-500">
                  {p.userRole}
                </span>
              </div>
              <p className="mt-1 line-clamp-2 text-xs text-zinc-500">
                {p.description || 'No description provided.'}
              </p>
              <div className="mt-4 flex items-center justify-between font-mono text-[11px] text-zinc-500">
                <span>{p.migrationCount} migrations</span>
                <span>{p.connectionCount} DBs</span>
                <span>{formatRelativeTime(p.updatedAt)}</span>
              </div>
            </button>
          );
        })}
      </div>

      {activeProject && (
        <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-5">
          <h2 className="text-xs font-semibold uppercase tracking-wider text-zinc-500">
            Quick Actions — {activeProject.name}
          </h2>
          <div className="mt-3 grid gap-2 sm:grid-cols-2 lg:grid-cols-5">
            {[
              { to: '/workbench', label: 'SQL Workbench', icon: FileCode2 },
              { to: '/connections', label: 'Database Connections', icon: Database },
              { to: '/approvals', label: 'Approvals Queue', icon: CheckSquare },
              { to: '/history', label: 'Migration History', icon: History },
              { to: '/settings', label: 'Project Settings', icon: Settings },
            ].map(({ to, label, icon: Icon }) => (
              <Link
                key={to}
                to={to}
                className="flex items-center justify-between rounded-md border border-zinc-200 dark:border-zinc-800 px-3 py-2.5 text-xs font-medium hover:bg-zinc-50 dark:hover:bg-zinc-800/60"
              >
                <span className="flex items-center gap-2">
                  <Icon className="h-3.5 w-3.5 text-zinc-500" />
                  {label}
                </span>
                <ArrowUpRight className="h-3.5 w-3.5 text-zinc-400" />
              </Link>
            ))}
          </div>
        </div>
      )}
    </div>
  );
}
