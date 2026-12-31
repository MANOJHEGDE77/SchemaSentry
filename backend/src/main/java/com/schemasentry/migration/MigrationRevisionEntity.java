package com.schemasentry.migration;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "migration_revisions")
public class MigrationRevisionEntity {

    @Id
    private UUID id;

    @Column(name = "migration_id", nullable = false)
    private UUID migrationId;

    @Column(name = "revision_number", nullable = false)
    private int revisionNumber;

    @Column(name = "sql_content", nullable = false, columnDefinition = "text")
    private String sqlContent;

    @Column(name = "content_hash", nullable = false, length = 64)
    private String contentHash;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "app_code_context", nullable = false, columnDefinition = "jsonb")
    private String appCodeContext;

    @Column(name = "change_note", columnDefinition = "text")
    private String changeNote;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public MigrationRevisionEntity() {}

    public MigrationRevisionEntity(UUID id, UUID migrationId, int revisionNumber, String sqlContent,
                                   String contentHash, String appCodeContext, String changeNote,
                                   UUID createdBy, Instant createdAt) {
        this.id = id;
        this.migrationId = migrationId;
        this.revisionNumber = revisionNumber;
        this.sqlContent = sqlContent;
        this.contentHash = contentHash;
        this.appCodeContext = appCodeContext;
        this.changeNote = changeNote;
        this.createdBy = createdBy;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getMigrationId() { return migrationId; }
    public int getRevisionNumber() { return revisionNumber; }
    public String getSqlContent() { return sqlContent; }
    public String getContentHash() { return contentHash; }
    public String getAppCodeContext() { return appCodeContext; }
    public String getChangeNote() { return changeNote; }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
}
