package com.schemasentry.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OrganizationRepository extends JpaRepository<OrganizationEntity, UUID> {
    boolean existsBySlug(String slug);
    Optional<OrganizationEntity> findBySlug(String slug);
}
