from __future__ import annotations

import re
from dataclasses import dataclass, field
from typing import Any

from pglast import ast, enums

from app.analyzer.parser import ParsedStatement
from app.models.schemas import Finding, StatementSummary

VOLATILE_DEFAULT_PATTERN = re.compile(
    r"\b(random|uuid_generate_v\d|gen_random_uuid|clock_timestamp|timeofday|nextval)\s*\(",
    re.IGNORECASE,
)

LOCK_RANK = {
    "NONE": 0,
    "ACCESS SHARE": 1,
    "ROW SHARE": 2,
    "ROW EXCLUSIVE": 3,
    "SHARE UPDATE EXCLUSIVE": 4,
    "SHARE": 5,
    "SHARE ROW EXCLUSIVE": 6,
    "EXCLUSIVE": 7,
    "ACCESS EXCLUSIVE": 8,
}


@dataclass
class ChangeRecord:
    schema: str
    table: str
    change_type: str  # DROPPED | MODIFIED | ADDED
    columns_affected: list[str] = field(default_factory=list)
    reason: str = ""


@dataclass
class RuleAnalysisOutput:
    findings: list[Finding] = field(default_factory=list)
    statements: list[StatementSummary] = field(default_factory=list)
    changes: list[ChangeRecord] = field(default_factory=list)
    has_lock_timeout: bool = False
    has_statement_timeout: bool = False
    has_non_transactional_ddl: bool = False
    has_table_rewrite: bool = False
    highest_lock_level: str = "NONE"


def _range_var_name(rv: ast.RangeVar | None) -> tuple[str, str]:
    if rv is None:
        return "public", ""
    schema = rv.schemaname or "public"
    name = rv.relname or ""
    return schema, name


def _fmt_obj(schema: str, name: str) -> str:
    return f"{schema}.{name}" if schema else name


def _extract_drop_object_name(obj: Any) -> tuple[str, str]:
    if isinstance(obj, (tuple, list)):
        parts = [it.sval for it in obj if hasattr(it, "sval") and it.sval]
        if len(parts) >= 2:
            return parts[-2], parts[-1]
        if len(parts) == 1:
            return "public", parts[0]
    elif hasattr(obj, "sval") and obj.sval:
        return "public", obj.sval
    return "public", ""


def _type_name_str(type_name: ast.TypeName | None) -> str:
    if type_name is None or not type_name.names:
        return ""
    parts = [n.sval for n in type_name.names if hasattr(n, "sval") and n.sval]
    # Strip pg_catalog prefix for cleaner comparisons
    if len(parts) >= 2 and parts[0] == "pg_catalog":
        parts = parts[1:]
    base = ".".join(parts).lower()
    if type_name.typmods:
        mods = []
        for m in type_name.typmods:
            if isinstance(m, ast.A_Const) and isinstance(m.val, ast.Integer):
                mods.append(str(m.val.ival))
        if mods:
            return f"{base}({','.join(mods)})"
    return base


def _truncate_sql(sql: str, limit: int = 240) -> str:
    clean = " ".join(sql.split())
    return clean if len(clean) <= limit else clean[: limit - 3] + "..."


def _bump_lock(current: str, candidate: str) -> str:
    return candidate if LOCK_RANK.get(candidate, 0) > LOCK_RANK.get(current, 0) else current


def _is_cascade(behavior: Any) -> bool:
    return behavior == enums.DropBehavior.DROP_CASCADE


def _has_not_valid(constraint: ast.Constraint) -> bool:
    return bool(getattr(constraint, "skip_validation", False)) or not bool(getattr(constraint, "initially_valid", True))


