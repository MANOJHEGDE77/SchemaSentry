package com.schemasentry.connection;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "database_connections")
public class DatabaseConnectionEntity {

    @Id
    private UUID id;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(nullable = false, length = 16)
    private String environment;

    @Column(nullable = false, length = 255)
    private String host;

    @Column(nullable = false)
    private int port;

    @Column(name = "database_name", nullable = false, length = 160)
    private String databaseName;

    @Column(nullable = false, length = 160)
    private String username;

    @Column(name = "encrypted_password", nullable = false, columnDefinition = "text")
    private String encryptedPassword;

    @Column(name = "ssl_mode", nullable = false, length = 32)
    private String sslMode;

    @Column(name = "read_only_verified", nullable = false)
    private boolean readOnlyVerified;

    @Column(name = "last_test_status", nullable = false, length = 16)
    private String lastTestStatus;

    @Column(name = "last_test_message", columnDefinition = "text")
    private String lastTestMessage;

    @Column(name = "last_tested_at")
    private Instant lastTestedAt;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public DatabaseConnectionEntity() {}

    public DatabaseConnectionEntity(UUID id, UUID projectId, String name, String environment,
                                    String host, int port, String databaseName, String username,
                                    String encryptedPassword, String sslMode, UUID createdBy, Instant now) {
        this.id = id;
        this.projectId = projectId;
        this.name = name;
        this.environment = environment;
        this.host = host;
        this.port = port;
        this.databaseName = databaseName;
        this.username = username;
        this.encryptedPassword = encryptedPassword;
        this.sslMode = sslMode;
        this.readOnlyVerified = false;
        this.lastTestStatus = "UNTESTED";
        this.createdBy = createdBy;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getProjectId() { return projectId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; this.updatedAt = Instant.now(); }
    public String getEnvironment() { return environment; }
    public void setEnvironment(String environment) { this.environment = environment; this.updatedAt = Instant.now(); }
    public String getHost() { return host; }
    public void setHost(String host) { this.host = host; this.updatedAt = Instant.now(); }
    public int getPort() { return port; }
    public void setPort(int port) { this.port = port; this.updatedAt = Instant.now(); }
    public String getDatabaseName() { return databaseName; }
    public void setDatabaseName(String databaseName) { this.databaseName = databaseName; this.updatedAt = Instant.now(); }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; this.updatedAt = Instant.now(); }
    public String getEncryptedPassword() { return encryptedPassword; }
    public void setEncryptedPassword(String encryptedPassword) { this.encryptedPassword = encryptedPassword; this.updatedAt = Instant.now(); }
    public String getSslMode() { return sslMode; }
    public void setSslMode(String sslMode) { this.sslMode = sslMode; this.updatedAt = Instant.now(); }
    public boolean isReadOnlyVerified() { return readOnlyVerified; }
    public void setReadOnlyVerified(boolean readOnlyVerified) { this.readOnlyVerified = readOnlyVerified; }
    public String getLastTestStatus() { return lastTestStatus; }
    public void setLastTestStatus(String lastTestStatus) { this.lastTestStatus = lastTestStatus; }
    public String getLastTestMessage() { return lastTestMessage; }
    public void setLastTestMessage(String lastTestMessage) { this.lastTestMessage = lastTestMessage; }
    public Instant getLastTestedAt() { return lastTestedAt; }
    public void setLastTestedAt(Instant lastTestedAt) { this.lastTestedAt = lastTestedAt; this.updatedAt = Instant.now(); }
    public UUID getCreatedBy() { return createdBy; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
