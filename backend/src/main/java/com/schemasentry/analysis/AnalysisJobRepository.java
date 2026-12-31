package com.schemasentry.analysis;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AnalysisJobRepository extends JpaRepository<AnalysisJobEntity, UUID> {

    Optional<AnalysisJobEntity> findFirstByCacheKeyAndStatusInOrderByCreatedAtDesc(
            String cacheKey, List<String> statuses);

    @Query("""
            SELECT j FROM AnalysisJobEntity j
            WHERE j.cacheKey = :cacheKey
              AND j.status = 'COMPLETED'
              AND (:requireAiOk = FALSE OR j.aiProviderStatus = 'OK')
            ORDER BY j.completedAt DESC
            LIMIT 1
            """)
    Optional<AnalysisJobEntity> findReusableCachedJob(
            @Param("cacheKey") String cacheKey,
            @Param("requireAiOk") boolean requireAiOk
    );
}