def analyze_statements(statements: list[ParsedStatement]) -> RuleAnalysisOutput:
    out = RuleAnalysisOutput()
    has_explicit_tx = False
    non_tx_indices: list[int] = []
    dropped_columns: list[tuple[str, str, int]] = []
    data_mutation_tables: set[str] = set()
    ddl_added_cols: set[tuple[str, str]] = set()
    created_indexes_on: set[tuple[str, str]] = set()
    fk_candidates: list[tuple[str, str, str, int, int, str]] = []
    needs_lock_timeout_line: tuple[int, int, str] | None = None

    for ps in statements:
        node = ps.node
        stmt_type = ps.node_type
        lock_level = "NONE"
        rewrites = False
        non_tx = False
        targets: list[str] = []
        evidence = _truncate_sql(ps.sql)

        if isinstance(node, ast.VariableSetStmt):
            name = (node.name or "").lower()
            if name == "lock_timeout":
                out.has_lock_timeout = True
            elif name == "statement_timeout":
                out.has_statement_timeout = True

        elif isinstance(node, ast.TransactionStmt):
            if node.kind in (enums.TransactionStmtKind.TRANS_STMT_BEGIN, enums.TransactionStmtKind.TRANS_STMT_START):
                has_explicit_tx = True

        elif isinstance(node, ast.DropStmt):
            is_table = node.removeType == enums.ObjectType.OBJECT_TABLE
            is_index = node.removeType == enums.ObjectType.OBJECT_INDEX
            is_concurrent = bool(getattr(node, "concurrent", False))
            cascade = _is_cascade(node.behavior)

            for obj in node.objects or ():
                schema, name = _extract_drop_object_name(obj)
                fq = _fmt_obj(schema, name) if name else "unknown"
                targets.append(fq)

                if is_table:
                    lock_level = _bump_lock(lock_level, "ACCESS EXCLUSIVE")
                    out.changes.append(ChangeRecord(schema, name, "DROPPED", reason="DROP TABLE"))
                    out.findings.append(
                        Finding(
                            ruleCode="DROP_TABLE",
                            category="DESTRUCTIVE",
                            severity="CRITICAL",
                            source="DETERMINISTIC",
                            lineStart=ps.line_start,
                            lineEnd=ps.line_end,
                            affectedObject=fq,
                            title=f"Drops table {fq}",
                            description=(
                                f"DROP TABLE permanently deletes table '{fq}' and all its data, indexes, "
                                "and constraints. Any running application version reading or writing this table will fail."
                            ),
                            evidenceSql=evidence,
                            mitigation=(
                                "Stop all reads/writes first, archive or snapshot data, rename/deprecate in one release, "
                                "and only drop the table in a follow-up migration after confirming zero traffic."
                            ),
                            scoreImpact=45,
                        )
                    )
                elif is_index:
                    if is_concurrent:
                        lock_level = _bump_lock(lock_level, "SHARE UPDATE EXCLUSIVE")
                        non_tx = True
                        non_tx_indices.append(ps.index)
                        out.has_non_transactional_ddl = True
                    else:
                        lock_level = _bump_lock(lock_level, "ACCESS EXCLUSIVE")
                        out.findings.append(
                            Finding(
                                ruleCode="DROP_INDEX_NOT_CONCURRENT",
                                category="LOCKING",
                                severity="MEDIUM",
                                source="DETERMINISTIC",
                                lineStart=ps.line_start,
                                lineEnd=ps.line_end,
                                affectedObject=fq,
                                title=f"DROP INDEX without CONCURRENTLY on {fq}",
                                description=(
                                    f"Dropping index '{fq}' without CONCURRENTLY acquires ACCESS EXCLUSIVE lock, "
                                    "blocking both reads and writes until complete."
                                ),
                                evidenceSql=evidence,
                                mitigation="Use DROP INDEX CONCURRENTLY in its own migration outside a transaction block.",
                                scoreImpact=12,
                            )
                        )
                elif node.removeType in (enums.ObjectType.OBJECT_VIEW, enums.ObjectType.OBJECT_MATVIEW):
                    lock_level = _bump_lock(lock_level, "ACCESS EXCLUSIVE")
                    out.findings.append(
                        Finding(
                            ruleCode="DROP_VIEW",
                            category="DESTRUCTIVE",
                            severity="HIGH",
                            source="DETERMINISTIC",
                            lineStart=ps.line_start,
                            lineEnd=ps.line_end,
                            affectedObject=fq,
                            title=f"Drops view {fq}",
                            description=f"Dropping view '{fq}' will break queries and reporting jobs that depend on it.",
                            evidenceSql=evidence,
                            mitigation="Verify no queries, dashboards, or downstream views depend on this view before dropping.",
                            scoreImpact=20,
                        )
                    )

                if cascade:
                    out.findings.append(
                        Finding(
                            ruleCode="DESTRUCTIVE_CASCADE",
                            category="DESTRUCTIVE",
                            severity="CRITICAL",
                            source="DETERMINISTIC",
                            lineStart=ps.line_start,
                            lineEnd=ps.line_end,
                            affectedObject=fq,
                            title=f"DROP ... CASCADE on {fq}",
                            description=(
                                "CASCADE silently drops dependent foreign keys, views, triggers, or functions without "
                                "explicitly listing them in the migration script."
                            ),
                            evidenceSql=evidence,
                            mitigation="Remove CASCADE and explicitly drop or migrate each dependent object.",
                            scoreImpact=25,
                        )
                    )

        elif isinstance(node, ast.TruncateStmt):
            lock_level = "ACCESS EXCLUSIVE"
            for rv in node.relations or ():
                if isinstance(rv, ast.RangeVar):
                    schema, name = _range_var_name(rv)
                    fq = _fmt_obj(schema, name)
                    targets.append(fq)
                    out.changes.append(ChangeRecord(schema, name, "MODIFIED", reason="TRUNCATE"))
                    out.findings.append(
                        Finding(
                            ruleCode="TRUNCATE_TABLE",
                            category="DESTRUCTIVE",
                            severity="CRITICAL",
                            source="DETERMINISTIC",
                            lineStart=ps.line_start,
                            lineEnd=ps.line_end,
                            affectedObject=fq,
                            title=f"Truncates all rows in {fq}",
                            description=(
                                f"TRUNCATE removes every row in '{fq}' immediately under an ACCESS EXCLUSIVE lock. "
                                "Data cannot be recovered once committed without a backup."
                            ),
                            evidenceSql=evidence,
                            mitigation="Confirm this is intentional for a non-production database or take a verified backup first.",
                            scoreImpact=45,
                        )
                    )
            if _is_cascade(node.behavior):
                out.findings.append(
                    Finding(
                        ruleCode="DESTRUCTIVE_CASCADE",
                        category="DESTRUCTIVE",
                        severity="CRITICAL",
                        source="DETERMINISTIC",
                        lineStart=ps.line_start,
                        lineEnd=ps.line_end,
                        affectedObject=", ".join(targets) or None,
                        title="TRUNCATE ... CASCADE wipes dependent tables",
                        description="CASCADE truncates every table with a foreign-key reference to the target table(s).",
                        evidenceSql=evidence,
                        mitigation="Avoid TRUNCATE ... CASCADE; delete explicitly with bounded WHERE clauses if needed.",
                        scoreImpact=25,
                    )
                )

        elif isinstance(node, ast.DeleteStmt):
            schema, name = _range_var_name(node.relation)
            fq = _fmt_obj(schema, name)
            targets.append(fq)
            lock_level = "ROW EXCLUSIVE"
            data_mutation_tables.add(fq)
            if node.whereClause is None:
                out.findings.append(
                    Finding(
                        ruleCode="DELETE_WITHOUT_WHERE",
                        category="DESTRUCTIVE",
                        severity="CRITICAL",
                        source="DETERMINISTIC",
                        lineStart=ps.line_start,
                        lineEnd=ps.line_end,
                        affectedObject=fq,
                        title=f"Unconditional DELETE on {fq}",
                        description=f"DELETE on '{fq}' has no WHERE clause and will delete every row in the table.",
                        evidenceSql=evidence,
                        mitigation="Add an explicit WHERE filter and run large deletes in small batched transactions.",
                        scoreImpact=45,
                    )
                )
            else:
                out.findings.append(
                    Finding(
                        ruleCode="DATA_DELETE_DML",
                        category="REVERSIBILITY",
                        severity="MEDIUM",
                        source="DETERMINISTIC",
                        lineStart=ps.line_start,
                        lineEnd=ps.line_end,
                        affectedObject=fq,
                        title=f"DELETE data mutation in migration on {fq}",
                        description="DML deletes inside schema migrations are hard to reverse and can cause bloat or replication lag.",
                        evidenceSql=evidence,
                        mitigation="Batch large deletes outside DDL transactions and ensure deleted data is backed up if needed.",
                        scoreImpact=8,
                    )
                )

        elif isinstance(node, ast.UpdateStmt):
            schema, name = _range_var_name(node.relation)
            fq = _fmt_obj(schema, name)
            targets.append(fq)
            lock_level = "ROW EXCLUSIVE"
            data_mutation_tables.add(fq)
            if node.whereClause is None:
                out.findings.append(
                    Finding(
                        ruleCode="UPDATE_WITHOUT_WHERE",
                        category="DESTRUCTIVE",
                        severity="CRITICAL",
                        source="DETERMINISTIC",
                        lineStart=ps.line_start,
                        lineEnd=ps.line_end,
                        affectedObject=fq,
                        title=f"Unconditional UPDATE on {fq}",
                        description=(
                            f"UPDATE on '{fq}' has no WHERE clause and rewrites every row in the table, "
                            "causing heavy WAL/bloat, row-lock contention, and potential data corruption."
                        ),
                        evidenceSql=evidence,
                        mitigation="Add a scoped WHERE predicate and perform large backfills in small batches.",
                        scoreImpact=40,
                    )
                )

        elif isinstance(node, ast.RenameStmt):
            schema, name = _range_var_name(node.relation)
            fq = _fmt_obj(schema, name)
            targets.append(fq)
            lock_level = "ACCESS EXCLUSIVE"
            if needs_lock_timeout_line is None:
                needs_lock_timeout_line = (ps.line_start, ps.line_end, fq)
            old_col = getattr(node, "subname", None)
            new_name = getattr(node, "newname", None)
            affected = f"{fq}.{old_col}" if old_col else fq
            cols = [old_col] if old_col else []
            out.changes.append(ChangeRecord(schema, name, "MODIFIED", cols, f"RENAME to {new_name}"))
            out.findings.append(
                Finding(
                    ruleCode="RENAME_TABLE_OR_COLUMN",
                    category="APP_COMPAT",
                    severity="HIGH",
                    source="DETERMINISTIC",
                    lineStart=ps.line_start,
                    lineEnd=ps.line_end,
                    affectedObject=affected,
                    title=f"Renames {affected} to {new_name}",
                    description=(
                        f"Renaming '{affected}' immediately breaks running application queries, ORM mappings, "
                        "and downstream consumers referencing the old name during rolling deployments."
                    ),
                    evidenceSql=evidence,
                    mitigation="Use expand-and-contract: add new column/table, dual-write, backfill, switch reads, then drop old.",
                    scoreImpact=20,
                )
            )

        elif isinstance(node, ast.CreateStmt):
            schema, name = _range_var_name(node.relation)
            fq = _fmt_obj(schema, name)
            targets.append(fq)
            out.changes.append(ChangeRecord(schema, name, "ADDED", reason="CREATE TABLE"))
            # Check inline FK constraints for indexing hints
            for elt in node.tableElts or ():
                if isinstance(elt, ast.ColumnDef):
                    col_name = elt.colname or ""
                    for con in elt.constraints or ():
                        if isinstance(con, ast.Constraint) and con.contype == enums.ConstrType.CONSTR_FOREIGN:
                            fk_candidates.append((schema, name, col_name, ps.line_start, ps.line_end, evidence))
                elif isinstance(elt, ast.Constraint) and elt.contype == enums.ConstrType.CONSTR_FOREIGN:
                    if elt.fk_attrs:
                        first_col = elt.fk_attrs[0].sval if hasattr(elt.fk_attrs[0], "sval") else ""
                        if first_col:
                            fk_candidates.append((schema, name, first_col, ps.line_start, ps.line_end, evidence))

        elif isinstance(node, ast.IndexStmt):
            schema, name = _range_var_name(node.relation)
            fq = _fmt_obj(schema, name)
            targets.append(fq)
            is_concurrent = bool(getattr(node, "concurrent", False))
            # Track indexed leading column
            if node.indexParams:
                first_param = node.indexParams[0]
                if isinstance(first_param, ast.IndexElem) and first_param.name:
                    created_indexes_on.add((fq.lower(), first_param.name.lower()))
            if is_concurrent:
                lock_level = _bump_lock(lock_level, "SHARE UPDATE EXCLUSIVE")
                non_tx = True
                non_tx_indices.append(ps.index)
                out.has_non_transactional_ddl = True
            else:
                lock_level = _bump_lock(lock_level, "SHARE")
                if needs_lock_timeout_line is None:
                    needs_lock_timeout_line = (ps.line_start, ps.line_end, fq)
                out.findings.append(
                    Finding(
                        ruleCode="CREATE_INDEX_NOT_CONCURRENT",
                        category="LOCKING",
                        severity="HIGH",
                        source="DETERMINISTIC",
                        lineStart=ps.line_start,
                        lineEnd=ps.line_end,
                        affectedObject=fq,
                        title=f"CREATE INDEX without CONCURRENTLY on {fq}",
                        description=(
                            f"Non-concurrent index build on '{fq}' acquires a SHARE lock, blocking all INSERT, "
                            "UPDATE, and DELETE traffic for the duration of the build."
                        ),
                        evidenceSql=evidence,
                        mitigation="Use CREATE INDEX CONCURRENTLY outside a transaction block (split into its own migration file).",
                        scoreImpact=18,
                    )
                )

        elif isinstance(node, ast.AlterEnumStmt):
            non_tx = True
            non_tx_indices.append(ps.index)
            out.has_non_transactional_ddl = True
            out.findings.append(
                Finding(
                    ruleCode="ALTER_ENUM_VALUE",
                    category="REVERSIBILITY",
                    severity="MEDIUM",
                    source="DETERMINISTIC",
                    lineStart=ps.line_start,
                    lineEnd=ps.line_end,
                    affectedObject=None,
                    title="ALTER TYPE ... ADD VALUE is hard to reverse",
                    description="PostgreSQL enum values cannot be removed cleanly with a single rollback statement.",
                    evidenceSql=evidence,
                    mitigation="Consider a lookup table or CHECK constraint if enum values evolve frequently.",
                    scoreImpact=8,
                )
            )

        elif isinstance(node, ast.AlterTableStmt):
            schema, name = _range_var_name(node.relation)
            fq = _fmt_obj(schema, name)
            targets.append(fq)
            lock_level = _bump_lock(lock_level, "ACCESS EXCLUSIVE")
            if needs_lock_timeout_line is None:
                needs_lock_timeout_line = (ps.line_start, ps.line_end, fq)

            for cmd in node.cmds or ():
                if not isinstance(cmd, ast.AlterTableCmd):
                    continue
                subtype = cmd.subtype

                if subtype == enums.AlterTableType.AT_DropColumn:
                    col = cmd.name or ""
                    out.changes.append(ChangeRecord(schema, name, "MODIFIED", [col], "DROP COLUMN"))
                    dropped_columns.append((fq, col, ps.line_start))
                    out.findings.append(
                        Finding(
                            ruleCode="DROP_COLUMN",
                            category="DESTRUCTIVE",
                            severity="HIGH",
                            source="DETERMINISTIC",
                            lineStart=ps.line_start,
                            lineEnd=ps.line_end,
                            affectedObject=f"{fq}.{col}",
                            title=f"Drops column {fq}.{col}",
                            description=(
                                f"Dropping column '{col}' permanently loses its data and breaks running code "
                                "or SELECT * / ORM entity mappings that still expect it."
                            ),
                            evidenceSql=evidence,
                            mitigation="Remove all application references in a prior deploy before dropping the column.",
                            scoreImpact=28,
                        )
                    )
                    if _is_cascade(cmd.behavior):
                        out.findings.append(
                            Finding(
                                ruleCode="DESTRUCTIVE_CASCADE",
                                category="DESTRUCTIVE",
                                severity="CRITICAL",
                                source="DETERMINISTIC",
                                lineStart=ps.line_start,
                                lineEnd=ps.line_end,
                                affectedObject=f"{fq}.{col}",
                                title=f"DROP COLUMN ... CASCADE on {fq}.{col}",
                                description="CASCADE silently removes dependent views, constraints, and indexes.",
                                evidenceSql=evidence,
                                mitigation="Remove CASCADE and migrate dependent objects explicitly.",
                                scoreImpact=20,
                            )
                        )

                elif subtype == enums.AlterTableType.AT_AlterColumnType:
                    col = cmd.name or ""
                    col_def = cmd.def_ if isinstance(cmd.def_, ast.ColumnDef) else None
                    new_type = _type_name_str(col_def.typeName) if col_def else "new type"
                    out.changes.append(ChangeRecord(schema, name, "MODIFIED", [col], f"ALTER TYPE to {new_type}"))
                    rewrites = True
                    out.has_table_rewrite = True
                    out.findings.append(
                        Finding(
                            ruleCode="ALTER_COLUMN_TYPE_REWRITE",
                            category="LOCKING",
                            severity="HIGH",
                            source="DETERMINISTIC",
                            lineStart=ps.line_start,
                            lineEnd=ps.line_end,
                            affectedObject=f"{fq}.{col}",
                            title=f"Changes type of {fq}.{col} to {new_type}",
                            description=(
                                f"Changing the data type of '{fq}.{col}' typically triggers a full table rewrite "
                                "under an ACCESS EXCLUSIVE lock, blocking all reads and writes."
                            ),
                            evidenceSql=evidence,
                            mitigation=(
                                "For incompatible or narrowing conversions, add a new column, dual-write, backfill in batches, "
                                "switch reads, and drop the old column later. Verify if this is a metadata-only widening (e.g. varchar -> text)."
                            ),
                            scoreImpact=22,
                        )
                    )

                elif subtype == enums.AlterTableType.AT_SetNotNull:
                    col = cmd.name or ""
                    out.changes.append(ChangeRecord(schema, name, "MODIFIED", [col], "SET NOT NULL"))
                    out.findings.append(
                        Finding(
                            ruleCode="SET_NOT_NULL_BLOCKING",
                            category="LOCKING",
                            severity="HIGH",
                            source="DETERMINISTIC",
                            lineStart=ps.line_start,
                            lineEnd=ps.line_end,
                            affectedObject=f"{fq}.{col}",
                            title=f"SET NOT NULL on {fq}.{col} may block traffic",
                            description=(
                                f"Without a validated CHECK ({col} IS NOT NULL) constraint, SET NOT NULL performs a "
                                "full table scan while holding an ACCESS EXCLUSIVE lock and fails if any NULL row exists."
                            ),
                            evidenceSql=evidence,
                            mitigation=(
                                f"1) Backfill NULLs in batches. 2) Add CHECK ({col} IS NOT NULL) NOT VALID. "
                                "3) VALIDATE CONSTRAINT in a separate step. 4) Then SET NOT NULL (instant on PG12+)."
                            ),
                            scoreImpact=18,
                        )
                    )

                elif subtype == enums.AlterTableType.AT_AddColumn and isinstance(cmd.def_, ast.ColumnDef):
                    col_def = cmd.def_
                    col = col_def.colname or ""
                    ddl_added_cols.add((fq.lower(), col.lower()))
                    out.changes.append(ChangeRecord(schema, name, "MODIFIED", [col], "ADD COLUMN"))
                    has_not_null = False
                    default_expr = ""
                    has_default = False
                    for con in col_def.constraints or ():
                        if isinstance(con, ast.Constraint):
                            if con.contype == enums.ConstrType.CONSTR_NOTNULL:
                                has_not_null = True
                            elif con.contype == enums.ConstrType.CONSTR_DEFAULT:
                                has_default = True
                                default_expr = ps.sql
                            elif con.contype == enums.ConstrType.CONSTR_FOREIGN:
                                fk_candidates.append((schema, name, col, ps.line_start, ps.line_end, evidence))

                    if has_not_null and not has_default:
                        out.findings.append(
                            Finding(
                                ruleCode="ADD_COLUMN_NOT_NULL_NO_DEFAULT",
                                category="APP_COMPAT",
                                severity="HIGH",
                                source="DETERMINISTIC",
                                lineStart=ps.line_start,
                                lineEnd=ps.line_end,
                                affectedObject=f"{fq}.{col}",
                                title=f"Adds NOT NULL column {fq}.{col} without DEFAULT",
                                description=(
                                    "Adding a NOT NULL column with no DEFAULT fails on non-empty tables and immediately "
                                    "breaks older app instances whose INSERT statements omit this column."
                                ),
                                evidenceSql=evidence,
                                mitigation="Add the column as nullable first, backfill values, update app inserts, then enforce NOT NULL safely.",
                                scoreImpact=20,
                            )
                        )
                    elif has_default and VOLATILE_DEFAULT_PATTERN.search(default_expr):
                        rewrites = True
                        out.has_table_rewrite = True
                        out.findings.append(
                            Finding(
                                ruleCode="ADD_COLUMN_VOLATILE_DEFAULT",
                                category="LOCKING",
                                severity="MEDIUM",
                                source="DETERMINISTIC",
                                lineStart=ps.line_start,
                                lineEnd=ps.line_end,
                                affectedObject=f"{fq}.{col}",
                                title=f"Volatile DEFAULT on {fq}.{col} rewrites table",
                                description=(
                                    "Unlike constant defaults (fast since PG11), volatile defaults (e.g. random(), uuid_generate_v4(), "
                                    "clock_timestamp()) force PostgreSQL to rewrite every existing row under ACCESS EXCLUSIVE lock."
                                ),
                                evidenceSql=evidence,
                                mitigation="Add the column nullable with no default, backfill in batches, then attach the default for new rows.",
                                scoreImpact=14,
                            )
                        )

                elif subtype == enums.AlterTableType.AT_AddConstraint and isinstance(cmd.def_, ast.Constraint):
                    con = cmd.def_
                    if con.contype == enums.ConstrType.CONSTR_FOREIGN:
                        if con.fk_attrs and hasattr(con.fk_attrs[0], "sval"):
                            fk_candidates.append((schema, name, con.fk_attrs[0].sval, ps.line_start, ps.line_end, evidence))
                        if not _has_not_valid(con):
                            out.findings.append(
                                Finding(
                                    ruleCode="ADD_CONSTRAINT_IMMEDIATE_VALIDATE",
                                    category="LOCKING",
                                    severity="HIGH",
                                    source="DETERMINISTIC",
                                    lineStart=ps.line_start,
                                    lineEnd=ps.line_end,
                                    affectedObject=fq,
                                    title=f"FOREIGN KEY added without NOT VALID on {fq}",
                                    description=(
                                        "Validating a new foreign key inline scans the whole table under a lock blocking writes "
                                        "on both the referencing and referenced tables."
                                    ),
                                    evidenceSql=evidence,
                                    mitigation="Add the constraint with NOT VALID first, then run ALTER TABLE ... VALIDATE CONSTRAINT separately.",
                                    scoreImpact=16,
                                )
                            )
                    elif con.contype == enums.ConstrType.CONSTR_CHECK and not _has_not_valid(con):
                        out.findings.append(
                            Finding(
                                ruleCode="ADD_CONSTRAINT_IMMEDIATE_VALIDATE",
                                category="LOCKING",
                                severity="MEDIUM",
                                source="DETERMINISTIC",
                                lineStart=ps.line_start,
                                lineEnd=ps.line_end,
                                affectedObject=fq,
                                title=f"CHECK constraint added without NOT VALID on {fq}",
                                description="Validating a CHECK constraint inline holds ACCESS EXCLUSIVE lock while scanning all rows.",
                                evidenceSql=evidence,
                                mitigation="Add the CHECK constraint with NOT VALID, then run VALIDATE CONSTRAINT in a second step.",
                                scoreImpact=12,
                            )
                        )
                    elif con.contype == enums.ConstrType.CONSTR_UNIQUE:
                        out.findings.append(
                            Finding(
                                ruleCode="ADD_UNIQUE_CONSTRAINT_LOCK",
                                category="LOCKING",
                                severity="MEDIUM",
                                source="DETERMINISTIC",
                                lineStart=ps.line_start,
                                lineEnd=ps.line_end,
                                affectedObject=fq,
                                title=f"UNIQUE constraint builds blocking index on {fq}",
                                description="Adding UNIQUE directly creates a backing index non-concurrently under ACCESS EXCLUSIVE lock.",
                                evidenceSql=evidence,
                                mitigation="Create a UNIQUE INDEX CONCURRENTLY first, then attach it with ADD CONSTRAINT ... UNIQUE USING INDEX.",
                                scoreImpact=14,
                            )
                        )

        elif isinstance(node, ast.DoStmt):
            out.findings.append(
                Finding(
                    ruleCode="UNPARSEABLE_DYNAMIC_SQL",
                    category="REVERSIBILITY",
                    severity="MEDIUM",
                    source="DETERMINISTIC",
                    lineStart=ps.line_start,
                    lineEnd=ps.line_end,
                    affectedObject="DO block",
                    title="PL/pgSQL DO block requires manual review",
                    description="Dynamic SQL inside DO $$ ... $$ blocks cannot be fully verified statically by the AST analyzer.",
                    evidenceSql=evidence,
                    mitigation="Inspect the procedural block manually or decompose into plain SQL statements.",
                    scoreImpact=12,
                )
            )

        out.highest_lock_level = _bump_lock(out.highest_lock_level, lock_level)
        out.statements.append(
            StatementSummary(
                index=ps.index,
                statementType=stmt_type,
                lineStart=ps.line_start,
                lineEnd=ps.line_end,
                targetObjects=targets,
                lockLevel=lock_level,
                rewritesTable=rewrites,
                nonTransactional=non_tx,
                snippet=evidence,
            )
        )

    # Cross-statement checks
    if non_tx_indices and (len(statements) > 1 or has_explicit_tx):
        out.findings.append(
            Finding(
                ruleCode="NON_TRANSACTIONAL_DDL_MIX",
                category="ORDERING",
                severity="HIGH",
                source="DETERMINISTIC",
                lineStart=statements[non_tx_indices[0]].line_start,
                lineEnd=statements[non_tx_indices[0]].line_end,
                affectedObject="migration transaction",
                title="Non-transactional DDL mixed with transaction or other statements",
                description=(
                    "Statements like CREATE/DROP INDEX CONCURRENTLY or ALTER TYPE ... ADD VALUE cannot run inside "
                    "a transaction block. Many migration runners wrap multi-statement files in a transaction, causing failure."
                ),
                evidenceSql=_truncate_sql(statements[non_tx_indices[0]].sql),
                mitigation="Isolate each CONCURRENTLY or enum statement into its own non-transactional migration file.",
                scoreImpact=15,
            )
        )

    if needs_lock_timeout_line and not out.has_lock_timeout:
        l_start, l_end, fq = needs_lock_timeout_line
        out.findings.append(
            Finding(
                ruleCode="LOCK_DANGER_NO_TIMEOUT",
                category="LOCKING",
                severity="LOW",
                source="DETERMINISTIC",
                lineStart=l_start,
                lineEnd=l_end,
                affectedObject=fq,
                title="Locking DDL has no SET lock_timeout",
                description=(
                    "Without SET lock_timeout, an ALTER TABLE or index build waiting behind a long query can "
                    "form a lock queue that blocks all incoming application traffic."
                ),
                evidenceSql=None,
                mitigation="Prefix the migration with e.g. SET lock_timeout = '3s'; and retry safely if timed out.",
                scoreImpact=5,
            )
        )

    # Foreign key index hint (checks if index is created in same script; snapshot check runs in impact.py)
    for schema, table, col, l_start, l_end, ev in fk_candidates:
        fq = _fmt_obj(schema, table)
        if (fq.lower(), col.lower()) not in created_indexes_on:
            out.findings.append(
                Finding(
                    ruleCode="UNINDEXED_FOREIGN_KEY",
                    category="PERFORMANCE",
                    severity="LOW",
                    source="DETERMINISTIC",
                    lineStart=l_start,
                    lineEnd=l_end,
                    affectedObject=f"{fq}.{col}",
                    title=f"Verify index exists for foreign key column {fq}.{col}",
                    description=(
                        f"PostgreSQL does not automatically index foreign-key columns. Missing indexes on '{fq}.{col}' "
                        "cause sequential scans during parent DELETE/UPDATE checks and JOINs."
                    ),
                    evidenceSql=ev,
                    mitigation=f"Ensure an index covers ({col}) on {fq} (use CREATE INDEX CONCURRENTLY on existing tables).",
                    scoreImpact=5,
                )
            )

    # Unsafe ordering: data mutation + drop column on same table in one migration
    for fq, col, line in dropped_columns:
        if fq in data_mutation_tables:
            out.findings.append(
                Finding(
                    ruleCode="UNSAFE_MIGRATION_ORDERING",
                    category="ORDERING",
                    severity="MEDIUM",
                    source="DETERMINISTIC",
                    lineStart=line,
                    lineEnd=line,
                    affectedObject=f"{fq}.{col}",
                    title=f"Mixes data mutation and DROP COLUMN on {fq}",
                    description=(
                        "Combining DML updates/deletes and destructive schema removal in the same migration makes "
                        "partial failures and rollbacks harder to reason about."
                    ),
                    evidenceSql=None,
                    mitigation="Split data backfill, application cutover, and destructive DDL into separate sequential migrations.",
                    scoreImpact=8,
                )
            )

    return out
