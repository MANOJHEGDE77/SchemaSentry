package com.schemasentry.migration;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "migrations")
public class MigrationEntity {

    @Id
    private UUID id;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "connection_id")
    private UUID connectionId;

    @Column(nullable = false, length = 220)
    private String title;

    @Column(columnDefinition = "text")
    private String description;

    @Column(name = "latest_revision_id")
    private UUID latestRevisionId;

    @Column(name = "latest_job_id")
    private UUID latestJobId;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(name = "risk_score")
    private Integer riskScore;

    @Column(length = 16)
    private String severity;

    @Version
    @Column(nullable = false)
    private long version;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public MigrationEntity() {}

    public MigrationEntity(UUID id, UUID projectId, UUID connectionId, String title,
                           String description, UUID createdBy, Instant now) {
        this.id = id;
        this.projectId = projectId;
        this.connectionId = connectionId;
        this.title = title;
        this.description = description;
        this.status = "DRAFT";
        this.createdBy = createdBy;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getProjectId() { return projectId; }
    public UUID getConnectionId() { return connectionId; }
    public void setConnectionId(UUID connectionId) { this.connectionId = connectionId; this.updatedAt = Instant.now(); }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; this.updatedAt = Instant.now(); }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; this.updatedAt = Instant.now(); }
    public UUID getLatestRevisionId() { return latestRevisionId; }
    public void setLatestRevisionId(UUID latestRevisionId) { this.latestRevisionId = latestRevisionId; this.updatedAt = Instant.now(); }
    public UUID getLatestJobId() { return latestJobId; }
    public void setLatestJobId(UUID latestJobId) { this.latestJobId = latestJobId; this.updatedAt = Instant.now(); }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; this.updatedAt = Instant.now(); }
    public Integer getRiskScore() { return riskScore; }
    public void setRiskScore(Integer riskScore) { this.riskScore = riskScore; }
    public String getSeverity() { return severity; }
    public void setSeverity(String severity) { this.severity = severity; }
    public long getVersion() { return version; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public void touch() { this.updatedAt = Instant.now(); }
}
