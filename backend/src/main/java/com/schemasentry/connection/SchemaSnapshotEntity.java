package com.schemasentry.connection;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "schema_snapshots")
public class SchemaSnapshotEntity {

    @Id
    private UUID id;

    @Column(name = "connection_id", nullable = false)
    private UUID connectionId;

    @Column(name = "snapshot_hash", nullable = false, length = 64)
    private String snapshotHash;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "schema_json", nullable = false, columnDefinition = "jsonb")
    private String schemaJson;

    @Column(name = "table_count", nullable = false)
    private int tableCount;

    @Column(name = "captured_by", nullable = false)
    private UUID capturedBy;

    @Column(name = "captured_at", nullable = false)
    private Instant capturedAt;

    public SchemaSnapshotEntity() {}

    public SchemaSnapshotEntity(UUID id, UUID connectionId, String snapshotHash,
                                String schemaJson, int tableCount, UUID capturedBy, Instant capturedAt) {
        this.id = id;
        this.connectionId = connectionId;
        this.snapshotHash = snapshotHash;
        this.schemaJson = schemaJson;
        this.tableCount = tableCount;
        this.capturedBy = capturedBy;
        this.capturedAt = capturedAt;
    }

    public UUID getId() { return id; }
    public UUID getConnectionId() { return connectionId; }
    public String getSnapshotHash() { return snapshotHash; }
    public String getSchemaJson() { return schemaJson; }
    public int getTableCount() { return tableCount; }
    public UUID getCapturedBy() { return capturedBy; }
    public Instant getCapturedAt() { return capturedAt; }
}
