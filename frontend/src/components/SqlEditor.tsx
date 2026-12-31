import { useEffect, useRef } from 'react';
import { EditorState, RangeSetBuilder, StateEffect, StateField } from '@codemirror/state';
import { Decoration, EditorView, lineNumbers, type DecorationSet } from '@codemirror/view';
import { PostgreSQL, sql } from '@codemirror/lang-sql';
import { oneDark } from '@codemirror/theme-one-dark';
import { defaultHighlightStyle, syntaxHighlighting } from '@codemirror/language';
import type { Severity } from '../types/api';

export interface LineRiskMarker {
  line: number;
  severity: Severity;
}

const setMarkersEffect = StateEffect.define<LineRiskMarker[]>();

const SEVERITY_ORDER: Record<Severity, number> = {
  LOW: 1,
  MEDIUM: 2,
  HIGH: 3,
  CRITICAL: 4,
};

const lineRiskField = StateField.define<DecorationSet>({
  create() {
    return Decoration.none;
  },
  update(decorations, tr) {
    decorations = decorations.map(tr.changes);
    for (const eff of tr.effects) {
      if (eff.is(setMarkersEffect)) {
        const byLine = new Map<number, Severity>();
        for (const m of eff.value) {
          const prev = byLine.get(m.line);
          if (!prev || SEVERITY_ORDER[m.severity] > SEVERITY_ORDER[prev]) {
            byLine.set(m.line, m.severity);
          }
        }
        const sorted = Array.from(byLine.entries()).sort((a, b) => a[0] - b[0]);
        const builder = new RangeSetBuilder<Decoration>();
        for (const [lineNo, sev] of sorted) {
          if (lineNo >= 1 && lineNo <= tr.state.doc.lines) {
            const line = tr.state.doc.line(lineNo);
            const cls = `cm-risk-line-${sev.toLowerCase()}`;
            builder.add(line.from, line.from, Decoration.line({ class: cls }));
          }
        }
        decorations = builder.finish();
      }
    }
    return decorations;
  },
  provide: (f) => EditorView.decorations.from(f),
});

export function SqlEditor({
  value,
  onChange,
  readOnly = false,
  dark = true,
  markers = [],
  jumpToLine,
}: {
  value: string;
  onChange?: (next: string) => void;
  readOnly?: boolean;
  dark?: boolean;
  markers?: LineRiskMarker[];
  jumpToLine?: { line: number; seq: number } | null;
}) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const viewRef = useRef<EditorView | null>(null);
  const onChangeRef = useRef(onChange);
  onChangeRef.current = onChange;

  useEffect(() => {
    if (!containerRef.current) return;

    const extensions = [
      lineNumbers(),
      sql({ dialect: PostgreSQL }),
      lineRiskField,
      EditorView.lineWrapping,
      EditorState.readOnly.of(readOnly),
      dark ? oneDark : syntaxHighlighting(defaultHighlightStyle, { fallback: true }),
      EditorView.theme({
        '&': {
          backgroundColor: dark ? '#09090b' : '#ffffff',
          height: '100%',
        },
        '.cm-gutters': {
          backgroundColor: dark ? '#09090b' : '#f4f4f5',
          borderRight: dark ? '1px solid #27272a' : '1px solid #e4e4e7',
          color: '#71717a',
        },
        '.cm-activeLineGutter': {
          backgroundColor: 'transparent',
        },
        '.cm-content': {
          padding: '12px 0',
        },
      }),
      EditorView.updateListener.of((update) => {
        if (update.docChanged && onChangeRef.current) {
          onChangeRef.current(update.state.doc.toString());
        }
      }),
    ];

    const state = EditorState.create({ doc: value, extensions });
    const view = new EditorView({ state, parent: containerRef.current });
    viewRef.current = view;

    return () => {
      view.destroy();
      viewRef.current = null;
    };
    // Recreate only when theme or readOnly changes
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [dark, readOnly]);

  useEffect(() => {
    const view = viewRef.current;
    if (!view) return;
    const current = view.state.doc.toString();
    if (current !== value) {
      view.dispatch({
        changes: { from: 0, to: current.length, insert: value },
      });
    }
  }, [value]);

  useEffect(() => {
    const view = viewRef.current;
    if (!view) return;
    view.dispatch({ effects: setMarkersEffect.of(markers) });
  }, [markers, value, dark]);

  useEffect(() => {
    const view = viewRef.current;
    if (!view || !jumpToLine) return;
    const safeLine = Math.max(1, Math.min(jumpToLine.line, view.state.doc.lines));
    const lineInfo = view.state.doc.line(safeLine);
    view.dispatch({
      selection: { anchor: lineInfo.from },
      effects: EditorView.scrollIntoView(lineInfo.from, { y: 'center' }),
    });
    view.focus();
  }, [jumpToLine]);

  return <div ref={containerRef} className="h-full w-full overflow-hidden" />;
}
