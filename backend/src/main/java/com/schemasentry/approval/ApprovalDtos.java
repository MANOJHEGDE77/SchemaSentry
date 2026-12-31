package com.schemasentry.approval;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class ApprovalDtos {
    private ApprovalDtos() {}

    public record ApprovalDecisionRequest(
            @NotNull UUID revisionId,
            @NotBlank @Size(min = 64, max = 64) String contentHash,
            @NotBlank @Pattern(regexp = "APPROVED|REJECTED|CHANGES_REQUESTED") String decision,
            @Size(max = 2000) String comment,
            Boolean overrideCritical
    ) {}

    public record ApprovalDto(
            UUID id,
            UUID migrationId,
            UUID revisionId,
            String approvedContentHash,
            UUID reviewerId,
            String reviewerEmail,
            String reviewerName,
            String decision,
            boolean overrideCritical,
            String comment,
            Instant createdAt
    ) {}

    public record PendingApprovalItem(
            UUID migrationId,
            UUID projectId,
            String projectName,
            String title,
            UUID revisionId,
            int revisionNumber,
            String contentHash,
            Integer riskScore,
            String severity,
            UUID latestJobId,
            long version,
            Instant updatedAt
    ) {}
}
