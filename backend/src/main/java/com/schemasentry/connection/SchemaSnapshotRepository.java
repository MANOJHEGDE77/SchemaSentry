package com.schemasentry.connection;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SchemaSnapshotRepository extends JpaRepository<SchemaSnapshotEntity, UUID> {
    Optional<SchemaSnapshotEntity> findFirstByConnectionIdOrderByCapturedAtDesc(UUID connectionId);
}
