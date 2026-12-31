import { useCallback, useEffect, useState } from 'react';
import {
  CheckCircle2,
  Database,
  Plus,
  RefreshCw,
  ShieldAlert,
  ShieldCheck,
  Table2,
  Trash2,
  XCircle,
} from 'lucide-react';
import { apiRequest, formatBytes, formatRelativeTime } from '../lib/api';
import { useApp } from '../lib/context';
import type { ConnectionTestResult, DatabaseConnection, SchemaSnapshot, SchemaTable } from '../types/api';
import { Banner, EmptyState, Modal, Spinner } from '../components/Ui';
import { SchemaImpactGraph } from '../components/SchemaImpactGraph';

export function ConnectionsPage() {
  const { activeProject, theme } = useApp();
  const [connections, setConnections] = useState<DatabaseConnection[]>([]);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<{ tone: 'success' | 'warn' | 'error'; text: string } | null>(null);
  const [modalOpen, setModalOpen] = useState(false);
  const [busyId, setBusyId] = useState<string | null>(null);

  const [selectedConn, setSelectedConn] = useState<DatabaseConnection | null>(null);
  const [snapshot, setSnapshot] = useState<SchemaSnapshot | null>(null);
  const [schemaView, setSchemaView] = useState<'tables' | 'graph'>('tables');
  const [tableFilter, setTableFilter] = useState('');
  const [selectedTable, setSelectedTable] = useState<SchemaTable | null>(null);

  // Create form state (passwords never persisted or echoed back)
  const [name, setName] = useState('');
  const [environment, setEnvironment] = useState<'DEV' | 'STAGING' | 'PROD'>('DEV');
  const [host, setHost] = useState('localhost');
  const [port, setPort] = useState(5432);
  const [databaseName, setDatabaseName] = useState('sample_target');
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [sslMode, setSslMode] = useState<'disable' | 'prefer' | 'require' | 'verify-ca' | 'verify-full'>('prefer');
  const [saving, setSaving] = useState(false);

  const loadConnections = useCallback(async () => {
    if (!activeProject) return;
    setLoading(true);
    setError(null);
    try {
      const list = await apiRequest<DatabaseConnection[]>(`/projects/${activeProject.id}/connections`);
      setConnections(list);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load connections.');
    } finally {
      setLoading(false);
    }
  }, [activeProject]);

  useEffect(() => {
    void loadConnections();
    setSelectedConn(null);
    setSnapshot(null);
  }, [loadConnections]);

  async function handleCreate(e: React.FormEvent) {
    e.preventDefault();
    if (!activeProject) return;
    setSaving(true);
    setError(null);
    try {
      await apiRequest(`/projects/${activeProject.id}/connections`, {
        method: 'POST',
        body: { name, environment, host, port: Number(port), databaseName, username, password, sslMode },
      });
      setModalOpen(false);
      setName('');
      setUsername('');
      setPassword('');
      setNotice({ tone: 'success', text: 'Connection registered. Password encrypted with AES-256-GCM at rest.' });
      await loadConnections();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to save connection.');
    } finally {
      setSaving(false);
    }
  }

  async function handleTest(conn: DatabaseConnection) {
    if (!activeProject) return;
    setBusyId(conn.id);
    setNotice(null);
    try {
      const res = await apiRequest<ConnectionTestResult>(`/projects/${activeProject.id}/connections/${conn.id}/test`, {
        method: 'POST',
      });
      const warnText = res.warnings.length > 0 ? ` Warnings: ${res.warnings.join(' | ')}` : '';
      setNotice({
        tone: !res.success ? 'error' : res.readOnlyVerified ? 'success' : 'warn',
        text: `${res.message}${res.postgresVersion ? ` (${res.postgresVersion.split(',')[0]})` : ''}${warnText}`,
      });
      await loadConnections();
    } catch (err) {
      setNotice({ tone: 'error', text: err instanceof Error ? err.message : 'Connection test failed.' });
    } finally {
      setBusyId(null);
    }
  }

  async function handleSnapshot(conn: DatabaseConnection) {
    if (!activeProject) return;
    setBusyId(conn.id);
    setNotice(null);
    try {
      const snap = await apiRequest<SchemaSnapshot>(`/projects/${activeProject.id}/connections/${conn.id}/snapshot`, {
        method: 'POST',
      });
      setSelectedConn(conn);
      setSnapshot(snap);
      setSelectedTable(snap.schema.tables[0] ?? null);
      setNotice({ tone: 'success', text: `Captured metadata snapshot: ${snap.tableCount} table(s). No row data read.` });
      await loadConnections();
    } catch (err) {
      setNotice({ tone: 'error', text: err instanceof Error ? err.message : 'Snapshot failed.' });
    } finally {
      setBusyId(null);
    }
  }

  async function openSchema(conn: DatabaseConnection) {
    if (!activeProject) return;
    setSelectedConn(conn);
    setSnapshot(null);
    setSelectedTable(null);
    try {
      const snap = await apiRequest<SchemaSnapshot>(`/projects/${activeProject.id}/connections/${conn.id}/schema`);
      setSnapshot(snap);
      setSelectedTable(snap.schema.tables[0] ?? null);
    } catch {
      setNotice({ tone: 'warn', text: 'No snapshot yet. Click Refresh Schema to inspect tables.' });
    }
  }

  async function handleDelete(conn: DatabaseConnection) {
    if (!activeProject || !window.confirm(`Delete connection "${conn.name}"?`)) return;
    setBusyId(conn.id);
    try {
      await apiRequest(`/projects/${activeProject.id}/connections/${conn.id}`, { method: 'DELETE' });
      if (selectedConn?.id === conn.id) {
        setSelectedConn(null);
        setSnapshot(null);
      }
      await loadConnections();
    } catch (err) {
      setNotice({ tone: 'error', text: err instanceof Error ? err.message : 'Failed to delete connection.' });
    } finally {
      setBusyId(null);
    }
  }

  const canManage = activeProject?.userRole === 'ADMIN' || activeProject?.userRole === 'OWNER';
  const filteredTables = (snapshot?.schema.tables || []).filter((t) =>
    `${t.schema}.${t.name}`.toLowerCase().includes(tableFilter.toLowerCase()),
  );

  return (
    <div className="mx-auto max-w-7xl space-y-5 p-6">
      <div className="flex flex-wrap items-center justify-between gap-3">
        <div>
          <h1 className="text-lg font-semibold tracking-tight">Database Connections</h1>
          <p className="text-xs text-zinc-500">
            Read-only PostgreSQL introspection. Passwords are AES-256-GCM encrypted and never exposed.
          </p>
        </div>
        {canManage && activeProject && (
          <button
            type="button"
            onClick={() => setModalOpen(true)}
            className="inline-flex items-center gap-1.5 rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-medium text-white dark:text-zinc-950 hover:opacity-90"
          >
            <Plus className="h-3.5 w-3.5" /> Add Connection
          </button>
        )}
      </div>

      {error && <Banner message={error} />}
      {notice && <Banner tone={notice.tone} message={notice.text} />}
      {loading && <Spinner label="Loading connections..." />}

      {!loading && connections.length === 0 ? (
        <EmptyState
          icon={<Database className="h-8 w-8" />}
          title="No database connections"
          description="Register a PostgreSQL database (such as the seeded sample_target dev database) to inspect schemas and calculate blast radius."
          action={
            canManage ? (
              <button
                type="button"
                onClick={() => setModalOpen(true)}
                className="rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-medium text-white dark:text-zinc-950"
              >
                Register connection
              </button>
            ) : undefined
          }
        />
      ) : (
        <div className="grid gap-3 md:grid-cols-2">
          {connections.map((conn) => (
            <div
              key={conn.id}
              className={`rounded-lg border p-4 transition-colors ${
                selectedConn?.id === conn.id
                  ? 'border-indigo-500/60 bg-indigo-500/5'
                  : 'border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60'
              }`}
            >
              <div className="flex items-start justify-between gap-2">
                <div className="min-w-0">
                  <div className="flex items-center gap-2">
                    <h2 className="truncate text-sm font-semibold">{conn.name}</h2>
                    <span
                      className={`rounded px-1.5 py-0.5 font-mono text-[10px] font-medium ${
                        conn.environment === 'PROD'
                          ? 'bg-rose-500/10 text-rose-500'
                          : conn.environment === 'STAGING'
                            ? 'bg-amber-500/10 text-amber-500'
                            : 'bg-emerald-500/10 text-emerald-500'
                      }`}
                    >
                      {conn.environment}
                    </span>
                  </div>
                  <p className="mt-1 truncate font-mono text-[11px] text-zinc-500">
                    {conn.username}@{conn.host}:{conn.port}/{conn.databaseName} · ssl={conn.sslMode}
                  </p>
                </div>
                <div className="flex items-center gap-1 text-[11px]">
                  {conn.lastTestStatus === 'OK' ? (
                    <CheckCircle2 className="h-4 w-4 text-emerald-500" />
                  ) : conn.lastTestStatus === 'FAILED' ? (
                    <XCircle className="h-4 w-4 text-rose-500" />
                  ) : null}
                </div>
              </div>

              <div className="mt-3 flex flex-wrap items-center gap-3 text-[11px] text-zinc-500">
                <span className="inline-flex items-center gap-1">
                  {conn.readOnlyVerified ? (
                    <ShieldCheck className="h-3.5 w-3.5 text-emerald-500" />
                  ) : (
                    <ShieldAlert className="h-3.5 w-3.5 text-amber-500" />
                  )}
                  {conn.readOnlyVerified ? 'Read-only verified' : 'Least-privilege unverified'}
                </span>
                <span>
                  {conn.latestTableCount !== null ? `${conn.latestTableCount} tables` : 'No snapshot'}
                </span>
                <span>{conn.latestSnapshotAt ? formatRelativeTime(conn.latestSnapshotAt) : ''}</span>
              </div>

              <div className="mt-4 flex flex-wrap items-center gap-2">
                <button
                  type="button"
                  disabled={busyId === conn.id}
                  onClick={() => handleTest(conn)}
                  className="rounded border border-zinc-200 dark:border-zinc-700 px-2.5 py-1 text-[11px] font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800 disabled:opacity-50"
                >
                  Test
                </button>
                <button
                  type="button"
                  disabled={busyId === conn.id}
                  onClick={() => handleSnapshot(conn)}
                  className="inline-flex items-center gap-1 rounded border border-zinc-200 dark:border-zinc-700 px-2.5 py-1 text-[11px] font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800 disabled:opacity-50"
                >
                  <RefreshCw className={`h-3 w-3 ${busyId === conn.id ? 'animate-spin' : ''}`} />
                  Refresh Schema
                </button>
                <button
                  type="button"
                  onClick={() => openSchema(conn)}
                  className="inline-flex items-center gap-1 rounded border border-zinc-200 dark:border-zinc-700 px-2.5 py-1 text-[11px] font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800"
                >
                  <Table2 className="h-3 w-3" /> Inspect
                </button>
                {canManage && (
                  <button
                    type="button"
                    onClick={() => handleDelete(conn)}
                    className="ml-auto rounded p-1 text-zinc-400 hover:bg-rose-500/10 hover:text-rose-500"
                    title="Delete connection"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                )}
              </div>
            </div>
          ))}
        </div>
      )}

      {/* Schema Explorer */}
      {selectedConn && snapshot && (
        <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-zinc-200 dark:border-zinc-800 px-4 py-3">
            <div>
              <h2 className="text-xs font-semibold">Schema Explorer — {selectedConn.name}</h2>
              <p className="font-mono text-[10px] text-zinc-500">
                {snapshot.tableCount} tables · {snapshot.schema.views.length} views · hash {snapshot.snapshotHash.slice(0, 12)}
              </p>
            </div>
            <div className="flex rounded-md border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950 p-0.5 text-[11px]">
              <button
                type="button"
                onClick={() => setSchemaView('tables')}
                className={`rounded px-2.5 py-1 font-medium ${schemaView === 'tables' ? 'bg-white dark:bg-zinc-800 shadow-sm' : 'text-zinc-500'}`}
              >
                Tables
              </button>
              <button
                type="button"
                onClick={() => setSchemaView('graph')}
                className={`rounded px-2.5 py-1 font-medium ${schemaView === 'graph' ? 'bg-white dark:bg-zinc-800 shadow-sm' : 'text-zinc-500'}`}
              >
                ERD Graph
              </button>
            </div>
          </div>

          <div className="p-4">
            {schemaView === 'graph' ? (
              <SchemaImpactGraph
                tables={snapshot.schema.tables}
                foreignKeys={snapshot.schema.foreignKeys}
                dark={theme === 'dark'}
              />
            ) : (
              <div className="grid gap-4 lg:grid-cols-4">
                <div className="space-y-2 lg:col-span-1">
                  <input
                    placeholder="Filter tables..."
                    value={tableFilter}
                    onChange={(e) => setTableFilter(e.target.value)}
                    className="w-full rounded-md border border-zinc-200 dark:border-zinc-700 bg-zinc-50 dark:bg-zinc-950 px-2.5 py-1.5 text-xs outline-none focus:border-indigo-500"
                  />
                  <div className="max-h-96 space-y-0.5 overflow-y-auto">
                    {filteredTables.map((t) => {
                      const active = selectedTable?.schema === t.schema && selectedTable?.name === t.name;
                      return (
                        <button
                          key={`${t.schema}.${t.name}`}
                          type="button"
                          onClick={() => setSelectedTable(t)}
                          className={`flex w-full items-center justify-between rounded px-2.5 py-1.5 text-left font-mono text-[11px] ${
                            active
                              ? 'bg-zinc-200/70 dark:bg-zinc-800 font-semibold text-zinc-900 dark:text-white'
                              : 'text-zinc-600 dark:text-zinc-400 hover:bg-zinc-100 dark:hover:bg-zinc-800/50'
                          }`}
                        >
                          <span className="truncate">{t.schema}.{t.name}</span>
                          <span className="text-[10px] text-zinc-400">~{t.approxRows}</span>
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className="space-y-4 lg:col-span-3">
                  {selectedTable ? (
                    <>
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <h3 className="font-mono text-sm font-semibold">
                          {selectedTable.schema}.{selectedTable.name}
                        </h3>
                        <span className="font-mono text-[11px] text-zinc-500">
                          ~{selectedTable.approxRows.toLocaleString()} rows · {formatBytes(selectedTable.totalBytes)}
                        </span>
                      </div>

                      <div className="overflow-x-auto rounded border border-zinc-200 dark:border-zinc-800">
                        <table className="w-full text-left text-xs">
                          <thead className="border-b border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950 text-[10px] uppercase tracking-wider text-zinc-500">
                            <tr>
                              <th className="px-3 py-2">Column</th>
                              <th className="px-3 py-2">Type</th>
                              <th className="px-3 py-2">Nullable</th>
                              <th className="px-3 py-2">Default</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-zinc-200 dark:divide-zinc-800 font-mono text-[11px]">
                            {selectedTable.columns.map((c) => (
                              <tr key={c.name}>
                                <td className="px-3 py-1.5 font-medium">{c.name}</td>
                                <td className="px-3 py-1.5 text-zinc-500">{c.dataType}</td>
                                <td className="px-3 py-1.5">{c.nullable ? 'YES' : 'NO'}</td>
                                <td className="px-3 py-1.5 text-zinc-500">{c.defaultValue || '—'}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>

                      <div className="grid gap-3 md:grid-cols-2">
                        <div className="rounded border border-zinc-200 dark:border-zinc-800 p-3">
                          <h4 className="text-[11px] font-semibold text-zinc-500">Indexes ({selectedTable.indexes.length})</h4>
                          <ul className="mt-2 space-y-1.5 font-mono text-[11px]">
                            {selectedTable.indexes.map((idx) => (
                              <li key={idx.name} className="truncate text-zinc-700 dark:text-zinc-300" title={idx.definition}>
                                {idx.name} ({idx.columns.join(', ')})
                                {idx.primary ? ' [PK]' : idx.unique ? ' [UNIQUE]' : ''}
                              </li>
                            ))}
                          </ul>
                        </div>
                        <div className="rounded border border-zinc-200 dark:border-zinc-800 p-3">
                          <h4 className="text-[11px] font-semibold text-zinc-500">Constraints ({selectedTable.constraints.length})</h4>
                          <ul className="mt-2 space-y-1.5 font-mono text-[11px]">
                            {selectedTable.constraints.map((con) => (
                              <li key={con.name} className="text-zinc-700 dark:text-zinc-300">
                                <span className="text-zinc-400">[{con.type}]</span> {con.name}
                              </li>
                            ))}
                          </ul>
                        </div>
                      </div>
                    </>
                  ) : (
                    <p className="text-xs text-zinc-500">Select a table to inspect columns, indexes, and constraints.</p>
                  )}
                </div>
              </div>
            )}
          </div>
        </div>
      )}

      <Modal
        open={modalOpen}
        title="Register PostgreSQL connection"
        description="Credentials are encrypted with AES-256-GCM before storing and never returned by any API."
        onClose={() => setModalOpen(false)}
      >
        <form onSubmit={handleCreate} className="space-y-3">
          <div className="grid grid-cols-2 gap-3">
            <div className="col-span-2 sm:col-span-1">
              <label className="block text-xs font-medium">Name</label>
              <input
                required
                value={name}
                onChange={(e) => setName(e.target.value)}
                placeholder="sample-dev-pg"
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 text-xs outline-none focus:border-indigo-500"
              />
            </div>
            <div className="col-span-2 sm:col-span-1">
              <label className="block text-xs font-medium">Environment</label>
              <select
                value={environment}
                onChange={(e) => setEnvironment(e.target.value as 'DEV' | 'STAGING' | 'PROD')}
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 text-xs outline-none focus:border-indigo-500"
              >
                <option value="DEV">DEV</option>
                <option value="STAGING">STAGING</option>
                <option value="PROD">PROD</option>
              </select>
            </div>
          </div>

          <div className="grid grid-cols-3 gap-3">
            <div className="col-span-2">
              <label className="block text-xs font-medium">Host</label>
              <input
                required
                value={host}
                onChange={(e) => setHost(e.target.value)}
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 font-mono text-xs outline-none focus:border-indigo-500"
              />
            </div>
            <div>
              <label className="block text-xs font-medium">Port</label>
              <input
                required
                type="number"
                min={1}
                max={65535}
                value={port}
                onChange={(e) => setPort(Number(e.target.value))}
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 font-mono text-xs outline-none focus:border-indigo-500"
              />
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-medium">Database name</label>
              <input
                required
                value={databaseName}
                onChange={(e) => setDatabaseName(e.target.value)}
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 font-mono text-xs outline-none focus:border-indigo-500"
              />
            </div>
            <div>
              <label className="block text-xs font-medium">SSL mode</label>
              <select
                value={sslMode}
                onChange={(e) => setSslMode(e.target.value as typeof sslMode)}
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 font-mono text-xs outline-none focus:border-indigo-500"
              >
                <option value="prefer">prefer</option>
                <option value="require">require</option>
                <option value="verify-ca">verify-ca</option>
                <option value="verify-full">verify-full</option>
                <option value="disable">disable</option>
              </select>
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <div>
              <label className="block text-xs font-medium">Username</label>
              <input
                required
                value={username}
                onChange={(e) => setUsername(e.target.value)}
                placeholder="schemasentry_ro"
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 font-mono text-xs outline-none focus:border-indigo-500"
              />
            </div>
            <div>
              <label className="block text-xs font-medium">Password</label>
              <input
                required
                type="password"
                value={password}
                onChange={(e) => setPassword(e.target.value)}
                autoComplete="new-password"
                className="mt-1 w-full rounded-md border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2.5 py-1.5 font-mono text-xs outline-none focus:border-indigo-500"
              />
            </div>
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button
              type="button"
              onClick={() => setModalOpen(false)}
              className="rounded-md border border-zinc-300 dark:border-zinc-700 px-3 py-1.5 text-xs font-medium"
            >
              Cancel
            </button>
            <button
              type="submit"
              disabled={saving}
              className="rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1.5 text-xs font-medium text-white dark:text-zinc-950 disabled:opacity-50"
            >
              {saving ? 'Encrypting & Saving...' : 'Save connection'}
            </button>
          </div>
        </form>
      </Modal>
    </div>
  );
}
