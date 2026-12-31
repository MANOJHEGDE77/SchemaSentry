package com.schemasentry.migration;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface MigrationRevisionRepository extends JpaRepository<MigrationRevisionEntity, UUID> {
    List<MigrationRevisionEntity> findByMigrationIdOrderByRevisionNumberDesc(UUID migrationId);
    Optional<MigrationRevisionEntity> findFirstByMigrationIdOrderByRevisionNumberDesc(UUID migrationId);
    Optional<MigrationRevisionEntity> findByIdAndMigrationId(UUID id, UUID migrationId);
}
