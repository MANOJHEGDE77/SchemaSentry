package com.schemasentry.approval;

import com.schemasentry.audit.AuditService;
import com.schemasentry.auth.*;
import com.schemasentry.common.ApiException;
import com.schemasentry.common.HashUtils;
import com.schemasentry.migration.MigrationEntity;
import com.schemasentry.migration.MigrationRepository;
import com.schemasentry.migration.MigrationRevisionEntity;
import com.schemasentry.migration.MigrationRevisionRepository;
import com.schemasentry.project.ProjectEntity;
import com.schemasentry.project.ProjectRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class ApprovalServiceTests {

    @Test
    void rejectsChecksumMismatchAndRequiresAdminOverrideForCritical() {
        MigrationApprovalRepository approvalRepo = mock(MigrationApprovalRepository.class);
        MigrationRepository migrationRepo = mock(MigrationRepository.class);
        MigrationRevisionRepository revRepo = mock(MigrationRevisionRepository.class);
        ProjectRepository projectRepo = mock(ProjectRepository.class);
        OrganizationMemberRepository memberRepo = mock(OrganizationMemberRepository.class);
        UserRepository userRepo = mock(UserRepository.class);
        AccessControlService ac = mock(AccessControlService.class);
        AuditService audit = mock(AuditService.class);

        UUID orgId = UUID.randomUUID();
        UUID projId = UUID.randomUUID();
        UUID migId = UUID.randomUUID();
        UUID revId = UUID.randomUUID();
        UUID reviewerId = UUID.randomUUID();
        String sql = "DROP TABLE users;";
        String realHash = HashUtils.sha256Hex(sql);

        ProjectEntity project = new ProjectEntity(projId, orgId, "Core", "core", "", reviewerId, Instant.now());
        MigrationEntity migration = new MigrationEntity(migId, projId, null, "Drop users", "", reviewerId, Instant.now());
        migration.setLatestRevisionId(revId);
        migration.setStatus("PENDING_APPROVAL");
        migration.setSeverity("CRITICAL");
        migration.setRiskScore(90);

        MigrationRevisionEntity rev = new MigrationRevisionEntity(
                revId, migId, 1, sql, realHash, "[]", "init", reviewerId, Instant.now()
        );
        AuthenticatedUser actor = new AuthenticatedUser(reviewerId, "rev@example.com", "Rev", 1);

        when(migrationRepo.findById(migId)).thenReturn(Optional.of(migration));
        when(projectRepo.findById(projId)).thenReturn(Optional.of(project));
        when(revRepo.findByIdAndMigrationId(revId, migId)).thenReturn(Optional.of(rev));
        when(ac.requireOrgRole(reviewerId, orgId, OrgRole.REVIEWER))
                .thenReturn(new OrganizationMemberEntity(UUID.randomUUID(), orgId, reviewerId, OrgRole.REVIEWER, Instant.now()));
        when(approvalRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(userRepo.findById(reviewerId))
                .thenReturn(Optional.of(new UserEntity(reviewerId, "rev@example.com", "h", "Rev", Instant.now())));

        ApprovalService service = new ApprovalService(approvalRepo, migrationRepo, revRepo, projectRepo,
                memberRepo, userRepo, ac, audit);

        // 1. Checksum mismatch rejected
        String wrongHash = HashUtils.sha256Hex("SELECT 1;");
        ApiException mismatch = assertThrows(ApiException.class, () ->
                service.decide(actor, migId, new ApprovalDtos.ApprovalDecisionRequest(revId, wrongHash, "APPROVED", "ok", false)));
        assertEquals("CHECKSUM_MISMATCH", mismatch.getErrorCode());

        // 2. CRITICAL without override rejected
        ApiException noOverride = assertThrows(ApiException.class, () ->
                service.decide(actor, migId, new ApprovalDtos.ApprovalDecisionRequest(revId, realHash, "APPROVED", "ok", false)));
        assertEquals("CRITICAL_OVERRIDE_REQUIRED", noOverride.getErrorCode());

        // 3. REVIEWER cannot override CRITICAL (requires ADMIN/OWNER)
        ApiException forbiddenOverride = assertThrows(ApiException.class, () ->
                service.decide(actor, migId, new ApprovalDtos.ApprovalDecisionRequest(revId, realHash, "APPROVED", "needed", true)));
        assertEquals("FORBIDDEN", forbiddenOverride.getErrorCode());

        // 4. ADMIN with override & justification succeeds
        when(ac.requireOrgRole(reviewerId, orgId, OrgRole.REVIEWER))
                .thenReturn(new OrganizationMemberEntity(UUID.randomUUID(), orgId, reviewerId, OrgRole.ADMIN, Instant.now()));
        var approved = service.decide(actor, migId,
                new ApprovalDtos.ApprovalDecisionRequest(revId, realHash, "APPROVED", "Approved maintenance window", true));
        assertTrue(approved.overrideCritical());
        assertEquals("APPROVED", migration.getStatus());
        assertEquals(realHash, approved.approvedContentHash());
    }
}
