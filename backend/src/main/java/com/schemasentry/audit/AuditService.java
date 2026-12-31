package com.schemasentry.audit;

import com.schemasentry.auth.AuthenticatedUser;
import com.schemasentry.common.CorrelationIdFilter;
import com.schemasentry.common.JsonHelper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final JsonHelper jsonHelper;

    public AuditService(AuditLogRepository auditLogRepository, JsonHelper jsonHelper) {
        this.auditLogRepository = auditLogRepository;
        this.jsonHelper = jsonHelper;
    }

    @Transactional
    public void record(UUID organizationId, UUID projectId, AuthenticatedUser actor, String actorRole,
                       String entityType, UUID entityId, String action, Map<String, Object> metadata) {
        String metaJson = jsonHelper.toJson(metadata == null ? Map.of() : metadata);
        AuditLogEntity entry = new AuditLogEntity(
                UUID.randomUUID(),
                organizationId,
                projectId,
                actor != null ? actor.id() : null,
                actor != null ? actor.email() : "system",
                actorRole != null ? actorRole : "SYSTEM",
                entityType,
                entityId,
                action,
                metaJson,
                CorrelationIdFilter.current(),
                null,
                Instant.now()
        );
        auditLogRepository.save(entry);
    }

    @Transactional
    public void recordSystem(UUID organizationId, UUID projectId, String entityType, UUID entityId,
                             String action, String correlationId, Map<String, Object> metadata) {
        String metaJson = jsonHelper.toJson(metadata == null ? Map.of() : metadata);
        AuditLogEntity entry = new AuditLogEntity(
                UUID.randomUUID(),
                organizationId,
                projectId,
                null,
                "system",
                "SYSTEM",
                entityType,
                entityId,
                action,
                metaJson,
                correlationId != null ? correlationId : CorrelationIdFilter.current(),
                null,
                Instant.now()
        );
        auditLogRepository.save(entry);
    }
}
