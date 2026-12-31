import { useState, type ReactNode } from 'react';
import { Link, NavLink, useNavigate } from 'react-router-dom';
import {
  CheckSquare,
  Database,
  FileCode2,
  FolderKanban,
  History,
  LayoutDashboard,
  LogOut,
  Menu,
  Moon,
  Plus,
  Settings,
  ShieldCheck,
  Sun,
  X,
} from 'lucide-react';
import { apiRequest } from '../lib/api';
import { useApp } from '../lib/context';
import { Banner, Modal } from './Ui';

const NAV_ITEMS = [
  { to: '/', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/projects', label: 'Project Overview', icon: FolderKanban },
  { to: '/workbench', label: 'SQL Workbench', icon: FileCode2 },
  { to: '/connections', label: 'Connections', icon: Database },
  { to: '/approvals', label: 'Approvals', icon: CheckSquare },
  { to: '/history', label: 'History & Audit', icon: History },
  { to: '/settings', label: 'Project Settings', icon: Settings },
];

export function AppShell({ children }: { children: ReactNode }) {
  const { user, projects, activeProject, setActiveProjectId, refreshProjects, logout, theme, toggleTheme } = useApp();
  const [mobileOpen, setMobileOpen] = useState(false);
  const [createOpen, setCreateOpen] = useState(false);
  const [newProjName, setNewProjName] = useState('');
  const [newProjDesc, setNewProjDesc] = useState('');
  const [projErr, setProjErr] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const navigate = useNavigate();

  const defaultOrgId = activeProject?.organizationId ?? user?.organizations[0]?.organizationId;

  async function handleCreateProject(e: React.FormEvent) {
    e.preventDefault();
    if (!defaultOrgId || !newProjName.trim()) return;
    setSaving(true);
    setProjErr(null);
    try {
      const created = await apiRequest<{ id: string }>('/projects', {
        method: 'POST',
        body: { organizationId: defaultOrgId, name: newProjName.trim(), description: newProjDesc.trim() || null },
      });
      await refreshProjects();
      setActiveProjectId(created.id);
      setNewProjName('');
      setNewProjDesc('');
      setCreateOpen(false);
      navigate('/projects');
    } catch (err) {
      setProjErr(err instanceof Error ? err.message : 'Failed to create project');
    } finally {
      setSaving(false);
    }
  }

  const sidebarContent = (
    <div className="flex h-full flex-col">
      <div className="flex h-14 items-center justify-between border-b border-zinc-200 dark:border-zinc-800 px-4">
        <Link to="/" className="flex items-center gap-2.5 text-sm font-semibold tracking-tight text-zinc-900 dark:text-zinc-100">
          <div className="flex h-7 w-7 items-center justify-center rounded-md bg-zinc-900 dark:bg-zinc-100 text-white dark:text-zinc-950">
            <ShieldCheck className="h-4 w-4" />
          </div>
          <span>SchemaSentry</span>
          <span className="rounded bg-indigo-500/10 px-1.5 py-0.5 font-mono text-[10px] font-medium text-indigo-600 dark:text-indigo-400">
            AI
          </span>
        </Link>
        <button
          type="button"
          className="lg:hidden rounded p-1 text-zinc-500 hover:bg-zinc-100 dark:hover:bg-zinc-800"
          onClick={() => setMobileOpen(false)}
          aria-label="Close navigation"
        >
          <X className="h-4 w-4" />
        </button>
      </div>

      {/* Project switcher */}
      <div className="border-b border-zinc-200 dark:border-zinc-800 p-3">
        <div className="flex items-center justify-between px-1 pb-1.5">
          <span className="text-[10px] font-semibold uppercase tracking-wider text-zinc-500">Project</span>
          <button
            type="button"
            onClick={() => setCreateOpen(true)}
            title="Create project"
            className="inline-flex items-center gap-0.5 rounded px-1 py-0.5 text-[10px] font-medium text-zinc-500 hover:bg-zinc-100 dark:hover:bg-zinc-800 hover:text-zinc-900 dark:hover:text-zinc-100"
          >
            <Plus className="h-3 w-3" /> New
          </button>
        </div>
        {projects.length > 0 ? (
          <select
            value={activeProject?.id ?? ''}
            onChange={(e) => setActiveProjectId(e.target.value)}
            className="w-full rounded-md border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-900 px-2.5 py-1.5 text-xs font-medium text-zinc-900 dark:text-zinc-100 outline-none focus:border-indigo-500"
          >
            {projects.map((p) => (
              <option key={p.id} value={p.id}>
                {p.name}
              </option>
            ))}
          </select>
        ) : (
          <button
            type="button"
            onClick={() => setCreateOpen(true)}
            className="w-full rounded-md border border-dashed border-zinc-300 dark:border-zinc-700 py-1.5 text-xs text-zinc-500 hover:border-indigo-500 hover:text-indigo-500"
          >
            + Create first project
          </button>
        )}
      </div>

      {/* Navigation */}
      <nav className="flex-1 space-y-0.5 overflow-y-auto p-2.5">
        {NAV_ITEMS.map(({ to, label, icon: Icon, end }) => (
          <NavLink
            key={to}
            to={to}
            end={end}
            onClick={() => setMobileOpen(false)}
            className={({ isActive }) =>
              `flex items-center gap-2.5 rounded-md px-2.5 py-1.5 text-xs font-medium transition-colors ${
                isActive
                  ? 'bg-zinc-200/70 dark:bg-zinc-800 text-zinc-950 dark:text-white'
                  : 'text-zinc-600 dark:text-zinc-400 hover:bg-zinc-100 dark:hover:bg-zinc-900 hover:text-zinc-900 dark:hover:text-zinc-100'
              }`
            }
          >
            <Icon className="h-4 w-4 shrink-0" />
            <span>{label}</span>
          </NavLink>
        ))}
      </nav>

      {/* Footer user + theme */}
      <div className="border-t border-zinc-200 dark:border-zinc-800 p-3">
        <div className="flex items-center justify-between gap-2">
          <div className="min-w-0">
            <p className="truncate text-xs font-medium text-zinc-900 dark:text-zinc-100">{user?.fullName}</p>
            <p className="truncate font-mono text-[10px] text-zinc-500">{user?.email}</p>
          </div>
          <div className="flex items-center gap-1 shrink-0">
            <button
              type="button"
              onClick={toggleTheme}
              title={`Switch to ${theme === 'dark' ? 'light' : 'dark'} theme`}
              className="rounded-md p-1.5 text-zinc-500 hover:bg-zinc-100 dark:hover:bg-zinc-800 hover:text-zinc-900 dark:hover:text-zinc-100"
            >
              {theme === 'dark' ? <Sun className="h-3.5 w-3.5" /> : <Moon className="h-3.5 w-3.5" />}
            </button>
            <button
              type="button"
              onClick={async () => {
                await logout();
                navigate('/login');
              }}
              title="Sign out"
              className="rounded-md p-1.5 text-zinc-500 hover:bg-zinc-100 dark:hover:bg-zinc-800 hover:text-rose-500"
            >
              <LogOut className="h-3.5 w-3.5" />
            </button>
          </div>
        </div>
      </div>
    </div>
  );

  return (
    <div className="flex h-screen overflow-hidden bg-zinc-50 dark:bg-zinc-950 text-zinc-900 dark:text-zinc-100">
      {/* Desktop sidebar */}
      <aside className="hidden lg:flex w-60 shrink-0 flex-col border-r border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-950">
        {sidebarContent}
      </aside>

      {/* Mobile overlay */}
      {mobileOpen && (
        <div className="fixed inset-0 z-40 flex lg:hidden">
          <div className="fixed inset-0 bg-black/60" onClick={() => setMobileOpen(false)} />
          <aside className="relative z-50 flex w-64 flex-col bg-white dark:bg-zinc-950 border-r border-zinc-200 dark:border-zinc-800">
            {sidebarContent}
          </aside>
        </div>
      )}

      {/* Main content */}
      <div className="flex min-w-0 flex-1 flex-col overflow-hidden">
        <header className="flex h-12 shrink-0 items-center justify-between border-b border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-950 px-4 lg:hidden">
          <button
            type="button"
            onClick={() => setMobileOpen(true)}
            className="rounded p-1.5 text-zinc-600 dark:text-zinc-400 hover:bg-zinc-100 dark:hover:bg-zinc-800"
            aria-label="Open navigation"
          >
            <Menu className="h-4 w-4" />
          </button>
          <span className="text-xs font-semibold">SchemaSentry AI</span>
          <button
            type="button"
            onClick={toggleTheme}
            className="rounded p-1.5 text-zinc-500"
            aria-label="Toggle theme"
          >
            {theme === 'dark' ? <Sun className="h-4 w-4" /> : <Moon className="h-4 w-4" />}
          </button>
        </header>
        <main className="flex-1 overflow-y-auto">{children}</main>
      </div>

      <Modal
        open={createOpen}
        title="Create project"
        description="Group database connections, migrations, and audit history for a service or database."
        onClose={() => setCreateOpen(false)}
      >
        <form onSubmit={handleCreateProject} className="space-y-3.5">
          {projErr && <Banner message={projErr} />}
          <div>
            <label className="block text-xs font-medium text-zinc-700 dark:text-zinc-300">Project name</label>
            <input
              required
              minLength={2}
              value={newProjName}
              onChange={(e) => setNewProjName(e.target.value)}
              placeholder="Billing PostgreSQL"
              className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-3 py-1.5 text-sm outline-none focus:border-indigo-500"
            />
          </div>
          <div>
            <label className="block text-xs font-medium text-zinc-700 dark:text-zinc-300">Description (optional)</label>
            <textarea
              rows={2}
              value={newProjDesc}
              onChange={(e) => setNewProjDesc(e.target.value)}
              placeholder="Production checkout & invoicing schema"
              className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-3 py-1.5 text-sm outline-none focus:border-indigo-500"
            />
          </div>
          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => setCreateOpen(false)}
              className="rounded-md border border-zinc-300 dark:border-zinc-700 px-3 py-1.5 text-xs font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={saving}
              className="rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-medium text-white dark:text-zinc-950 hover:opacity-90 disabled:opacity-50"
            >
              {saving ? 'Creating...' : 'Create project'}
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
