package com.schemasentry.connection;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DatabaseConnectionRepository extends JpaRepository<DatabaseConnectionEntity, UUID> {
    List<DatabaseConnectionEntity> findByProjectIdOrderByCreatedAtDesc(UUID projectId);
    boolean existsByProjectIdAndNameIgnoreCase(UUID projectId, String name);
    long countByProjectId(UUID projectId);
}
