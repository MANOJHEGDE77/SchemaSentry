package com.schemasentry.approval;

import com.schemasentry.approval.ApprovalDtos.*;
import com.schemasentry.audit.AuditService;
import com.schemasentry.auth.*;
import com.schemasentry.common.ApiException;
import com.schemasentry.migration.MigrationEntity;
import com.schemasentry.migration.MigrationRepository;
import com.schemasentry.migration.MigrationRevisionEntity;
import com.schemasentry.migration.MigrationRevisionRepository;
import com.schemasentry.project.ProjectEntity;
import com.schemasentry.project.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class ApprovalService {

    private final MigrationApprovalRepository approvalRepository;
    private final MigrationRepository migrationRepository;
    private final MigrationRevisionRepository revisionRepository;
    private final ProjectRepository projectRepository;
    private final OrganizationMemberRepository memberRepository;
    private final UserRepository userRepository;
    private final AccessControlService accessControl;
    private final AuditService auditService;

    public ApprovalService(MigrationApprovalRepository approvalRepository,
                           MigrationRepository migrationRepository,
                           MigrationRevisionRepository revisionRepository,
                           ProjectRepository projectRepository,
                           OrganizationMemberRepository memberRepository,
                           UserRepository userRepository,
                           AccessControlService accessControl,
                           AuditService auditService) {
        this.approvalRepository = approvalRepository;
        this.migrationRepository = migrationRepository;
        this.revisionRepository = revisionRepository;
        this.projectRepository = projectRepository;
        this.memberRepository = memberRepository;
        this.userRepository = userRepository;
        this.accessControl = accessControl;
        this.auditService = auditService;
    }

    @Transactional
    public void submitForApproval(AuthenticatedUser actor, UUID migrationId) {
        MigrationEntity migration = requireMigration(migrationId);
        ProjectEntity project = requireProject(migration.getProjectId());
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);

        if (!List.of("ANALYZED", "CHANGES_REQUESTED", "REJECTED").contains(migration.getStatus())) {
            throw ApiException.conflict("INVALID_STATE",
                    "Migration must complete analysis before being submitted for approval.");
        }
        migration.setStatus("PENDING_APPROVAL");
        migrationRepository.save(migration);

        auditService.record(project.getOrganizationId(), project.getId(), actor, member.getRole().name(),
                "MIGRATION", migration.getId(), "APPROVAL_SUBMITTED",
                Map.of(
                        "riskScore", migration.getRiskScore() == null ? -1 : migration.getRiskScore(),
                        "severity", migration.getSeverity() == null ? "UNKNOWN" : migration.getSeverity()
                ));
    }

    @Transactional
    public ApprovalDto decide(AuthenticatedUser actor, UUID migrationId, ApprovalDecisionRequest req) {
        MigrationEntity migration = requireMigration(migrationId);
        ProjectEntity project = requireProject(migration.getProjectId());
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.REVIEWER);

        MigrationRevisionEntity rev = revisionRepository.findByIdAndMigrationId(req.revisionId(), migrationId)
                .orElseThrow(() -> ApiException.notFound("Revision not found for this migration."));

        if (!rev.getId().equals(migration.getLatestRevisionId())) {
            throw ApiException.conflict("STALE_REVISION",
                    "This revision is no longer the latest revision. Review the latest SQL before deciding.");
        }
        // Cryptographic checksum binding: approval applies strictly to exact analyzed SQL content
        if (!rev.getContentHash().equalsIgnoreCase(req.contentHash().trim())) {
            throw ApiException.conflict("CHECKSUM_MISMATCH",
                    "SQL checksum mismatch. The migration content changed since your view loaded.");
        }
        if ("QUEUED".equals(migration.getStatus()) || "ANALYZING".equals(migration.getStatus())
                || "DRAFT".equals(migration.getStatus()) || "ANALYSIS_FAILED".equals(migration.getStatus())) {
            throw ApiException.conflict("ANALYSIS_REQUIRED",
                    "Complete risk analysis on this revision before recording an approval decision.");
        }

        boolean isCritical = "CRITICAL".equals(migration.getSeverity());
        boolean requestedOverride = Boolean.TRUE.equals(req.overrideCritical());
        if ("APPROVED".equals(req.decision()) && isCritical) {
            if (!requestedOverride) {
                throw ApiException.conflict("CRITICAL_OVERRIDE_REQUIRED",
                        "CRITICAL migrations require explicit Admin/Owner override with justification.");
            }
            if (!member.getRole().atLeast(OrgRole.ADMIN)) {
                throw ApiException.forbidden("Only an ADMIN or OWNER can override a CRITICAL migration.");
            }
            if (req.comment() == null || req.comment().isBlank()) {
                throw ApiException.badRequest("JUSTIFICATION_REQUIRED",
                        "A written justification comment is mandatory to override a CRITICAL migration.");
            }
        }

        MigrationApprovalEntity approval = new MigrationApprovalEntity(
                UUID.randomUUID(),
                migrationId,
                rev.getId(),
                rev.getContentHash(),
                actor.id(),
                req.decision(),
                requestedOverride && isCritical && "APPROVED".equals(req.decision()),
                req.comment() != null ? req.comment().trim() : null,
                Instant.now()
        );
        approvalRepository.save(approval);

        migration.setStatus(req.decision());
        migrationRepository.save(migration);

        auditService.record(project.getOrganizationId(), project.getId(), actor, member.getRole().name(),
                "MIGRATION_APPROVAL", approval.getId(), "APPROVAL_" + req.decision(),
                Map.of(
                        "migrationId", migrationId.toString(),
                        "revisionNumber", rev.getRevisionNumber(),
                        "contentHash", rev.getContentHash(),
                        "overrideCritical", approval.isOverrideCritical()
                ));

        return toDto(approval);
    }

    @Transactional(readOnly = true)
    public List<ApprovalDto> listHistory(AuthenticatedUser actor, UUID migrationId) {
        MigrationEntity migration = requireMigration(migrationId);
        ProjectEntity project = requireProject(migration.getProjectId());
        accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        return approvalRepository.findByMigrationIdOrderByCreatedAtDesc(migrationId).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<PendingApprovalItem> listPendingQueue(AuthenticatedUser actor) {
        List<UUID> orgIds = memberRepository.findByUserId(actor.id()).stream()
                .map(OrganizationMemberEntity::getOrganizationId)
                .toList();
        if (orgIds.isEmpty()) return List.of();

        List<ProjectEntity> projects = projectRepository.findByOrganizationIdInOrderByCreatedAtDesc(orgIds);
        if (projects.isEmpty()) return List.of();

        Map<UUID, String> projectNames = new HashMap<>();
        List<UUID> projectIds = new ArrayList<>();
        for (ProjectEntity p : projects) {
            projectNames.put(p.getId(), p.getName());
            projectIds.add(p.getId());
        }

        return migrationRepository
                .findByProjectIdInAndStatusOrderByRiskScoreDescUpdatedAtAsc(projectIds, "PENDING_APPROVAL")
                .stream()
                .map(m -> {
                    MigrationRevisionEntity rev = m.getLatestRevisionId() == null
                            ? null
                            : revisionRepository.findById(m.getLatestRevisionId()).orElse(null);
                    if (rev == null) return null;
                    return new PendingApprovalItem(
                            m.getId(), m.getProjectId(), projectNames.getOrDefault(m.getProjectId(), "Project"),
                            m.getTitle(), rev.getId(), rev.getRevisionNumber(), rev.getContentHash(),
                            m.getRiskScore(), m.getSeverity(), m.getLatestJobId(), m.getVersion(), m.getUpdatedAt()
                    );
                })
                .filter(Objects::nonNull)
                .toList();
    }

    private ApprovalDto toDto(MigrationApprovalEntity a) {
        UserEntity reviewer = userRepository.findById(a.getReviewerId()).orElse(null);
        return new ApprovalDto(
                a.getId(), a.getMigrationId(), a.getRevisionId(), a.getApprovedContentHash(),
                a.getReviewerId(),
                reviewer != null ? reviewer.getEmail() : "unknown",
                reviewer != null ? reviewer.getFullName() : "Unknown",
                a.getDecision(), a.isOverrideCritical(), a.getComment(), a.getCreatedAt()
        );
    }

    private MigrationEntity requireMigration(UUID id) {
        return migrationRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Migration not found."));
    }

    private ProjectEntity requireProject(UUID id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Project not found."));
    }
}
