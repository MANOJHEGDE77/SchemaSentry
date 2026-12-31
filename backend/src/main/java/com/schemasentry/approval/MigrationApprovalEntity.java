package com.schemasentry.approval;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "migration_approvals")
public class MigrationApprovalEntity {

    @Id
    private UUID id;

    @Column(name = "migration_id", nullable = false)
    private UUID migrationId;

    @Column(name = "revision_id", nullable = false)
    private UUID revisionId;

    @Column(name = "approved_content_hash", nullable = false, length = 64)
    private String approvedContentHash;

    @Column(name = "reviewer_id", nullable = false)
    private UUID reviewerId;

    @Column(nullable = false, length = 24)
    private String decision;

    @Column(name = "override_critical", nullable = false)
    private boolean overrideCritical;

    @Column(columnDefinition = "text")
    private String comment;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public MigrationApprovalEntity() {}

    public MigrationApprovalEntity(UUID id, UUID migrationId, UUID revisionId, String approvedContentHash,
                                   UUID reviewerId, String decision, boolean overrideCritical,
                                   String comment, Instant createdAt) {
        this.id = id;
        this.migrationId = migrationId;
        this.revisionId = revisionId;
        this.approvedContentHash = approvedContentHash;
        this.reviewerId = reviewerId;
        this.decision = decision;
        this.overrideCritical = overrideCritical;
        this.comment = comment;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getMigrationId() { return migrationId; }
    public UUID getRevisionId() { return revisionId; }
    public String getApprovedContentHash() { return approvedContentHash; }
    public UUID getReviewerId() { return reviewerId; }
    public String getDecision() { return decision; }
    public boolean isOverrideCritical() { return overrideCritical; }
    public String getComment() { return comment; }
    public Instant getCreatedAt() { return createdAt; }
}
