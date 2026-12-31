from __future__ import annotations

import re
from typing import Any

from app.analyzer.rules import ChangeRecord
from app.models.schemas import (
    AppCodeSnippet,
    AppCompatibility,
    AppCompatibilityMatch,
    Finding,
    ImpactedObject,
    SchemaImpact,
)


def _table_key(schema: str, name: str) -> str:
    return f"{(schema or 'public').lower()}.{name.lower()}"


def evaluate_schema_impact(
    changes: list[ChangeRecord],
    schema_snapshot: dict[str, Any] | None,
    findings: list[Finding],
) -> SchemaImpact:
    if not schema_snapshot:
        return SchemaImpact(
            hasSnapshot=False,
            addedTables=[f"{c.schema}.{c.table}" for c in changes if c.change_type == "ADDED"],
            droppedTables=[f"{c.schema}.{c.table}" for c in changes if c.change_type == "DROPPED"],
            modifiedTables=list({f"{c.schema}.{c.table}" for c in changes if c.change_type == "MODIFIED"}),
        )

    tables_by_key: dict[str, dict[str, Any]] = {}
    for t in schema_snapshot.get("tables") or []:
        tables_by_key[_table_key(t.get("schema", "public"), t.get("name", ""))] = t

    views = schema_snapshot.get("views") or []
    fks = schema_snapshot.get("foreignKeys") or []

    # Remove UNINDEXED_FOREIGN_KEY false positives if snapshot already has a leading-column index
    existing_leading_indexes: set[tuple[str, str]] = set()
    for key, t in tables_by_key.items():
        for idx in t.get("indexes") or []:
            cols = idx.get("columns") or []
            if cols:
                existing_leading_indexes.add((key, cols[0].lower()))
    findings[:] = [
        f
        for f in findings
        if not (
            f.ruleCode == "UNINDEXED_FOREIGN_KEY"
            and f.affectedObject
            and "." in f.affectedObject
            and (
                f.affectedObject.rsplit(".", 1)[0].lower(),
                f.affectedObject.rsplit(".", 1)[1].lower(),
            )
            in existing_leading_indexes
        )
    ]

    impacted_map: dict[str, ImpactedObject] = {}
    impacted_views: set[str] = set()
    dependent_tables: set[str] = set()
    added_tables: list[str] = []
    dropped_tables: list[str] = []
    modified_tables: set[str] = set()

    for c in changes:
        key = _table_key(c.schema, c.table)
        fq = f"{c.schema}.{c.table}"
        snap_t = tables_by_key.get(key)

        if c.change_type == "ADDED":
            added_tables.append(fq)
            impacted_map[key] = ImpactedObject(
                schemaName=c.schema,
                name=c.table,
                objectType="TABLE",
                changeType="ADDED",
                existsInSnapshot=snap_t is not None,
            )
            continue

        if c.change_type == "DROPPED":
            dropped_tables.append(fq)
        else:
            modified_tables.add(fq)

        dep_views = [
            f"{v.get('schema', 'public')}.{v.get('name', '')}"
            for v in views
            if any(d.lower() == key for d in (v.get("dependsOn") or []))
        ]
        inbound_fks = [
            f"{fk.get('sourceSchema', 'public')}.{fk.get('sourceTable', '')} ({fk.get('name', '')})"
            for fk in fks
            if _table_key(fk.get("referencedSchema", "public"), fk.get("referencedTable", "")) == key
        ]
        inbound_tables = [
            f"{fk.get('sourceSchema', 'public')}.{fk.get('sourceTable', '')}"
            for fk in fks
            if _table_key(fk.get("referencedSchema", "public"), fk.get("referencedTable", "")) == key
        ]
        impacted_views.update(dep_views)
        dependent_tables.update(inbound_tables)

        approx_rows = int(snap_t.get("approxRows", 0)) if snap_t else 0
        total_bytes = int(snap_t.get("totalBytes", 0)) if snap_t else 0
        triggers = [tr.get("name", "") for tr in (snap_t.get("triggers") or [])] if snap_t else []

        existing_obj = impacted_map.get(key)
        if existing_obj is None or (existing_obj.changeType != "DROPPED" and c.change_type == "DROPPED"):
            impacted_map[key] = ImpactedObject(
                schemaName=c.schema,
                name=c.table,
                objectType="TABLE",
                changeType=c.change_type,
                existsInSnapshot=snap_t is not None,
                approxRows=approx_rows,
                totalBytes=total_bytes,
                dependentViews=dep_views,
                inboundForeignKeys=inbound_fks,
                triggers=triggers,
            )

    # Emit blast-radius findings once per impacted table
    for key, obj in impacted_map.items():
        if obj.changeType == "ADDED":
            continue
        fq = f"{obj.schemaName}.{obj.name}"
        if obj.approxRows >= 100_000:
            severity = "CRITICAL" if obj.approxRows >= 1_000_000 else "HIGH"
            findings.append(
                Finding(
                    ruleCode="LARGE_TABLE_IMPACT",
                    category="SCHEMA_IMPACT",
                    severity=severity,
                    source="DETERMINISTIC",
                    affectedObject=fq,
                    title=f"Large table impact on {fq} (~{obj.approxRows:,} rows)",
                    description=(
                        f"Catalog estimates indicate '{fq}' holds approximately {obj.approxRows:,} rows. "
                        "Locks, rewrites, constraint scans, and index builds on this table carry elevated outage risk."
                    ),
                    mitigation="Schedule during low traffic, set lock_timeout, and use concurrent / expand-and-contract patterns.",
                    scoreImpact=15 if obj.approxRows >= 1_000_000 else 10,
                )
            )
        if obj.dependentViews and obj.changeType in ("DROPPED", "MODIFIED"):
            findings.append(
                Finding(
                    ruleCode="DEPENDENT_VIEWS_IMPACTED",
                    category="SCHEMA_IMPACT",
                    severity="HIGH" if obj.changeType == "DROPPED" else "MEDIUM",
                    source="DETERMINISTIC",
                    affectedObject=fq,
                    title=f"{len(obj.dependentViews)} view(s) depend on {fq}",
                    description=f"Views referencing '{fq}': {', '.join(obj.dependentViews)}.",
                    mitigation="Update or recreate dependent views before dropping or altering referenced columns.",
                    scoreImpact=12 if obj.changeType == "DROPPED" else 6,
                )
            )
        if obj.inboundForeignKeys and obj.changeType == "DROPPED":
            findings.append(
                Finding(
                    ruleCode="INBOUND_FK_DEPENDENCY",
                    category="SCHEMA_IMPACT",
                    severity="CRITICAL",
                    source="DETERMINISTIC",
                    affectedObject=fq,
                    title=f"{len(obj.inboundForeignKeys)} foreign key(s) reference {fq}",
                    description=f"Inbound FK dependencies on '{fq}': {', '.join(obj.inboundForeignKeys)}.",
                    mitigation="Remove or re-point child foreign-key constraints before dropping this table.",
                    scoreImpact=15,
                )
            )

    return SchemaImpact(
        hasSnapshot=True,
        impactedTables=list(impacted_map.values()),
        impactedViews=sorted(impacted_views),
        addedTables=sorted(set(added_tables)),
        droppedTables=sorted(set(dropped_tables)),
        modifiedTables=sorted(modified_tables),
        dependentTables=sorted(dependent_tables),
    )


