import { useMemo } from 'react';
import {
  Background,
  Controls,
  MarkerType,
  ReactFlow,
  type Edge,
  type Node,
} from '@xyflow/react';
import '@xyflow/react/dist/style.css';
import type { SchemaForeignKey, SchemaImpact, SchemaTable } from '../types/api';

function fq(schema: string, name: string): string {
  return `${schema || 'public'}.${name}`;
}

export function SchemaImpactGraph({
  tables = [],
  foreignKeys = [],
  impact,
  dark = true,
}: {
  tables?: SchemaTable[];
  foreignKeys?: SchemaForeignKey[];
  impact?: SchemaImpact | null;
  dark?: boolean;
}) {
  const { nodes, edges } = useMemo(() => {
    const dropped = new Set((impact?.droppedTables || []).map((s) => s.toLowerCase()));
    const modified = new Set((impact?.modifiedTables || []).map((s) => s.toLowerCase()));
    const added = new Set((impact?.addedTables || []).map((s) => s.toLowerCase()));
    const dependent = new Set((impact?.dependentTables || []).map((s) => s.toLowerCase()));

    // Build table entries from live snapshot or fall back to impacted objects list
    const itemList: { key: string; label: string; subtitle: string; badge?: string; border: string }[] = [];
    const seen = new Set<string>();

    for (const t of tables) {
      const key = fq(t.schema, t.name).toLowerCase();
      seen.add(key);
      let border = dark ? '#3f3f46' : '#d4d4d8';
      let badge: string | undefined;
      if (dropped.has(key)) {
        border = '#f43f5e';
        badge = 'DROPPED';
      } else if (modified.has(key)) {
        border = '#f59e0b';
        badge = 'MODIFIED';
      } else if (dependent.has(key)) {
        border = '#f97316';
        badge = 'DEPENDENT';
      } else if (added.has(key)) {
        border = '#10b981';
        badge = 'ADDED';
      }
      const cols = t.columns.slice(0, 4).map((c) => `${c.name}: ${c.dataType}`).join('\n');
      const more = t.columns.length > 4 ? `\n+${t.columns.length - 4} more cols` : '';
      itemList.push({
        key,
        label: fq(t.schema, t.name),
        subtitle: `~${(t.approxRows || 0).toLocaleString()} rows${cols ? '\n' + cols + more : ''}`,
        badge,
        border,
      });
    }

    if (impact) {
      for (const obj of impact.impactedTables) {
        const key = fq(obj.schemaName, obj.name).toLowerCase();
        if (seen.has(key)) continue;
        seen.add(key);
        const border =
          obj.changeType === 'DROPPED' ? '#f43f5e' : obj.changeType === 'ADDED' ? '#10b981' : '#f59e0b';
        itemList.push({
          key,
          label: fq(obj.schemaName, obj.name),
          subtitle: `~${(obj.approxRows || 0).toLocaleString()} rows`,
          badge: obj.changeType,
          border,
        });
      }
      for (const v of impact.impactedViews) {
        const key = `view:${v.toLowerCase()}`;
        if (seen.has(key)) continue;
        seen.add(key);
        itemList.push({
          key,
          label: v,
          subtitle: 'VIEW (dependent)',
          badge: 'VIEW',
          border: '#f97316',
        });
      }
    }

    const colsPerRow = Math.max(1, Math.min(4, Math.ceil(Math.sqrt(itemList.length))));
    const builtNodes: Node[] = itemList.map((item, idx) => ({
      id: item.key,
      position: {
        x: (idx % colsPerRow) * 290 + 20,
        y: Math.floor(idx / colsPerRow) * 180 + 20,
      },
      data: {
        label: (
          <div className="text-left">
            <div className="flex items-center justify-between gap-2">
              <span className="truncate font-mono text-xs font-semibold">{item.label}</span>
              {item.badge && (
                <span
                  className="rounded px-1 py-0.5 font-mono text-[9px] font-bold"
                  style={{ color: item.border, backgroundColor: `${item.border}22` }}
                >
                  {item.badge}
                </span>
              )}
            </div>
            <pre className="mt-1.5 whitespace-pre-wrap font-mono text-[10px] leading-4 opacity-75">
              {item.subtitle}
            </pre>
          </div>
        ),
      },
      style: {
        width: 245,
        backgroundColor: dark ? '#18181b' : '#ffffff',
        color: dark ? '#f4f4f5' : '#18181b',
        border: `1.5px solid ${item.border}`,
        borderRadius: '8px',
        padding: '10px',
      },
    }));

    const nodeIds = new Set(builtNodes.map((n) => n.id));
    const builtEdges: Edge[] = foreignKeys
      .map((fkItem) => {
        const src = fq(fkItem.sourceSchema, fkItem.sourceTable).toLowerCase();
        const tgt = fq(fkItem.referencedSchema, fkItem.referencedTable).toLowerCase();
        if (!nodeIds.has(src) || !nodeIds.has(tgt)) return null;
        const hot = dropped.has(tgt) || modified.has(tgt);
        return {
          id: `${src}->${tgt}:${fkItem.name}`,
          source: src,
          target: tgt,
          label: fkItem.columns.join(', '),
          animated: hot,
          style: { stroke: hot ? '#f43f5e' : dark ? '#52525b' : '#a1a1aa', strokeWidth: hot ? 2 : 1.2 },
          labelStyle: { fontSize: 10, fill: dark ? '#a1a1aa' : '#52525b', fontFamily: 'monospace' },
          markerEnd: { type: MarkerType.ArrowClosed, color: hot ? '#f43f5e' : '#71717a' },
        } as Edge;
      })
      .filter((e): e is Edge => e !== null);

    return { nodes: builtNodes, edges: builtEdges };
  }, [tables, foreignKeys, impact, dark]);

  if (nodes.length === 0) {
    return (
      <div className="flex h-64 items-center justify-center rounded-lg border border-dashed border-zinc-300 dark:border-zinc-800 text-xs text-zinc-500">
        No schema objects available to visualize. Connect a PostgreSQL database and capture a snapshot.
      </div>
    );
  }

  return (
    <div className="h-[440px] w-full overflow-hidden rounded-lg border border-zinc-200 dark:border-zinc-800">
      <ReactFlow
        nodes={nodes}
        edges={edges}
        fitView
        proOptions={{ hideAttribution: true }}
      >
        <Background gap={18} size={1} color={dark ? '#27272a' : '#e4e4e7'} />
        <Controls showInteractive={false} />
      </ReactFlow>
    </div>
  );
}
