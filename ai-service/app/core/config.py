import os
from dataclasses import dataclass


@dataclass(frozen=True)
class Settings:
    internal_service_token: str
    gemini_api_key: str
    gemini_model: str
    gemini_timeout_seconds: float
    max_concurrent_gemini: int
    max_sql_bytes: int
    max_code_context_bytes: int
    medium_threshold: int
    high_threshold: int
    critical_threshold: int
    ruleset_version: str


def _int_env(name: str, default: int) -> int:
    raw = os.getenv(name, "").strip()
    return int(raw) if raw else default


def load_settings() -> Settings:
    return Settings(
        internal_service_token=os.getenv("INTERNAL_SERVICE_TOKEN", "").strip(),
        gemini_api_key=os.getenv("GEMINI_API_KEY", "").strip(),
        gemini_model=os.getenv("GEMINI_MODEL", "gemini-2.5-flash").strip() or "gemini-2.5-flash",
        gemini_timeout_seconds=float(os.getenv("GEMINI_TIMEOUT_SECONDS", "30").strip() or "30"),
        max_concurrent_gemini=max(1, _int_env("MAX_CONCURRENT_GEMINI", 4)),
        max_sql_bytes=_int_env("MAX_SQL_BYTES", 524_288),
        max_code_context_bytes=_int_env("MAX_CODE_CONTEXT_BYTES", 262_144),
        medium_threshold=_int_env("RISK_MEDIUM_THRESHOLD", 25),
        high_threshold=_int_env("RISK_HIGH_THRESHOLD", 50),
        critical_threshold=_int_env("RISK_CRITICAL_THRESHOLD", 75),
        ruleset_version=os.getenv("RULESET_VERSION", "1.0.0").strip() or "1.0.0",
    )
