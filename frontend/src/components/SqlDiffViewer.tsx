import { useMemo } from 'react';
import { computeLineDiff } from '../lib/diff';

export function SqlDiffViewer({
  oldSql,
  newSql,
  oldLabel = 'Original',
  newLabel = 'Proposed',
}: {
  oldSql: string;
  newSql: string;
  oldLabel?: string;
  newLabel?: string;
}) {
  const lines = useMemo(() => computeLineDiff(oldSql, newSql), [oldSql, newSql]);

  return (
    <div className="overflow-hidden rounded-lg border border-zinc-200 dark:border-zinc-800 bg-zinc-50 dark:bg-zinc-950">
      <div className="flex items-center justify-between border-b border-zinc-200 dark:border-zinc-800 bg-zinc-100/70 dark:bg-zinc-900 px-3 py-1.5 text-[11px] font-medium text-zinc-500">
        <span>{oldLabel}</span>
        <span>→</span>
        <span>{newLabel}</span>
      </div>
      <div className="max-h-96 overflow-auto font-mono text-xs leading-5">
        {lines.map((line, i) => {
          const rowClass =
            line.type === 'added'
              ? 'bg-emerald-500/10 text-emerald-800 dark:text-emerald-300'
              : line.type === 'removed'
                ? 'bg-rose-500/10 text-rose-800 dark:text-rose-300'
                : 'text-zinc-700 dark:text-zinc-300';
          const prefix = line.type === 'added' ? '+' : line.type === 'removed' ? '-' : ' ';
          return (
            <div key={i} className={`flex ${rowClass}`}>
              <span className="w-10 shrink-0 select-none border-r border-zinc-200 dark:border-zinc-800/80 px-2 text-right text-[10px] leading-5 text-zinc-400">
                {line.oldLine ?? ''}
              </span>
              <span className="w-10 shrink-0 select-none border-r border-zinc-200 dark:border-zinc-800/80 px-2 text-right text-[10px] leading-5 text-zinc-400">
                {line.newLine ?? ''}
              </span>
              <span className="w-5 shrink-0 select-none text-center font-semibold">{prefix}</span>
              <pre className="whitespace-pre pr-4">{line.text || ' '}</pre>
            </div>
          );
        })}
      </div>
    </div>
  );
}
