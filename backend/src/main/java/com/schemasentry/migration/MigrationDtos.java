package com.schemasentry.migration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class MigrationDtos {

    private MigrationDtos() {}

    public record AppCodeSnippetDto(
            @NotBlank @Size(max = 255) String filename,
            @Size(max = 64) String language,
            @NotBlank @Size(max = 131_072) String content
    ) {}

    public record CreateMigrationRequest(
            @NotBlank @Size(min = 2, max = 220) String title,
            @Size(max = 2000) String description,
            UUID connectionId,
            @NotBlank String sqlContent,
            @Valid @Size(max = 20) List<AppCodeSnippetDto> appCodeSnippets
    ) {}

    public record CreateRevisionRequest(
            @NotBlank String sqlContent,
            UUID connectionId,
            @Valid @Size(max = 20) List<AppCodeSnippetDto> appCodeSnippets,
            @Size(max = 500) String changeNote
    ) {}

    public record RevisionDto(
            UUID id,
            UUID migrationId,
            int revisionNumber,
            String sqlContent,
            String contentHash,
            List<AppCodeSnippetDto> appCodeSnippets,
            String changeNote,
            UUID createdBy,
            String createdByEmail,
            Instant createdAt
    ) {}

    public record MigrationSummaryDto(
            UUID id,
            UUID projectId,
            UUID connectionId,
            String connectionName,
            String environment,
            String title,
            String description,
            String status,
            Integer riskScore,
            String severity,
            UUID latestRevisionId,
            Integer latestRevisionNumber,
            UUID latestJobId,
            long version,
            UUID createdBy,
            String createdByEmail,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record MigrationDetailDto(
            MigrationSummaryDto migration,
            RevisionDto latestRevision,
            String userRole
    ) {}

    public record ExportMigrationResponse(
            UUID migrationId,
            String title,
            int revisionNumber,
            String contentHash,
            String status,
            Integer riskScore,
            String severity,
            String sqlContent,
            List<String> safetyChecklist
    ) {}
}
