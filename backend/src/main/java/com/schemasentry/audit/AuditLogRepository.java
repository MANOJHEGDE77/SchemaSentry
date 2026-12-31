package com.schemasentry.audit;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLogEntity, UUID> {

    @Query("""
            SELECT a FROM AuditLogEntity a
            WHERE a.projectId = :projectId
              AND (:action IS NULL OR a.action = :action)
              AND (:entityType IS NULL OR a.entityType = :entityType)
              AND (:correlationId IS NULL OR a.correlationId = :correlationId)
            ORDER BY a.createdAt DESC
            """)
    Page<AuditLogEntity> searchByProject(
            @Param("projectId") UUID projectId,
            @Param("action") String action,
            @Param("entityType") String entityType,
            @Param("correlationId") String correlationId,
            Pageable pageable
    );
}
