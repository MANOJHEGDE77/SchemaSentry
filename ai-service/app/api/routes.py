from __future__ import annotations

import time
from fastapi import APIRouter, Depends, HTTPException, status

from app.analyzer.engine import revalidate_recommendation, run_deterministic_analysis
from app.analyzer.parser import format_sql
from app.analyzer.scorer import apply_ai_adjustment
from app.core.config import load_settings
from app.core.security import verify_service_token
from app.llm.gemini_client import generate_ai_analysis
from app.models.schemas import (
    AnalyzeRequest,
    AnalyzeResponse,
    Finding,
    FormatSqlRequest,
    FormatSqlResponse,
    SaferRecommendation,
    ValidateSqlRequest,
    ValidateSqlResponse,
)

router = APIRouter()


@router.get("/health")
def health() -> dict[str, str]:
    settings = load_settings()
    gemini_ready = bool(
        settings.gemini_api_key
        and "replace_with" not in settings.gemini_api_key.lower()
        and len(settings.gemini_api_key) >= 16
    )
    return {
        "status": "ok",
        "rulesetVersion": settings.ruleset_version,
        "geminiConfigured": str(gemini_ready).lower(),
        "geminiModel": settings.gemini_model,
    }


@router.post(
    "/internal/v1/validate-sql",
    response_model=ValidateSqlResponse,
    dependencies=[Depends(verify_service_token)],
)
def validate_sql(req: ValidateSqlRequest) -> ValidateSqlResponse:
    settings = load_settings()
    if len(req.sqlContent.encode("utf-8")) > settings.max_sql_bytes:
        raise HTTPException(status_code=status.HTTP_413_CONTENT_TOO_LARGE, detail="SQL payload exceeds limit.")
    return run_deterministic_analysis(req.sqlContent, req.schemaSnapshot, req.appCodeSnippets, settings)


@router.post(
    "/internal/v1/format-sql",
    response_model=FormatSqlResponse,
    dependencies=[Depends(verify_service_token)],
)
def format_sql_endpoint(req: FormatSqlRequest) -> FormatSqlResponse:
    try:
        return FormatSqlResponse(formattedSql=format_sql(req.sqlContent))
    except Exception as exc:
        raise HTTPException(status_code=status.HTTP_422_UNPROCESSABLE_CONTENT, detail=f"Cannot format invalid SQL: {exc}")


@router.post(
    "/internal/v1/analyze",
    response_model=AnalyzeResponse,
    dependencies=[Depends(verify_service_token)],
)
async def analyze_sql(req: AnalyzeRequest) -> AnalyzeResponse:
    start = time.perf_counter()
    settings = load_settings()
    if len(req.sqlContent.encode("utf-8")) > settings.max_sql_bytes:
        raise HTTPException(status_code=status.HTTP_413_CONTENT_TOO_LARGE, detail="SQL payload exceeds limit.")

    # Step 1-3: Single deterministic AST + rules + impact + base score engine
    det = run_deterministic_analysis(req.sqlContent, req.schemaSnapshot, req.appCodeSnippets, settings)
    findings = list(det.findings)
    recommendations: list[SaferRecommendation] = []
    ai_adjustment = 0
    final_score = det.deterministicScore
    final_severity = det.severity
    ai_status = "SKIPPED"
    model_version: str | None = None
    summary = _default_summary(det)
    execution_notes = _default_execution_notes(det)

    # Step 4-5: Gemini explanation & recommendations (skipped on syntax error or when disabled)
    if det.valid and req.options.includeAi:
        llm_out, model_version, ai_status = await generate_ai_analysis(
            req.migrationTitle, req.sqlContent, det, req.schemaSnapshot, req.appCodeSnippets, settings
        )
        if llm_out is not None:
            ai_adjustment, final_score, final_severity = apply_ai_adjustment(
                det.deterministicScore, llm_out.aiAdjustment, det.hasCriticalDestructive, settings
            )
            summary = llm_out.summaryExplanation
            if llm_out.executionNotes:
                execution_notes = llm_out.executionNotes
            if llm_out.appCompatibilityNotes:
                det.appCompatibility.aiNotes = llm_out.appCompatibilityNotes

            for note in llm_out.additionalFindings:
                findings.append(
                    Finding(
                        ruleCode="AI_CONTEXTUAL_RISK",
                        category="APP_COMPAT",
                        severity=note.severity,
                        source="AI",
                        affectedObject=note.affectedObject,
                        title=note.title,
                        description=note.description,
                        mitigation=note.mitigation,
                        scoreImpact=0,  # AI score contribution is strictly bounded in aiAdjustment
                    )
                )

            # Step 6: Deterministically re-validate every AI-generated safer SQL recommendation
            for rec in llm_out.recommendations:
                candidate = SaferRecommendation(
                    title=rec.title,
                    rationale=rec.rationale,
                    strategy=rec.strategy,
                    recommendedSql=rec.recommendedSql,
                    rollbackSql=rec.rollbackSql,
                )
                recommendations.append(
                    revalidate_recommendation(
                        candidate, det.deterministicScore, req.schemaSnapshot, req.appCodeSnippets, settings
                    )
                )

    duration_ms = int((time.perf_counter() - start) * 1000)
    return AnalyzeResponse(
        valid=det.valid,
        deterministicScore=det.deterministicScore,
        aiAdjustment=ai_adjustment,
        finalScore=final_score,
        severity=final_severity,
        aiProviderStatus=ai_status,
        summaryExplanation=summary,
        findings=findings,
        lockAnalysis=det.lockAnalysis,
        schemaImpact=det.schemaImpact,
        appCompatibility=det.appCompatibility,
        recommendations=recommendations,
        executionNotes=execution_notes,
        categoryScores=det.categoryScores,
        modelVersion=model_version,
        rulesetVersion=settings.ruleset_version,
        durationMs=duration_ms,
    )


def _default_summary(det: ValidateSqlResponse) -> str:
    if not det.valid:
        return f"SQL syntax error detected on line {det.syntaxErrorLine or '?'}: {det.syntaxError}"
    if not det.findings:
        return (
            f"Deterministic pglast analysis found no high-risk operations. "
            f"Risk score: {det.deterministicScore}/100 ({det.severity})."
        )
    return (
        f"Deterministic pglast analysis identified {len(det.findings)} finding(s) with a base risk score of "
        f"{det.deterministicScore}/100 ({det.severity}). Highest lock level: {det.lockAnalysis.highestLockLevel}."
    )


def _default_execution_notes(det: ValidateSqlResponse) -> str:
    notes = []
    if det.lockAnalysis.hasNonTransactionalDdl:
        notes.append("Contains non-transactional DDL: run outside BEGIN/COMMIT blocks.")
    if not det.lockAnalysis.hasLockTimeout and det.lockAnalysis.highestLockLevel not in ("NONE", "ACCESS SHARE", "ROW EXCLUSIVE"):
        notes.append("Consider prefixing with SET lock_timeout = '3s'; to prevent lock queues.")
    if det.lockAnalysis.hasTableRewrite:
        notes.append("Contains table-rewriting DDL: verify disk headroom and maintenance window.")
    if not notes:
        notes.append("Advisory analysis only — verify in staging before production execution.")
    return " ".join(notes)
