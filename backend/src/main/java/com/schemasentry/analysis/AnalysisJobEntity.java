package com.schemasentry.analysis;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "analysis_jobs")
public class AnalysisJobEntity {

    @Id
    private UUID id;

    @Column(name = "migration_id", nullable = false)
    private UUID migrationId;

    @Column(name = "revision_id", nullable = false)
    private UUID revisionId;

    @Column(name = "schema_snapshot_id")
    private UUID schemaSnapshotId;

    @Column(name = "cache_key", nullable = false, length = 64)
    private String cacheKey;

    @Column(name = "include_ai", nullable = false)
    private boolean includeAi;

    @Column(nullable = false, length = 16)
    private String status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "next_attempt_at", nullable = false)
    private Instant nextAttemptAt;

    @Column(name = "locked_by", length = 128)
    private String lockedBy;

    @Column(name = "locked_at")
    private Instant lockedAt;

    @Column(name = "lease_expires_at")
    private Instant leaseExpiresAt;

    @Column(name = "correlation_id", nullable = false, length = 64)
    private String correlationId;

    @Column(name = "ai_provider_status", nullable = false, length = 24)
    private String aiProviderStatus;

    @Column(name = "error_code", length = 64)
    private String errorCode;

    @Column(name = "error_message", columnDefinition = "text")
    private String errorMessage;

    @Column(name = "deterministic_score")
    private Integer deterministicScore;

    @Column(name = "ai_adjustment")
    private Integer aiAdjustment;

    @Column(name = "final_score")
    private Integer finalScore;

    @Column(length = 16)
    private String severity;

    @Column(name = "summary_explanation", columnDefinition = "text")
    private String summaryExplanation;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "lock_analysis_json", columnDefinition = "jsonb")
    private String lockAnalysisJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "schema_impact_json", columnDefinition = "jsonb")
    private String schemaImpactJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "app_compatibility_json", columnDefinition = "jsonb")
    private String appCompatibilityJson;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "recommendations_json", columnDefinition = "jsonb")
    private String recommendationsJson;

    @Column(name = "execution_notes", columnDefinition = "text")
    private String executionNotes;

    @Column(name = "model_version", length = 64)
    private String modelVersion;

    @Column(name = "ruleset_version", length = 32)
    private String rulesetVersion;

    @Column(name = "duration_ms")
    private Long durationMs;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public AnalysisJobEntity() {}

    public AnalysisJobEntity(UUID id, UUID migrationId, UUID revisionId, UUID schemaSnapshotId,
                             String cacheKey, boolean includeAi, int maxAttempts,
                             String correlationId, Instant now) {
        this.id = id;
        this.migrationId = migrationId;
        this.revisionId = revisionId;
        this.schemaSnapshotId = schemaSnapshotId;
        this.cacheKey = cacheKey;
        this.includeAi = includeAi;
        this.status = "QUEUED";
        this.attemptCount = 0;
        this.maxAttempts = maxAttempts;
        this.nextAttemptAt = now;
        this.correlationId = correlationId;
        this.aiProviderStatus = "PENDING";
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getMigrationId() { return migrationId; }
    public UUID getRevisionId() { return revisionId; }
    public UUID getSchemaSnapshotId() { return schemaSnapshotId; }
    public String getCacheKey() { return cacheKey; }
    public boolean isIncludeAi() { return includeAi; }
    public String getStatus() { return status; }
    public int getAttemptCount() { return attemptCount; }
    public int getMaxAttempts() { return maxAttempts; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public String getLockedBy() { return lockedBy; }
    public Instant getLeaseExpiresAt() { return leaseExpiresAt; }
    public String getCorrelationId() { return correlationId; }
    public String getAiProviderStatus() { return aiProviderStatus; }
    public String getErrorCode() { return errorCode; }
    public String getErrorMessage() { return errorMessage; }
    public Integer getDeterministicScore() { return deterministicScore; }
    public Integer getAiAdjustment() { return aiAdjustment; }
    public Integer getFinalScore() { return finalScore; }
    public String getSeverity() { return severity; }
    public String getSummaryExplanation() { return summaryExplanation; }
    public String getLockAnalysisJson() { return lockAnalysisJson; }
    public String getSchemaImpactJson() { return schemaImpactJson; }
    public String getAppCompatibilityJson() { return appCompatibilityJson; }
    public String getRecommendationsJson() { return recommendationsJson; }
    public String getExecutionNotes() { return executionNotes; }
    public String getModelVersion() { return modelVersion; }
    public String getRulesetVersion() { return rulesetVersion; }
    public Long getDurationMs() { return durationMs; }
    public Instant getStartedAt() { return startedAt; }
    public Instant getCompletedAt() { return completedAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
