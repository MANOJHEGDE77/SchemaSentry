import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  ArrowRight,
  Code2,
  FilePlus2,
  Loader2,
  Play,
  Save,
  Sparkles,
  Trash2,
  Upload,
  Wand2,
} from 'lucide-react';
import { apiRequest, formatRelativeTime } from '../lib/api';
import { useApp } from '../lib/context';
import type {
  AppCodeSnippet,
  DatabaseConnection,
  JobStatusDto,
  MigrationDetail,
  MigrationSummary,
  PageResponse,
  TriggerAnalysisResponse,
  ValidateSqlResponse,
} from '../types/api';
import { Banner, RiskBadge, ScoreBar, StatusPill } from '../components/Ui';
import { SqlEditor, type LineRiskMarker } from '../components/SqlEditor';
import { FindingList } from '../components/FindingList';

const DEFAULT_SQL = `-- Paste or upload a PostgreSQL migration script
-- Example:
ALTER TABLE orders
  ALTER COLUMN status SET NOT NULL;
`;

export function WorkbenchPage() {
  const { migrationId } = useParams<{ migrationId?: string }>();
  const navigate = useNavigate();
  const { activeProject, theme } = useApp();

  const [migrations, setMigrations] = useState<MigrationSummary[]>([]);
  const [connections, setConnections] = useState<DatabaseConnection[]>([]);
  const [activeMigration, setActiveMigration] = useState<MigrationDetail | null>(null);

  const [title, setTitle] = useState('Untitled migration');
  const [connectionId, setConnectionId] = useState<string>('');
  const [sqlContent, setSqlContent] = useState(DEFAULT_SQL);
  const [snippets, setSnippets] = useState<AppCodeSnippet[]>([]);
  const [showCodeDrawer, setShowCodeDrawer] = useState(false);
  const [newSnippetFile, setNewSnippetFile] = useState('');
  const [newSnippetContent, setNewSnippetContent] = useState('');
  const [includeAi, setIncludeAi] = useState(true);

  const [validation, setValidation] = useState<ValidateSqlResponse | null>(null);
  const [job, setJob] = useState<JobStatusDto | null>(null);
  const [validating, setValidating] = useState(false);
  const [formatting, setFormatting] = useState(false);
  const [saving, setSaving] = useState(false);
  const [analyzing, setAnalyzing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [jumpToLine, setJumpToLine] = useState<{ line: number; seq: number } | null>(null);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const pollTimerRef = useRef<number | null>(null);

  const stopPolling = () => {
    if (pollTimerRef.current !== null) {
      window.clearTimeout(pollTimerRef.current);
      pollTimerRef.current = null;
    }
  };

  const loadSidebar = useCallback(async () => {
    if (!activeProject) return;
    try {
      const [migPage, conns] = await Promise.all([
        apiRequest<PageResponse<MigrationSummary>>(`/projects/${activeProject.id}/migrations?page=0&size=40`),
        apiRequest<DatabaseConnection[]>(`/projects/${activeProject.id}/connections`),
      ]);
      setMigrations(migPage.content);
      setConnections(conns);
    } catch {
      // Handled when interacting
    }
  }, [activeProject]);

  useEffect(() => {
    void loadSidebar();
  }, [loadSidebar]);

  useEffect(() => {
    return () => stopPolling();
  }, []);

  useEffect(() => {
    stopPolling();
    setValidation(null);
    setJob(null);
    setError(null);
    setNotice(null);
    if (!migrationId) {
      setActiveMigration(null);
      setTitle('Untitled migration');
      setSqlContent(DEFAULT_SQL);
      setSnippets([]);
      return;
    }
    apiRequest<MigrationDetail>(`/migrations/${migrationId}`)
      .then((detail) => {
        setActiveMigration(detail);
        setTitle(detail.migration.title);
        setConnectionId(detail.migration.connectionId ?? '');
        setSqlContent(detail.latestRevision.sqlContent);
        setSnippets(detail.latestRevision.appCodeSnippets || []);
        if (detail.migration.latestJobId) {
          apiRequest<JobStatusDto>(`/analysis-jobs/${detail.migration.latestJobId}`)
            .then(setJob)
            .catch(() => undefined);
        }
      })
      .catch((err) => setError(err instanceof Error ? err.message : 'Failed to load migration.'));
  }, [migrationId]);

  const markers: LineRiskMarker[] = useMemo(() => {
    if (!validation) return [];
    return validation.findings
      .filter((f) => f.lineStart !== null && f.lineStart > 0)
      .map((f) => ({ line: f.lineStart!, severity: f.severity }));
  }, [validation]);

  async function saveMigration(): Promise<MigrationDetail | null> {
    if (!activeProject) {
      setError('Create or select a project first.');
      return null;
    }
    setSaving(true);
    setError(null);
    setNotice(null);
    try {
      let detail: MigrationDetail;
      if (!activeMigration) {
        detail = await apiRequest<MigrationDetail>(`/projects/${activeProject.id}/migrations`, {
          method: 'POST',
          body: {
            title: title.trim() || 'Untitled migration',
            connectionId: connectionId || null,
            sqlContent,
            appCodeSnippets: snippets,
          },
        });
        setActiveMigration(detail);
        navigate(`/workbench/${detail.migration.id}`, { replace: true });
        setNotice('Saved migration draft (revision #1).');
      } else {
        detail = await apiRequest<MigrationDetail>(`/migrations/${activeMigration.migration.id}/revisions`, {
          method: 'POST',
          body: {
            sqlContent,
            connectionId: connectionId || null,
            appCodeSnippets: snippets,
            changeNote: 'Saved from SQL Workbench',
          },
        });
        setActiveMigration(detail);
        setNotice(`Saved revision #${detail.latestRevision.revisionNumber}.`);
      }
      await loadSidebar();
      return detail;
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to save migration.');
      return null;
    } finally {
      setSaving(false);
    }
  }

  async function handleValidate() {
    setValidating(true);
    setError(null);
    try {
      const res = await apiRequest<ValidateSqlResponse>('/sql/validate', {
        method: 'POST',
        body: {
          sqlContent,
          connectionId: connectionId || null,
          appCodeSnippets: snippets,
        },
      });
      setValidation(res);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Validation request failed.');
    } finally {
      setValidating(false);
    }
  }

  async function handleFormat() {
    setFormatting(true);
    setError(null);
    try {
      const res = await apiRequest<{ formattedSql: string }>('/sql/format', {
        method: 'POST',
        body: { sqlContent },
      });
      setSqlContent(res.formattedSql);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Unable to format SQL (check syntax first).');
    } finally {
      setFormatting(false);
    }
  }

  function pollJob(jobId: string) {
    stopPolling();
    pollTimerRef.current = window.setTimeout(async () => {
      try {
        const status = await apiRequest<JobStatusDto>(`/analysis-jobs/${jobId}`);
        setJob(status);
        if (status.status === 'QUEUED' || status.status === 'RUNNING') {
          pollJob(jobId);
        } else {
          setAnalyzing(false);
          await loadSidebar();
        }
      } catch (err) {
        setAnalyzing(false);
        setError(err instanceof Error ? err.message : 'Lost job status connection.');
      }
    }, 1200);
  }

  async function handleAnalyze() {
    setError(null);
    setNotice(null);
    setAnalyzing(true);
    try {
      const saved = await saveMigration();
      if (!saved) {
        setAnalyzing(false);
        return;
      }
      const trigger = await apiRequest<TriggerAnalysisResponse>(
        `/migrations/${saved.migration.id}/analyze`,
        {
          method: 'POST',
          body: {
            revisionId: saved.latestRevision.id,
            includeAi,
            force: false,
          },
        },
      );
      const initial = await apiRequest<JobStatusDto>(`/analysis-jobs/${trigger.jobId}`);
      setJob(initial);
      if (trigger.cacheHit || initial.status === 'COMPLETED' || initial.status === 'FAILED') {
        setAnalyzing(false);
        if (trigger.cacheHit) {
          setNotice('Instant cache hit: identical SQL, schema, and context already analyzed.');
        }
        await loadSidebar();
      } else {
        pollJob(trigger.jobId);
      }
    } catch (err) {
      setAnalyzing(false);
      setError(err instanceof Error ? err.message : 'Failed to enqueue analysis job.');
    }
  }

  function handleFileUpload(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      if (typeof reader.result === 'string') {
        setSqlContent(reader.result);
        if (!activeMigration) setTitle(file.name.replace(/\.sql$/i, ''));
      }
    };
    reader.readAsText(file);
    e.target.value = '';
  }

  function addSnippet() {
    if (!newSnippetFile.trim() || !newSnippetContent.trim()) return;
    setSnippets((prev) => [
      ...prev,
      { filename: newSnippetFile.trim(), content: newSnippetContent },
    ]);
    setNewSnippetFile('');
    setNewSnippetContent('');
  }

  return (
    <div className="flex h-full flex-col overflow-hidden">
      {/* Workbench top toolbar */}
      <div className="flex shrink-0 flex-wrap items-center gap-2 border-b border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-950 px-4 py-2">
        <input
          value={title}
          onChange={(e) => setTitle(e.target.value)}
          placeholder="Migration title"
          className="min-w-[180px] flex-1 max-w-xs rounded-md border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-900 px-2.5 py-1 text-xs font-medium outline-none focus:border-indigo-500"
        />

        <select
          value={connectionId}
          onChange={(e) => setConnectionId(e.target.value)}
          className="rounded-md border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-900 px-2 py-1 text-xs outline-none focus:border-indigo-500"
          title="Target database connection (optional for standalone analysis)"
        >
          <option value="">No live DB snapshot</option>
          {connections.map((c) => (
            <option key={c.id} value={c.id}>
              {c.name} ({c.environment})
            </option>
          ))}
        </select>

        <input ref={fileInputRef} type="file" accept=".sql,.txt" className="hidden" onChange={handleFileUpload} />
        <button
          type="button"
          onClick={() => fileInputRef.current?.click()}
          className="inline-flex items-center gap-1 rounded-md border border-zinc-200 dark:border-zinc-800 px-2 py-1 text-[11px] font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800"
        >
          <Upload className="h-3 w-3" /> Upload SQL
        </button>

        <button
          type="button"
          onClick={handleFormat}
          disabled={formatting}
          className="inline-flex items-center gap-1 rounded-md border border-zinc-200 dark:border-zinc-800 px-2 py-1 text-[11px] font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800 disabled:opacity-50"
        >
          <Wand2 className="h-3 w-3" /> Format
        </button>

        <button
          type="button"
          onClick={() => setShowCodeDrawer((v) => !v)}
          className={`inline-flex items-center gap-1 rounded-md border px-2 py-1 text-[11px] font-medium ${
            showCodeDrawer || snippets.length > 0
              ? 'border-indigo-500/40 bg-indigo-500/10 text-indigo-600 dark:text-indigo-400'
              : 'border-zinc-200 dark:border-zinc-800 hover:bg-zinc-100 dark:hover:bg-zinc-800'
          }`}
        >
          <Code2 className="h-3 w-3" /> Code Context ({snippets.length})
        </button>

        <label className="ml-auto flex items-center gap-1.5 text-[11px] text-zinc-500">
          <input
            type="checkbox"
            checked={includeAi}
            onChange={(e) => setIncludeAi(e.target.checked)}
            className="rounded border-zinc-300 dark:border-zinc-700"
          />
          <Sparkles className="h-3 w-3 text-indigo-500" /> AI Explanations
        </label>

        <button
          type="button"
          onClick={handleValidate}
          disabled={validating}
          className="rounded-md border border-zinc-300 dark:border-zinc-700 px-2.5 py-1 text-xs font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800 disabled:opacity-50"
        >
          {validating ? 'Validating...' : 'Validate'}
        </button>

        <button
          type="button"
          onClick={() => void saveMigration()}
          disabled={saving}
          className="inline-flex items-center gap-1 rounded-md border border-zinc-300 dark:border-zinc-700 px-2.5 py-1 text-xs font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800 disabled:opacity-50"
        >
          <Save className="h-3 w-3" /> Save
        </button>

        <button
          type="button"
          onClick={() => void handleAnalyze()}
          disabled={analyzing || saving}
          className="inline-flex items-center gap-1.5 rounded-md bg-zinc-900 dark:bg-zinc-100 px-3 py-1 text-xs font-semibold text-white dark:text-zinc-950 hover:opacity-90 disabled:opacity-50"
        >
          {analyzing ? <Loader2 className="h-3.5 w-3.5 animate-spin" /> : <Play className="h-3 w-3" />}
          {analyzing ? 'Analyzing...' : 'Analyze'}
        </button>
      </div>

      {/* Three-pane Workbench Body */}
      <div className="grid min-h-0 flex-1 grid-cols-1 lg:grid-cols-12">
        {/* Left Pane: Migrations rail */}
        <aside className="hidden lg:flex lg:col-span-2 flex-col border-r border-zinc-200 dark:border-zinc-800 bg-zinc-50/60 dark:bg-zinc-950 overflow-hidden">
          <div className="flex items-center justify-between border-b border-zinc-200 dark:border-zinc-800 px-3 py-2">
            <span className="text-[10px] font-semibold uppercase tracking-wider text-zinc-500">Migrations</span>
            <Link
              to="/workbench"
              onClick={() => {
                setActiveMigration(null);
                setTitle('Untitled migration');
                setSqlContent(DEFAULT_SQL);
                setSnippets([]);
                setValidation(null);
                setJob(null);
              }}
              className="rounded p-1 text-zinc-500 hover:bg-zinc-200/70 dark:hover:bg-zinc-800"
              title="New migration"
            >
              <FilePlus2 className="h-3.5 w-3.5" />
            </Link>
          </div>
          <div className="flex-1 space-y-0.5 overflow-y-auto p-1.5">
            {migrations.map((m) => (
              <Link
                key={m.id}
                to={`/workbench/${m.id}`}
                className={`block rounded-md px-2.5 py-2 text-xs transition-colors ${
                  m.id === migrationId
                    ? 'bg-zinc-200/80 dark:bg-zinc-800 text-zinc-950 dark:text-white'
                    : 'text-zinc-600 dark:text-zinc-400 hover:bg-zinc-100 dark:hover:bg-zinc-900'
                }`}
              >
                <p className="truncate font-medium">{m.title}</p>
                <div className="mt-1 flex items-center justify-between gap-1">
                  <RiskBadge severity={m.severity} score={m.riskScore} />
                  <span className="font-mono text-[10px] text-zinc-400">{formatRelativeTime(m.updatedAt)}</span>
                </div>
              </Link>
            ))}
            {migrations.length === 0 && (
              <p className="px-2 py-6 text-center text-[11px] text-zinc-500">No saved migrations yet.</p>
            )}
          </div>
        </aside>

        {/* Center Pane: CodeMirror SQL Editor + optional app code context */}
        <section className="flex min-h-[380px] flex-col lg:col-span-6 border-r border-zinc-200 dark:border-zinc-800 overflow-hidden">
          <div className="flex-1 min-h-0 overflow-hidden">
            <SqlEditor
              value={sqlContent}
              onChange={setSqlContent}
              dark={theme === 'dark'}
              markers={markers}
              jumpToLine={jumpToLine}
            />
          </div>

          {showCodeDrawer && (
            <div className="shrink-0 border-t border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-900/90 p-3 max-h-60 overflow-y-auto">
              <div className="flex items-center justify-between mb-2">
                <span className="text-[11px] font-semibold">Application Code Context (optional)</span>
                <span className="text-[10px] text-zinc-500">Checks referenced tables/columns</span>
              </div>
              <div className="space-y-1.5 mb-2">
                {snippets.map((s, idx) => (
                  <div key={idx} className="flex items-center justify-between rounded border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-950 px-2.5 py-1 text-[11px]">
                    <span className="font-mono truncate">{s.filename} ({s.content.length} chars)</span>
                    <button
                      type="button"
                      onClick={() => setSnippets((prev) => prev.filter((_, i) => i !== idx))}
                      className="text-zinc-400 hover:text-rose-500"
                    >
                      <Trash2 className="h-3 w-3" />
                    </button>
                  </div>
                ))}
              </div>
              <div className="space-y-1.5">
                <input
                  value={newSnippetFile}
                  onChange={(e) => setNewSnippetFile(e.target.value)}
                  placeholder="OrderRepository.java or orders.py"
                  className="w-full rounded border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2 py-1 font-mono text-[11px] outline-none"
                />
                <textarea
                  rows={2}
                  value={newSnippetContent}
                  onChange={(e) => setNewSnippetContent(e.target.value)}
                  placeholder="Paste query, ORM model, or repository snippet..."
                  className="w-full rounded border border-zinc-300 dark:border-zinc-700 bg-white dark:bg-zinc-950 px-2 py-1 font-mono text-[11px] outline-none"
                />
                <button
                  type="button"
                  onClick={addSnippet}
                  className="rounded border border-zinc-300 dark:border-zinc-700 px-2 py-1 text-[11px] font-medium hover:bg-zinc-100 dark:hover:bg-zinc-800"
                >
                  Add snippet
                </button>
              </div>
            </div>
          )}
        </section>

        {/* Right Pane: Analysis status & live findings */}
        <aside className="flex flex-col lg:col-span-4 bg-white dark:bg-zinc-950 overflow-y-auto p-4 space-y-4">
          {error && <Banner message={error} />}
          {notice && <Banner tone="info" message={notice} />}

          {/* Async job status card */}
          {job && (
            <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-900/60 p-3 space-y-2">
              <div className="flex items-center justify-between gap-2">
                <span className="text-[11px] font-semibold">Analysis Job</span>
                <StatusPill status={job.status} />
              </div>
              <p className="font-mono text-[10px] text-zinc-500">
                Attempt {job.attemptCount}/{job.maxAttempts} · AI: {job.aiProviderStatus}
              </p>
              {job.status === 'FAILED' && job.errorMessage && (
                <Banner message={`${job.errorCode || 'ERROR'}: ${job.errorMessage}`} />
              )}
              {job.status === 'COMPLETED' && (
                <Link
                  to={`/analysis/${job.jobId}`}
                  className="inline-flex w-full items-center justify-center gap-1.5 rounded-md bg-indigo-600 px-3 py-1.5 text-xs font-medium text-white hover:bg-indigo-500"
                >
                  Open Full Analysis Report <ArrowRight className="h-3.5 w-3.5" />
                </Link>
              )}
            </div>
          )}

          {/* Instant deterministic validation summary */}
          {validation ? (
            <div className="space-y-3">
              <div className="rounded-lg border border-zinc-200 dark:border-zinc-800 p-3 space-y-2">
                <div className="flex items-center justify-between">
                  <span className="text-xs font-semibold">Deterministic Check</span>
                  <RiskBadge severity={validation.severity} score={validation.deterministicScore} />
                </div>
                <ScoreBar score={validation.deterministicScore} severity={validation.severity} />
                <div className="flex flex-wrap gap-2 text-[10px] font-mono text-zinc-500">
                  <span>Lock: {validation.lockAnalysis.highestLockLevel}</span>
                  {validation.lockAnalysis.hasTableRewrite && <span className="text-orange-500">Table Rewrite</span>}
                  {validation.lockAnalysis.hasNonTransactionalDdl && (
                    <span className="text-amber-500">Non-Transactional</span>
                  )}
                </div>
              </div>

              <FindingList
                findings={validation.findings}
                compact
                onJumpToLine={(line) => setJumpToLine((prev) => ({ line, seq: (prev?.seq ?? 0) + 1 }))}
              />
            </div>
          ) : (
            <div className="rounded-lg border border-dashed border-zinc-300 dark:border-zinc-800 p-5 text-center text-xs text-zinc-500">
              <p className="font-medium text-zinc-700 dark:text-zinc-300">Ready to inspect</p>
              <p className="mt-1">
                Click <strong>Validate</strong> for instant deterministic <span className="font-mono">pglast</span> findings, or <strong>Analyze</strong> to run the full async report with Gemini explanations and safer SQL re-validation.
              </p>
            </div>
          )}
        </aside>
      </div>
    </div>
  );
}
