package com.schemasentry.connection;

import jakarta.validation.constraints.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class ConnectionDtos {

    private ConnectionDtos() {}

    public record CreateConnectionRequest(
            @NotBlank @Size(min = 2, max = 160) String name,
            @NotBlank @Pattern(regexp = "DEV|STAGING|PROD") String environment,
            @NotBlank @Size(max = 255) String host,
            @NotNull @Min(1) @Max(65535) Integer port,
            @NotBlank @Size(max = 160) String databaseName,
            @NotBlank @Size(max = 160) String username,
            @NotBlank @Size(max = 512) String password,
            @Pattern(regexp = "disable|prefer|require|verify-ca|verify-full") String sslMode
    ) {}

    public record UpdateConnectionRequest(
            @Size(min = 2, max = 160) String name,
            @Pattern(regexp = "DEV|STAGING|PROD") String environment,
            @Size(max = 255) String host,
            @Min(1) @Max(65535) Integer port,
            @Size(max = 160) String databaseName,
            @Size(max = 160) String username,
            @Size(max = 512) String password,
            @Pattern(regexp = "disable|prefer|require|verify-ca|verify-full") String sslMode
    ) {}

    /** Never includes password or encryptedPassword. */
    public record ConnectionDto(
            UUID id,
            UUID projectId,
            String name,
            String environment,
            String host,
            int port,
            String databaseName,
            String username,
            String sslMode,
            boolean readOnlyVerified,
            String lastTestStatus,
            String lastTestMessage,
            Instant lastTestedAt,
            Instant latestSnapshotAt,
            Integer latestTableCount,
            Instant createdAt,
            Instant updatedAt
    ) {}

    public record ConnectionTestResult(
            boolean success,
            boolean readOnlyVerified,
            String postgresVersion,
            String message,
            List<String> warnings,
            Instant testedAt
    ) {}

    public record SchemaSnapshotDto(
            UUID id,
            UUID connectionId,
            String snapshotHash,
            int tableCount,
            Object schema,
            Instant capturedAt
    ) {}
}
