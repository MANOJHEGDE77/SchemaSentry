package com.schemasentry.project;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<ProjectEntity, UUID> {
    List<ProjectEntity> findByOrganizationIdInOrderByCreatedAtDesc(List<UUID> orgIds);
    List<ProjectEntity> findByOrganizationIdOrderByCreatedAtDesc(UUID orgId);
    boolean existsByOrganizationIdAndSlug(UUID organizationId, String slug);
}
