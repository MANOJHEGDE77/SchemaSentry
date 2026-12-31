package com.schemasentry.analysis;

import com.schemasentry.migration.MigrationDtos.AppCodeSnippetDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class AnalysisDtos {

    private AnalysisDtos() {}

    public record ValidateSqlRequest(
            @NotBlank String sqlContent,
            UUID connectionId,
            @Valid @Size(max = 20) List<AppCodeSnippetDto> appCodeSnippets
    ) {}

    public record FormatSqlRequest(
            @NotBlank String sqlContent
    ) {}

    public record FormatSqlResponse(String formattedSql) {}

    public record TriggerAnalysisRequest(
            UUID revisionId,
            Boolean includeAi,
            Boolean force
    ) {}

    public record TriggerAnalysisResponse(
            UUID jobId,
            UUID migrationId,
            UUID revisionId,
            String status,
            boolean cacheHit,
            boolean deduplicated,
            String correlationId
    ) {}

    public record JobStatusDto(
            UUID jobId,
            UUID migrationId,
            UUID revisionId,
            String status,
            int attemptCount,
            int maxAttempts,
            String aiProviderStatus,
            String errorCode,
            String errorMessage,
            String correlationId,
            Instant startedAt,
            Instant completedAt,
            Instant updatedAt
    ) {}

    public record FindingDto(
            UUID id,
            String ruleCode,
            String category,
            String severity,
            String source,
            Integer lineStart,
            Integer lineEnd,
            String affectedObject,
            String title,
            String description,
            String evidenceSql,
            String mitigation,
            int scoreImpact
    ) {}

    public record AnalysisReportDto(
            UUID jobId,
            UUID migrationId,
            String migrationTitle,
            String migrationStatus,
            UUID revisionId,
            int revisionNumber,
            String contentHash,
            UUID schemaSnapshotId,
            String status,
            String aiProviderStatus,
            Integer deterministicScore,
            Integer aiAdjustment,
            Integer finalScore,
            String severity,
            String summaryExplanation,
            List<FindingDto> findings,
            Object lockAnalysis,
            Object schemaImpact,
            Object appCompatibility,
            Object recommendations,
            String executionNotes,
            String modelVersion,
            String rulesetVersion,
            Long durationMs,
            String correlationId,
            Instant completedAt
    ) {}
}
