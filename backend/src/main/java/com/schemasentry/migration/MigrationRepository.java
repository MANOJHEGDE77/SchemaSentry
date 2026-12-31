package com.schemasentry.migration;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface MigrationRepository extends JpaRepository<MigrationEntity, UUID> {

    long countByProjectId(UUID projectId);

    long countByProjectIdAndRiskScoreIsNotNull(UUID projectId);

    long countByProjectIdAndSeverityIn(UUID projectId, List<String> severities);

    long countByProjectIdAndStatus(UUID projectId, String status);

    @Query("SELECT COALESCE(AVG(m.riskScore), 0) FROM MigrationEntity m WHERE m.projectId = :projectId AND m.riskScore IS NOT NULL")
    Double averageRiskScoreByProject(@Param("projectId") UUID projectId);

    @Query("SELECT m.severity, COUNT(m) FROM MigrationEntity m WHERE m.projectId = :projectId AND m.severity IS NOT NULL GROUP BY m.severity")
    List<Object[]> countBySeverityGrouped(@Param("projectId") UUID projectId);

    List<MigrationEntity> findTop8ByProjectIdOrderByUpdatedAtDesc(UUID projectId);

    List<MigrationEntity> findByProjectIdInAndStatusOrderByRiskScoreDescUpdatedAtAsc(List<UUID> projectIds, String status);

    @Query("""
            SELECT m FROM MigrationEntity m
            WHERE m.projectId = :projectId
              AND (:status IS NULL OR m.status = :status)
              AND (:severity IS NULL OR m.severity = :severity)
              AND (:connectionId IS NULL OR m.connectionId = :connectionId)
              AND (:q IS NULL OR LOWER(m.title) LIKE LOWER(CONCAT('%', :q, '%')))
            ORDER BY m.updatedAt DESC
            """)
    Page<MigrationEntity> search(
            @Param("projectId") UUID projectId,
            @Param("status") String status,
            @Param("severity") String severity,
            @Param("connectionId") UUID connectionId,
            @Param("q") String q,
            Pageable pageable
    );
}
