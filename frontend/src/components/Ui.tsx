import type { ReactNode } from 'react';
import { AlertTriangle, CheckCircle2, Info, Loader2, ShieldAlert, X } from 'lucide-react';
import type { MigrationStatus, Severity } from '../types/api';

const SEVERITY_STYLE: Record<Severity, string> = {
  LOW: 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-400 border-emerald-500/25',
  MEDIUM: 'bg-amber-500/10 text-amber-700 dark:text-amber-400 border-amber-500/25',
  HIGH: 'bg-orange-500/10 text-orange-700 dark:text-orange-400 border-orange-500/25',
  CRITICAL: 'bg-rose-500/10 text-rose-700 dark:text-rose-400 border-rose-500/25',
};

const STATUS_STYLE: Record<string, string> = {
  DRAFT: 'bg-zinc-500/10 text-zinc-600 dark:text-zinc-400 border-zinc-500/20',
  QUEUED: 'bg-indigo-500/10 text-indigo-600 dark:text-indigo-400 border-indigo-500/25',
  ANALYZING: 'bg-indigo-500/10 text-indigo-600 dark:text-indigo-400 border-indigo-500/25',
  RUNNING: 'bg-indigo-500/10 text-indigo-600 dark:text-indigo-400 border-indigo-500/25',
  ANALYZED: 'bg-sky-500/10 text-sky-700 dark:text-sky-400 border-sky-500/25',
  COMPLETED: 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-400 border-emerald-500/25',
  ANALYSIS_FAILED: 'bg-rose-500/10 text-rose-700 dark:text-rose-400 border-rose-500/25',
  FAILED: 'bg-rose-500/10 text-rose-700 dark:text-rose-400 border-rose-500/25',
  PENDING_APPROVAL: 'bg-amber-500/10 text-amber-700 dark:text-amber-400 border-amber-500/25',
  CHANGES_REQUESTED: 'bg-orange-500/10 text-orange-700 dark:text-orange-400 border-orange-500/25',
  APPROVED: 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-400 border-emerald-500/25',
  REJECTED: 'bg-rose-500/10 text-rose-700 dark:text-rose-400 border-rose-500/25',
  EXECUTED_EXTERNALLY: 'bg-teal-500/10 text-teal-700 dark:text-teal-400 border-teal-500/25',
  FALLBACK_RULE_ONLY: 'bg-amber-500/10 text-amber-700 dark:text-amber-400 border-amber-500/25',
  OK: 'bg-emerald-500/10 text-emerald-700 dark:text-emerald-400 border-emerald-500/25',
};

export function severityBarColor(severity: Severity | null | undefined): string {
  switch (severity) {
    case 'CRITICAL':
      return 'bg-rose-500';
    case 'HIGH':
      return 'bg-orange-500';
    case 'MEDIUM':
      return 'bg-amber-500';
    default:
      return 'bg-emerald-500';
  }
}

export function RiskBadge({
  severity,
  score,
}: {
  severity: Severity | null | undefined;
  score?: number | null;
}) {
  if (!severity) {
    return (
      <span className="inline-flex items-center rounded border border-zinc-300 dark:border-zinc-700 px-1.5 py-0.5 font-mono text-[11px] font-medium text-zinc-500">
        UNSCORED
      </span>
    );
  }
  return (
    <span
      className={`inline-flex items-center gap-1 rounded border px-1.5 py-0.5 font-mono text-[11px] font-medium ${SEVERITY_STYLE[severity]}`}
    >
      {score !== undefined && score !== null && <span>{score}</span>}
      <span>{severity}</span>
    </span>
  );
}

export function StatusPill({ status }: { status: MigrationStatus | string }) {
  const label = status.replace(/_/g, ' ');
  const active = status === 'QUEUED' || status === 'ANALYZING' || status === 'RUNNING';
  return (
    <span
      className={`inline-flex items-center gap-1.5 rounded border px-2 py-0.5 text-[11px] font-medium tracking-wide whitespace-nowrap ${
        STATUS_STYLE[status] || STATUS_STYLE.DRAFT
      }`}
    >
      {active && <Loader2 className="h-3 w-3 animate-spin" />}
      {label}
    </span>
  );
}

