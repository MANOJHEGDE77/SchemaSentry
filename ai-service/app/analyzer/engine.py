from __future__ import annotations

from typing import Any

from app.analyzer.impact import evaluate_app_compatibility, evaluate_schema_impact
from app.analyzer.parser import parse_sql_statements
from app.analyzer.rules import analyze_statements
from app.analyzer.scorer import compute_deterministic_score
from app.core.config import Settings
from app.models.schemas import (
    AppCodeSnippet,
    AppCompatibility,
    Finding,
    LockAnalysis,
    SaferRecommendation,
    SchemaImpact,
    ValidateSqlResponse,
)


def run_deterministic_analysis(
    sql_content: str,
    schema_snapshot: dict[str, Any] | None,
    app_code_snippets: list[AppCodeSnippet],
    settings: Settings,
) -> ValidateSqlResponse:
    """Single deterministic engine used for live validation, full analysis, and AI SQL re-validation."""
    parsed = parse_sql_statements(sql_content)
    if not parsed.valid:
        syntax_finding = Finding(
            ruleCode="SYNTAX_ERROR",
            category="SYNTAX",
            severity="CRITICAL",
            source="DETERMINISTIC",
            lineStart=parsed.error_line,
            lineEnd=parsed.error_line,
            affectedObject=None,
            title="PostgreSQL SQL syntax error",
            description=parsed.error_message or "SQL could not be parsed by PostgreSQL libpg_query.",
            evidenceSql=None,
            mitigation="Fix the SQL syntax error before running risk analysis or applying the migration.",
            scoreImpact=100,
        )
        score, severity, cat_scores, has_crit = compute_deterministic_score([syntax_finding], settings)
        return ValidateSqlResponse(
            valid=False,
            syntaxError=parsed.error_message,
            syntaxErrorLine=parsed.error_line,
            deterministicScore=score,
            severity=severity,
            hasCriticalDestructive=has_crit,
            findings=[syntax_finding],
            lockAnalysis=LockAnalysis(
                highestLockLevel="NONE",
                hasTableRewrite=False,
                hasNonTransactionalDdl=False,
                hasLockTimeout=False,
                hasStatementTimeout=False,
            ),
            schemaImpact=SchemaImpact(hasSnapshot=schema_snapshot is not None),
            appCompatibility=AppCompatibility(hasCodeContext=bool(app_code_snippets)),
            categoryScores=cat_scores,
            rulesetVersion=settings.ruleset_version,
        )

    rule_out = analyze_statements(parsed.statements)
    schema_impact = evaluate_schema_impact(rule_out.changes, schema_snapshot, rule_out.findings)
    app_compat = evaluate_app_compatibility(rule_out.changes, app_code_snippets, rule_out.findings)

    score, severity, cat_scores, has_crit = compute_deterministic_score(rule_out.findings, settings)
    lock_analysis = LockAnalysis(
        highestLockLevel=rule_out.highest_lock_level,
        hasTableRewrite=rule_out.has_table_rewrite,
        hasNonTransactionalDdl=rule_out.has_non_transactional_ddl,
        hasLockTimeout=rule_out.has_lock_timeout,
        hasStatementTimeout=rule_out.has_statement_timeout,
        statements=rule_out.statements,
    )

    return ValidateSqlResponse(
        valid=True,
        deterministicScore=score,
        severity=severity,
        hasCriticalDestructive=has_crit,
        findings=rule_out.findings,
        lockAnalysis=lock_analysis,
        schemaImpact=schema_impact,
        appCompatibility=app_compat,
        categoryScores=cat_scores,
        rulesetVersion=settings.ruleset_version,
    )


def revalidate_recommendation(
    rec: SaferRecommendation,
    original_score: int,
    schema_snapshot: dict[str, Any] | None,
    app_code_snippets: list[AppCodeSnippet],
    settings: Settings,
) -> SaferRecommendation:
    """Re-parse and re-score AI-generated SQL through the exact same deterministic analyzer."""
    check = run_deterministic_analysis(rec.recommendedSql, schema_snapshot, app_code_snippets, settings)
    if not check.valid:
        rec.reanalysisScore = 100
        rec.reanalysisSeverity = "CRITICAL"
        rec.revalidationPassed = False
        rec.revalidationMessage = f"Invalid PostgreSQL syntax in AI suggestion: {check.syntaxError}"
        return rec

    rec.reanalysisScore = check.deterministicScore
    rec.reanalysisSeverity = check.severity
    if check.deterministicScore < original_score:
        rec.revalidationPassed = True
        rec.revalidationMessage = (
            f"Verified by pglast analyzer: risk reduced from {original_score} to {check.deterministicScore} "
            f"({check.severity})."
        )
    elif check.deterministicScore == original_score and check.deterministicScore <= settings.medium_threshold:
        rec.revalidationPassed = True
        rec.revalidationMessage = f"Verified valid SQL ({check.deterministicScore} {check.severity})."
    else:
        rec.revalidationPassed = False
        rec.revalidationMessage = (
            f"Caution: re-analysis scored {check.deterministicScore} ({check.severity}), "
            f"not lower than original ({original_score}). Review manually before use."
        )
    return rec