def evaluate_app_compatibility(
    changes: list[ChangeRecord],
    snippets: list[AppCodeSnippet],
    findings: list[Finding],
) -> AppCompatibility:
    if not snippets:
        return AppCompatibility(hasCodeContext=False)

    symbols: list[tuple[str, str]] = []
    for c in changes:
        if c.change_type == "DROPPED":
            symbols.append((c.table, f"Table '{c.table}' is dropped ({c.reason})."))
        for col in c.columns_affected:
            if col:
                symbols.append((col, f"Column '{c.table}.{col}' is changed ({c.reason})."))

    matches: list[AppCompatibilityMatch] = []
    seen: set[tuple[str, int, str]] = set()

    for sym, reason in symbols:
        if len(sym) < 2:
            continue
        pattern = re.compile(rf"\b{re.escape(sym)}\b", re.IGNORECASE)
        for snip in snippets:
            for line_no, line in enumerate(snip.content.splitlines(), start=1):
                if pattern.search(line):
                    key = (snip.filename, line_no, sym.lower())
                    if key in seen:
                        continue
                    seen.add(key)
                    matches.append(
                        AppCompatibilityMatch(
                            filename=snip.filename,
                            lineNumber=line_no,
                            symbol=sym,
                            reason=reason,
                            excerpt=line.strip()[:220],
                            source="DETERMINISTIC",
                        )
                    )
                    if len(matches) >= 50:
                        break
            if len(matches) >= 50:
                break

    if matches:
        unique_syms = sorted({m.symbol for m in matches})
        findings.append(
            Finding(
                ruleCode="APP_CODE_REFERENCE_MATCH",
                category="APP_COMPAT",
                severity="HIGH",
                source="DETERMINISTIC",
                affectedObject=", ".join(unique_syms[:5]),
                title=f"Submitted app code references {len(unique_syms)} modified schema symbol(s)",
                description=(
                    f"Detected {len(matches)} reference(s) across submitted code snippets to changed symbols: "
                    f"{', '.join(unique_syms[:10])}."
                ),
                mitigation="Update affected queries, ORM entities, and API contracts before deploying destructive DDL.",
                scoreImpact=min(20, 8 + 4 * len(unique_syms)),
            )
        )

    return AppCompatibility(hasCodeContext=True, matches=matches)
