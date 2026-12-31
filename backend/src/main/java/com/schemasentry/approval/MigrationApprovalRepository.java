package com.schemasentry.approval;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MigrationApprovalRepository extends JpaRepository<MigrationApprovalEntity, UUID> {
    List<MigrationApprovalEntity> findByMigrationIdOrderByCreatedAtDesc(UUID migrationId);
    Optional<MigrationApprovalEntity> findFirstByMigrationIdAndRevisionIdOrderByCreatedAtDesc(UUID migrationId, UUID revisionId);
}
