from app.core.config import Settings
from app.models.schemas import Finding, Severity

CATEGORY_CAPS: dict[str, int] = {
    "DESTRUCTIVE": 45,
    "LOCKING": 30,
    "SCHEMA_IMPACT": 20,
    "APP_COMPAT": 20,
    "REVERSIBILITY": 15,
    "ORDERING": 15,
    "SYNTAX": 100,
    "PERFORMANCE": 20,
}

CRITICAL_DESTRUCTIVE_RULES = {
    "DROP_TABLE",
    "TRUNCATE_TABLE",
    "DELETE_WITHOUT_WHERE",
    "UPDATE_WITHOUT_WHERE",
    "DESTRUCTIVE_CASCADE",
}


def severity_for_score(score: int, settings: Settings) -> Severity:
    if score >= settings.critical_threshold:
        return "CRITICAL"
    if score >= settings.high_threshold:
        return "HIGH"
    if score >= settings.medium_threshold:
        return "MEDIUM"
    return "LOW"


def compute_deterministic_score(findings: list[Finding], settings: Settings) -> tuple[int, Severity, dict[str, int], bool]:
    raw_by_category: dict[str, int] = {}
    has_critical_destructive = False

    for f in findings:
        raw_by_category[f.category] = raw_by_category.get(f.category, 0) + max(0, f.scoreImpact)
        if f.ruleCode in CRITICAL_DESTRUCTIVE_RULES or (f.category == "SYNTAX" and f.severity == "CRITICAL"):
            has_critical_destructive = True

    capped: dict[str, int] = {}
    total = 0
    for cat, val in raw_by_category.items():
        cap = CATEGORY_CAPS.get(cat, 25)
        capped_val = min(val, cap)
        capped[cat] = capped_val
        total += capped_val

    if has_critical_destructive:
        total = max(total, settings.critical_threshold)

    total = max(0, min(100, total))
    return total, severity_for_score(total, settings), capped, has_critical_destructive


def apply_ai_adjustment(
    deterministic_score: int,
    ai_adjustment: int,
    has_critical_destructive: bool,
    settings: Settings,
) -> tuple[int, int, Severity]:
    bounded = max(-5, min(15, ai_adjustment))
    final_score = max(0, min(100, deterministic_score + bounded))
    # Hard safety invariant: AI can never downgrade a deterministic critical destructive migration below CRITICAL.
    if has_critical_destructive and final_score < settings.critical_threshold:
        final_score = max(deterministic_score, settings.critical_threshold)
        bounded = final_score - deterministic_score
    return bounded, final_score, severity_for_score(final_score, settings)
