import { useState } from 'react';
import { Bot, Cpu, LocateFixed } from 'lucide-react';
import type { Finding, Severity } from '../types/api';
import { EmptyState, RiskBadge } from './Ui';

export function FindingList({
  findings,
  onJumpToLine,
  compact = false,
}: {
  findings: Finding[];
  onJumpToLine?: (line: number) => void;
  compact?: boolean;
}) {
  const [severityFilter, setSeverityFilter] = useState<Severity | 'ALL'>('ALL');
  const [sourceFilter, setSourceFilter] = useState<'ALL' | 'DETERMINISTIC' | 'AI'>('ALL');

  const filtered = findings.filter((f) => {
    if (severityFilter !== 'ALL' && f.severity !== severityFilter) return false;
    if (sourceFilter !== 'ALL' && f.source !== sourceFilter) return false;
    return true;
  });

  if (findings.length === 0) {
    return (
      <EmptyState
        title="No risk findings detected"
        description="Deterministic pglast rules did not flag any dangerous operations in this SQL."
      />
    );
  }

  return (
    <div className="space-y-3">
      {!compact && (
        <div className="flex flex-wrap items-center gap-2">
          <div className="flex rounded-md border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-900 p-0.5 text-[11px]">
            {(['ALL', 'CRITICAL', 'HIGH', 'MEDIUM', 'LOW'] as const).map((sev) => (
              <button
                key={sev}
                type="button"
                onClick={() => setSeverityFilter(sev)}
                className={`rounded px-2 py-1 font-medium transition-colors ${
                  severityFilter === sev
                    ? 'bg-white dark:bg-zinc-800 text-zinc-900 dark:text-white shadow-sm'
                    : 'text-zinc-500 hover:text-zinc-800 dark:hover:text-zinc-200'
                }`}
              >
                {sev}
              </button>
            ))}
          </div>
          <div className="flex rounded-md border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-900 p-0.5 text-[11px]">
            {(['ALL', 'DETERMINISTIC', 'AI'] as const).map((src) => (
              <button
                key={src}
                type="button"
                onClick={() => setSourceFilter(src)}
                className={`rounded px-2 py-1 font-medium transition-colors ${
                  sourceFilter === src
                    ? 'bg-white dark:bg-zinc-800 text-zinc-900 dark:text-white shadow-sm'
                    : 'text-zinc-500 hover:text-zinc-800 dark:hover:text-zinc-200'
                }`}
              >
                {src === 'ALL' ? 'All Sources' : src === 'DETERMINISTIC' ? 'Deterministic' : 'AI'}
              </button>
            ))}
          </div>
          <span className="ml-auto font-mono text-[11px] text-zinc-500">
            {filtered.length} / {findings.length}
          </span>
        </div>
      )}

      <div className="space-y-2">
        {filtered.map((f, idx) => (
          <div
            key={f.id ?? `${f.ruleCode}-${idx}`}
            className="rounded-lg border border-zinc-200 dark:border-zinc-800 bg-white dark:bg-zinc-900/60 p-3"
          >
            <div className="flex flex-wrap items-center gap-2">
              <RiskBadge severity={f.severity} />
              <span className="inline-flex items-center gap-1 rounded border border-zinc-200 dark:border-zinc-800 px-1.5 py-0.5 font-mono text-[10px] text-zinc-500">
                {f.source === 'DETERMINISTIC' ? <Cpu className="h-2.5 w-2.5" /> : <Bot className="h-2.5 w-2.5" />}
                {f.source}
              </span>
              <span className="font-mono text-[10px] text-zinc-500">{f.ruleCode}</span>
              {f.scoreImpact > 0 && (
                <span className="font-mono text-[10px] font-medium text-rose-500">+{f.scoreImpact} pts</span>
              )}
              {f.lineStart && onJumpToLine && (
                <button
                  type="button"
                  onClick={() => onJumpToLine(f.lineStart!)}
                  className="ml-auto inline-flex items-center gap-1 rounded px-1.5 py-0.5 font-mono text-[10px] text-indigo-600 dark:text-indigo-400 hover:bg-indigo-500/10"
                >
                  <LocateFixed className="h-3 w-3" /> L{f.lineStart}
                </button>
              )}
              {f.lineStart && !onJumpToLine && (
                <span className="ml-auto font-mono text-[10px] text-zinc-400">L{f.lineStart}</span>
              )}
            </div>

            <h4 className="mt-2 text-xs font-semibold text-zinc-900 dark:text-zinc-100">{f.title}</h4>
            <p className="mt-1 text-xs leading-relaxed text-zinc-600 dark:text-zinc-400">{f.description}</p>

            {f.affectedObject && (
              <p className="mt-1.5 font-mono text-[11px] text-zinc-500">
                Object: <span className="text-zinc-800 dark:text-zinc-300">{f.affectedObject}</span>
              </p>
            )}

            {f.evidenceSql && !compact && (
              <pre className="mt-2 overflow-x-auto rounded border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950 px-2.5 py-1.5 font-mono text-[11px] text-zinc-700 dark:text-zinc-300">
                {f.evidenceSql}
              </pre>
            )}

            {f.mitigation && (
              <p className="mt-2 rounded border-l-2 border-emerald-500/60 bg-emerald-500/5 px-2.5 py-1.5 text-[11px] text-zinc-700 dark:text-zinc-300">
                <span className="font-semibold text-emerald-700 dark:text-emerald-400">Mitigation: </span>
                {f.mitigation}
              </p>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}
