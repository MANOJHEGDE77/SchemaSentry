package com.schemasentry.audit;

import java.time.Instant;
import java.util.UUID;

public final class AuditDtos {
    private AuditDtos() {}

    public record AuditLogDto(
            UUID id,
            UUID projectId,
            UUID actorId,
            String actorEmail,
            String actorRole,
            String entityType,
            UUID entityId,
            String action,
            Object metadata,
            String correlationId,
            Instant createdAt
    ) {}
}
