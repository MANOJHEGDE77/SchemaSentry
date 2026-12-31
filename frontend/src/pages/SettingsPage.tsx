import { useCallback, useEffect, useState } from 'react';
import { Bot, Shield, UserPlus } from 'lucide-react';
import { apiRequest } from '../lib/api';
import { useApp } from '../lib/context';
import type { DashboardData, MemberDto, OrgRole } from '../types/api';
import { Banner, EmptyState } from '../components/Ui';

export function SettingsPage() {
  const { activeProject, refreshProjects } = useApp();
  const [name, setName] = useState('');
  const [description, setDescription] = useState('');
  const [members, setMembers] = useState<MemberDto[]>([]);
  const [policy, setPolicy] = useState<DashboardData['policy'] | null>(null);
  const [aiStatus, setAiStatus] = useState<Record<string, string> | null>(null);

  const [inviteEmail, setInviteEmail] = useState('');
  const [inviteRole, setInviteRole] = useState<OrgRole>('DEVELOPER');
  const [saving, setSaving] = useState(false);
  const [notice, setNotice] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);

  const load = useCallback(async () => {
    if (!activeProject) return;
    setName(activeProject.name);
    setDescription(activeProject.description || '');
    try {
      const [mList, dash, ai] = await Promise.all([
        apiRequest<MemberDto[]>(`/organizations/${activeProject.organizationId}/members`),
        apiRequest<DashboardData>(`/projects/${activeProject.id}/dashboard`),
        apiRequest<Record<string, string>>('/system/ai-status'),
      ]);
      setMembers(mList);
      setPolicy(dash.policy);
      setAiStatus(ai);
    } catch {
      // Non-fatal sub-panel load
    }
  }, [activeProject]);

  useEffect(() => {
    void load();
  }, [load]);

  if (!activeProject) {
    return (
      <div className="mx-auto max-w-4xl p-8">
        <EmptyState title="No active project" description="Select or create a project first." />
      </div>
    );
  }

  const canAdmin = activeProject.userRole === 'ADMIN' || activeProject.userRole === 'OWNER';

  async function saveProject(e: React.FormEvent) {
    e.preventDefault();
    if (!activeProject) return;
    setSaving(true);
    setError(null);
    setNotice(null);
    try {
      await apiRequest(`/projects/${activeProject.id}`, {
        method: 'PATCH',
        body: { name: name.trim(), description: description.trim() },
      });
      await refreshProjects();
      setNotice('Project updated.');
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to update project.');
    } finally {
      setSaving(false);
    }
  }

  async function handleAddMember(e: React.FormEvent) {
    e.preventDefault();
    if (!activeProject) return;
    setError(null);
    setNotice(null);
    try {
      await apiRequest(`/organizations/${activeProject.organizationId}/members`, {
        method: 'POST',
        body: { email: inviteEmail.trim(), role: inviteRole },
      });
      setInviteEmail('');
      setNotice('Member role updated.');
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to add member.');
    }
  }

  return (
    <div className="mx-auto max-w-4xl space-y-6 p-6">
      <div>
        <h1 className="text-lg font-semibold tracking-tight">Project Settings</h1>
        <p className="text-xs text-zinc-500">Manage project metadata, organization members, and inspect active server policy.</p>
      </div>

      {error && <Banner message={error} />}
      {notice && <Banner tone="success" message={notice} />}

      {/* Project details */}
      <form
        onSubmit={saveProject}
        className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-5 space-y-3"
      >
        <h2 className="text-xs font-semibold">General</h2>
        <div>
          <label className="block text-xs font-medium text-zinc-600 dark:text-zinc-400">Name</label>
          <input
            disabled={!canAdmin}
            required
            value={name}
            onChange={(e) => setName(e.target.value)}
            className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-3 py-1.5 text-sm outline-none disabled:opacity-60"
          />
        </div>
        <div>
          <label className="block text-xs font-medium text-zinc-600 dark:text-zinc-400">Description</label>
          <textarea
            disabled={!canAdmin}
            rows={2}
            value={description}
            onChange={(e) => setDescription(e.target.value)}
            className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-3 py-1.5 text-sm outline-none disabled:opacity-60"
          />
        </div>
        {canAdmin && (
          <button
            type="submit"
            disabled={saving}
            className="rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-medium text-white dark:text-zinc-950"
          >
            {saving ? 'Saving...' : 'Save changes'}
          </button>
        )}
      </form>

      {/* Organization members */}
      <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-5 space-y-4">
        <h2 className="flex items-center gap-1.5 text-xs font-semibold">
          <UserPlus className="h-3.5 w-3.5" /> Organization Members
        </h2>

        <div className="divide-y divide-zinc-200 dark:divide-zinc-800 text-xs">
          {members.map((m) => (
            <div key={m.id} className="flex items-center justify-between py-2">
              <div>
                <p className="font-medium">{m.fullName}</p>
                <p className="font-mono text-[11px] text-zinc-500">{m.email}</p>
              </div>
              <span className="rounded border border-zinc-200 dark:border-zinc-700 px-2 py-0.5 font-mono text-[10px]">
                {m.role}
              </span>
            </div>
          ))}
        </div>

        {canAdmin && (
          <form onSubmit={handleAddMember} className="flex flex-wrap gap-2 pt-2 border-t border-zinc-200 dark:border-zinc-800">
            <input
              type="email"
              required
              value={inviteEmail}
              onChange={(e) => setInviteEmail(e.target.value)}
              placeholder="registered-user@company.com"
              className="flex-1 min-w-[200px] rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-3 py-1.5 text-xs outline-none"
            />
            <select
              value={inviteRole}
              onChange={(e) => setInviteRole(e.target.value as OrgRole)}
              className="rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 text-xs outline-none"
            >
              <option value="DEVELOPER">DEVELOPER</option>
              <option value="REVIEWER">REVIEWER</option>
              <option value="ADMIN">ADMIN</option>
            </select>
            <button
              type="submit"
              className="rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-medium text-white dark:text-zinc-950"
            >
              Assign Role
            </button>
          </form>
        )}
      </div>

      {/* Policy & AI status (read-only from server env config) */}
      <div className="grid gap-4 md:grid-cols-2">
        <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4 space-y-2 text-xs">
          <h2 className="flex items-center gap-1.5 font-semibold">
            <Shield className="h-3.5 w-3.5" /> Active Risk Thresholds
          </h2>
          <p className="text-[11px] text-zinc-500">Configured via environment variables (no extra policy DB table).</p>
          {policy && (
            <div className="mt-2 space-y-1 font-mono text-[11px]">
              <div className="flex justify-between"><span>MEDIUM ≥</span><span>{policy.mediumThreshold}</span></div>
              <div className="flex justify-between"><span>HIGH ≥</span><span>{policy.highThreshold}</span></div>
              <div className="flex justify-between"><span>CRITICAL ≥</span><span>{policy.criticalThreshold}</span></div>
              <div className="flex justify-between"><span>Max concurrent jobs</span><span>{policy.maxConcurrentJobs}</span></div>
              <div className="flex justify-between"><span>Ruleset version</span><span>{policy.rulesetVersion}</span></div>
            </div>
          )}
        </div>

        <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-4 space-y-2 text-xs">
          <h2 className="flex items-center gap-1.5 font-semibold">
            <Bot className="h-3.5 w-3.5" /> AI Service Health
          </h2>
          <div className="space-y-1 font-mono text-[11px]">
            <div className="flex justify-between">
              <span>Status</span>
              <span className={aiStatus?.status === 'ok' ? 'text-emerald-500' : 'text-rose-500'}>
                {aiStatus?.status || 'unknown'}
              </span>
            </div>
            <div className="flex justify-between">
              <span>Gemini configured</span>
              <span>{aiStatus?.geminiConfigured || '—'}</span>
            </div>
            <div className="flex justify-between">
              <span>Model</span>
              <span>{aiStatus?.geminiModel || '—'}</span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
