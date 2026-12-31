from typing import Any, Literal
from pydantic import BaseModel, Field

Severity = Literal["LOW", "MEDIUM", "HIGH", "CRITICAL"]
FindingSource = Literal["DETERMINISTIC", "AI"]
AiProviderStatus = Literal["OK", "FALLBACK_RULE_ONLY", "SKIPPED"]


class AppCodeSnippet(BaseModel):
    filename: str = Field(max_length=255)
    language: str | None = Field(default=None, max_length=64)
    content: str = Field(max_length=131_072)


class AnalyzeOptions(BaseModel):
    includeAi: bool = True
    rulesetVersion: str = "1.0.0"


class ValidateSqlRequest(BaseModel):
    sqlContent: str = Field(min_length=1, max_length=524_288)
    schemaSnapshot: dict[str, Any] | None = None
    appCodeSnippets: list[AppCodeSnippet] = Field(default_factory=list, max_length=20)


class FormatSqlRequest(BaseModel):
    sqlContent: str = Field(min_length=1, max_length=524_288)


class FormatSqlResponse(BaseModel):
    formattedSql: str


class AnalyzeRequest(BaseModel):
    correlationId: str = Field(max_length=64)
    migrationTitle: str = Field(default="", max_length=220)
    sqlContent: str = Field(min_length=1, max_length=524_288)
    schemaSnapshot: dict[str, Any] | None = None
    appCodeSnippets: list[AppCodeSnippet] = Field(default_factory=list, max_length=20)
    options: AnalyzeOptions = Field(default_factory=AnalyzeOptions)


class Finding(BaseModel):
    ruleCode: str
    category: str
    severity: Severity
    source: FindingSource
    lineStart: int | None = None
    lineEnd: int | None = None
    affectedObject: str | None = None
    title: str
    description: str
    evidenceSql: str | None = None
    mitigation: str | None = None
    scoreImpact: int = 0


class StatementSummary(BaseModel):
    index: int
    statementType: str
    lineStart: int
    lineEnd: int
    targetObjects: list[str] = Field(default_factory=list)
    lockLevel: str
    rewritesTable: bool = False
    nonTransactional: bool = False
    snippet: str


class LockAnalysis(BaseModel):
    highestLockLevel: str
    hasTableRewrite: bool
    hasNonTransactionalDdl: bool
    hasLockTimeout: bool
    hasStatementTimeout: bool
    statements: list[StatementSummary] = Field(default_factory=list)


class ImpactedObject(BaseModel):
    schemaName: str
    name: str
    objectType: str
    changeType: str
    existsInSnapshot: bool
    approxRows: int = 0
    totalBytes: int = 0
    dependentViews: list[str] = Field(default_factory=list)
    inboundForeignKeys: list[str] = Field(default_factory=list)
    triggers: list[str] = Field(default_factory=list)


class SchemaImpact(BaseModel):
    hasSnapshot: bool
    impactedTables: list[ImpactedObject] = Field(default_factory=list)
    impactedViews: list[str] = Field(default_factory=list)
    addedTables: list[str] = Field(default_factory=list)
    droppedTables: list[str] = Field(default_factory=list)
    modifiedTables: list[str] = Field(default_factory=list)
    dependentTables: list[str] = Field(default_factory=list)


class AppCompatibilityMatch(BaseModel):
    filename: str
    lineNumber: int
    symbol: str
    reason: str
    excerpt: str
    source: FindingSource = "DETERMINISTIC"


class AppCompatibility(BaseModel):
    hasCodeContext: bool
    matches: list[AppCompatibilityMatch] = Field(default_factory=list)
    aiNotes: str | None = None


class SaferRecommendation(BaseModel):
    title: str
    rationale: str
    strategy: str
    recommendedSql: str
    rollbackSql: str | None = None
    reanalysisScore: int | None = None
    reanalysisSeverity: Severity | None = None
    revalidationPassed: bool = False
    revalidationMessage: str = ""


class ValidateSqlResponse(BaseModel):
    valid: bool
    syntaxError: str | None = None
    syntaxErrorLine: int | None = None
    deterministicScore: int
    severity: Severity
    hasCriticalDestructive: bool
    findings: list[Finding]
    lockAnalysis: LockAnalysis
    schemaImpact: SchemaImpact
    appCompatibility: AppCompatibility
    categoryScores: dict[str, int]
    rulesetVersion: str


class AnalyzeResponse(BaseModel):
    valid: bool
    deterministicScore: int
    aiAdjustment: int
    finalScore: int
    severity: Severity
    aiProviderStatus: AiProviderStatus
    summaryExplanation: str
    findings: list[Finding]
    lockAnalysis: LockAnalysis
    schemaImpact: SchemaImpact
    appCompatibility: AppCompatibility
    recommendations: list[SaferRecommendation]
    executionNotes: str
    categoryScores: dict[str, int]
    modelVersion: str | None = None
    rulesetVersion: str
    durationMs: int


# Internal structured output schema enforced on Gemini responses
class LlmFindingNote(BaseModel):
    title: str = Field(max_length=200)
    description: str = Field(max_length=1000)
    severity: Severity
    affectedObject: str | None = None
    mitigation: str | None = None


class LlmRecommendation(BaseModel):
    title: str = Field(max_length=200)
    rationale: str = Field(max_length=1200)
    strategy: str = Field(default="OTHER", max_length=64)
    recommendedSql: str = Field(max_length=100_000)
    rollbackSql: str | None = Field(default=None, max_length=50_000)


class LlmAnalysisOutput(BaseModel):
    summaryExplanation: str = Field(max_length=2500)
    aiAdjustment: int = Field(default=0, ge=-5, le=15)
    appCompatibilityNotes: str | None = Field(default=None, max_length=1500)
    executionNotes: str = Field(default="", max_length=1500)
    additionalFindings: list[LlmFindingNote] = Field(default_factory=list, max_length=5)
    recommendations: list[LlmRecommendation] = Field(default_factory=list, max_length=3)