export function ScoreBar({ score, severity }: { score: number; severity: Severity }) {
  const pct = Math.max(0, Math.min(100, score));
  return (
    <div className="h-1.5 w-full overflow-hidden rounded-full bg-zinc-200 dark:bg-zinc-800">
      <div
        className={`h-full rounded-full transition-all duration-300 ${severityBarColor(severity)}`}
        style={{ width: `${pct}%` }}
      />
    </div>
  );
}

export function Spinner({ label }: { label?: string }) {
  return (
    <div className="flex items-center justify-center gap-2 py-10 text-sm text-zinc-500">
      <Loader2 className="h-4 w-4 animate-spin" />
      {label && <span>{label}</span>}
    </div>
  );
}

export function EmptyState({
  icon,
  title,
  description,
  action,
}: {
  icon?: ReactNode;
  title: string;
  description: string;
  action?: ReactNode;
}) {
  return (
    <div className="flex flex-col items-center justify-center rounded-lg border border-dashed border-zinc-300 dark:border-zinc-800 px-6 py-12 text-center">
      {icon && <div className="mb-3 text-zinc-400 dark:text-zinc-600">{icon}</div>}
      <h3 className="text-sm font-semibold text-zinc-900 dark:text-zinc-100">{title}</h3>
      <p className="mt-1 max-w-sm text-xs text-zinc-500 dark:text-zinc-400">{description}</p>
      {action && <div className="mt-4">{action}</div>}
    </div>
  );
}

export function Banner({
  tone = 'error',
  title,
  message,
}: {
  tone?: 'error' | 'warn' | 'info' | 'success';
  title?: string;
  message: string;
}) {
  const styles = {
    error: 'border-rose-500/30 bg-rose-500/10 text-rose-700 dark:text-rose-300',
    warn: 'border-amber-500/30 bg-amber-500/10 text-amber-800 dark:text-amber-300',
    info: 'border-indigo-500/30 bg-indigo-500/10 text-indigo-700 dark:text-indigo-300',
    success: 'border-emerald-500/30 bg-emerald-500/10 text-emerald-700 dark:text-emerald-300',
  };
  const Icon =
    tone === 'error'
      ? ShieldAlert
      : tone === 'warn'
        ? AlertTriangle
        : tone === 'success'
          ? CheckCircle2
          : Info;
  return (
    <div className={`flex items-start gap-2.5 rounded-lg border px-3.5 py-2.5 text-xs ${styles[tone]}`}>
      <Icon className="mt-0.5 h-4 w-4 shrink-0" />
      <div className="min-w-0">
        {title && <p className="font-semibold">{title}</p>}
        <p className={title ? 'mt-0.5 opacity-90' : ''}>{message}</p>
      </div>
    </div>
  );
}

export function Modal({
  open,
  title,
  description,
  onClose,
  children,
  maxWidth = 'max-w-lg',
}: {
  open: boolean;
  title: string;
  description?: string;
  onClose: () => void;
  children: ReactNode;
  maxWidth?: string;
}) {
  if (!open) return null;
  return (
    <div
      className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4 backdrop-blur-[2px]"
      onMouseDown={(e) => {
        if (e.target === e.currentTarget) onClose();
      }}
    >
      <div
        className={`w-full ${maxWidth} rounded-xl border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900 shadow-2xl`}
      >
        <div className="flex items-start justify-between border-b border-zinc-200 dark:border-zinc-800 px-5 py-4">
          <div>
            <h2 className="text-sm font-semibold text-zinc-900 dark:text-zinc-100">{title}</h2>
            {description && <p className="mt-0.5 text-xs text-zinc-500">{description}</p>}
          </div>
          <button
            type="button"
            onClick={onClose}
            aria-label="Close"
            className="rounded p-1 text-zinc-400 hover:bg-zinc-100 dark:hover:bg-zinc-800 hover:text-zinc-700 dark:hover:text-zinc-200"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
        <div className="px-5 py-4">{children}</div>
      </div>
    </div>
  );
}
