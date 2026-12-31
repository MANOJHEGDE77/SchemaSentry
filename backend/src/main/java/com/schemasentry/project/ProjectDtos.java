package com.schemasentry.project;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ProjectDtos {

    private ProjectDtos() {}

    public record CreateProjectRequest(
            @NotNull UUID organizationId,
            @NotBlank @Size(min = 2, max = 160) String name,
            @Size(max = 1000) String description
    ) {}

    public record UpdateProjectRequest(
            @Size(min = 2, max = 160) String name,
            @Size(max = 1000) String description
    ) {}

    public record ProjectDto(
            UUID id,
            UUID organizationId,
            String name,
            String slug,
            String description,
            String userRole,
            long migrationCount,
            long connectionCount,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record RecentMigrationItem(
            UUID id,
            UUID projectId,
            String projectName,
            String title,
            String status,
            Integer riskScore,
            String severity,
            UUID latestJobId,
            Instant updatedAt
    ) {}

    public record PolicyDto(
            int mediumThreshold,
            int highThreshold,
            int criticalThreshold,
            int requireApprovalScore,
            int maxConcurrentJobs,
            String rulesetVersion
    ) {}

    public record DashboardResponse(
            long totalMigrations,
            long totalAnalyzed,
            long highRiskCount,
            long pendingApprovals,
            double averageRiskScore,
            Map<String, Long> riskDistribution,
            List<RecentMigrationItem> recentActivity,
            List<RecentMigrationItem> pendingQueue,
            PolicyDto policy
    ) {}
}
