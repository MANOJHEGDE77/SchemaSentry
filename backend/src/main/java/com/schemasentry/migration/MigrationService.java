package com.schemasentry.migration;

import com.schemasentry.audit.AuditService;
import com.schemasentry.auth.*;
import com.schemasentry.common.ApiException;
import com.schemasentry.common.AppProperties;
import com.schemasentry.common.HashUtils;
import com.schemasentry.common.JsonHelper;
import com.schemasentry.connection.DatabaseConnectionEntity;
import com.schemasentry.connection.DatabaseConnectionRepository;
import com.schemasentry.migration.MigrationDtos.*;
import com.schemasentry.project.ProjectEntity;
import com.schemasentry.project.ProjectRepository;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@Service
public class MigrationService {

    private final MigrationRepository migrationRepository;
    private final MigrationRevisionRepository revisionRepository;
    private final ProjectRepository projectRepository;
    private final DatabaseConnectionRepository connectionRepository;
    private final UserRepository userRepository;
    private final AccessControlService accessControl;
    private final AuditService auditService;
    private final JsonHelper jsonHelper;
    private final AppProperties properties;

    public MigrationService(MigrationRepository migrationRepository,
                            MigrationRevisionRepository revisionRepository,
                            ProjectRepository projectRepository,
                            DatabaseConnectionRepository connectionRepository,
                            UserRepository userRepository,
                            AccessControlService accessControl,
                            AuditService auditService,
                            JsonHelper jsonHelper,
                            AppProperties properties) {
        this.migrationRepository = migrationRepository;
        this.revisionRepository = revisionRepository;
        this.projectRepository = projectRepository;
        this.connectionRepository = connectionRepository;
        this.userRepository = userRepository;
        this.accessControl = accessControl;
        this.auditService = auditService;
        this.jsonHelper = jsonHelper;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public Page<MigrationSummaryDto> listByProject(AuthenticatedUser actor, UUID projectId,
                                                   String status, String severity, UUID connectionId,
                                                   String q, int page, int size) {
        ProjectEntity project = requireProject(projectId);
        accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        int safeSize = Math.min(Math.max(size, 1), 100);
        String cleanStatus = blankToNull(status);
        String cleanSeverity = blankToNull(severity);
        String cleanQ = blankToNull(q);

        Specification<MigrationEntity> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("projectId"), projectId));
            if (cleanStatus != null) {
                predicates.add(cb.equal(root.get("status"), cleanStatus));
            }
            if (cleanSeverity != null) {
                predicates.add(cb.equal(root.get("severity"), cleanSeverity));
            }
            if (connectionId != null) {
                predicates.add(cb.equal(root.get("connectionId"), connectionId));
            }
            if (cleanQ != null) {
                predicates.add(cb.like(cb.lower(root.get("title")), "%" + cleanQ.toLowerCase(Locale.ROOT) + "%"));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return migrationRepository.findAll(
                spec,
                PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "updatedAt"))
        ).map(this::toSummaryDto);
    }

    @Transactional
    public MigrationDetailDto create(AuthenticatedUser actor, UUID projectId, CreateMigrationRequest req) {
        ProjectEntity project = requireProject(projectId);
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);

        validatePayloadLimits(req.sqlContent(), req.appCodeSnippets());
        if (req.connectionId() != null) {
            validateConnectionInProject(projectId, req.connectionId());
        }

        Instant now = Instant.now();
        MigrationEntity migration = new MigrationEntity(
                UUID.randomUUID(),
                projectId,
                req.connectionId(),
                req.title().trim(),
                req.description() != null ? req.description().trim() : null,
                actor.id(),
                now
        );

        String hash = HashUtils.sha256Hex(req.sqlContent());
        String snippetsJson = jsonHelper.toJson(req.appCodeSnippets() == null ? List.of() : req.appCodeSnippets());
        MigrationRevisionEntity rev = new MigrationRevisionEntity(
                UUID.randomUUID(),
                migration.getId(),
                1,
                req.sqlContent(),
                hash,
                snippetsJson,
                "Initial migration draft",
                actor.id(),
                now
        );

        migration.setLatestRevisionId(rev.getId());
        migrationRepository.save(migration);
        revisionRepository.save(rev);

        auditService.record(project.getOrganizationId(), projectId, actor, member.getRole().name(),
                "MIGRATION", migration.getId(), "MIGRATION_CREATED",
                Map.of("title", migration.getTitle(), "contentHash", hash, "revisionNumber", 1));

        return new MigrationDetailDto(toSummaryDto(migration), toRevisionDto(rev), member.getRole().name());
    }

    @Transactional(readOnly = true)
    public MigrationDetailDto getDetail(AuthenticatedUser actor, UUID migrationId) {
        MigrationEntity migration = requireMigration(migrationId);
        ProjectEntity project = requireProject(migration.getProjectId());
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        MigrationRevisionEntity rev = revisionRepository
                .findFirstByMigrationIdOrderByRevisionNumberDesc(migrationId)
                .orElseThrow(() -> ApiException.notFound("No revisions found for migration."));
        return new MigrationDetailDto(toSummaryDto(migration), toRevisionDto(rev), member.getRole().name());
    }

    @Transactional
    public MigrationDetailDto addRevision(AuthenticatedUser actor, UUID migrationId, CreateRevisionRequest req) {
        MigrationEntity migration = requireMigration(migrationId);
        ProjectEntity project = requireProject(migration.getProjectId());
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);

        validatePayloadLimits(req.sqlContent(), req.appCodeSnippets());
        if (req.connectionId() != null) {
            validateConnectionInProject(migration.getProjectId(), req.connectionId());
            migration.setConnectionId(req.connectionId());
        }

        MigrationRevisionEntity latest = revisionRepository
                .findFirstByMigrationIdOrderByRevisionNumberDesc(migrationId)
                .orElseThrow(() -> ApiException.notFound("No revisions found."));

        String newHash = HashUtils.sha256Hex(req.sqlContent());
        String snippetsJson = jsonHelper.toJson(req.appCodeSnippets() == null ? List.of() : req.appCodeSnippets());
        int nextNum = latest.getRevisionNumber() + 1;

        MigrationRevisionEntity next = new MigrationRevisionEntity(
                UUID.randomUUID(),
                migrationId,
                nextNum,
                req.sqlContent(),
                newHash,
                snippetsJson,
                req.changeNote() != null ? req.changeNote().trim() : "Updated migration SQL",
                actor.id(),
                Instant.now()
        );
        revisionRepository.save(next);

        boolean hadApproval = "APPROVED".equals(migration.getStatus()) || "PENDING_APPROVAL".equals(migration.getStatus());
        migration.setLatestRevisionId(next.getId());
        // Any new SQL revision invalidates prior approval and requires fresh analysis & review
        migration.setStatus("DRAFT");
        migration.setRiskScore(null);
        migration.setSeverity(null);
        migration.setLatestJobId(null);
        migrationRepository.save(migration);

        auditService.record(project.getOrganizationId(), project.getId(), actor, member.getRole().name(),
                "MIGRATION_REVISION", next.getId(), "REVISION_CREATED",
                Map.of(
                        "migrationId", migrationId.toString(),
                        "revisionNumber", nextNum,
                        "contentHash", newHash,
                        "priorApprovalInvalidated", hadApproval
                ));

        return new MigrationDetailDto(toSummaryDto(migration), toRevisionDto(next), member.getRole().name());
    }

    @Transactional(readOnly = true)
    public List<RevisionDto> listRevisions(AuthenticatedUser actor, UUID migrationId) {
        MigrationEntity migration = requireMigration(migrationId);
        ProjectEntity project = requireProject(migration.getProjectId());
        accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        return revisionRepository.findByMigrationIdOrderByRevisionNumberDesc(migrationId).stream()
                .map(this::toRevisionDto)
                .toList();
    }

    @Transactional
    public MigrationSummaryDto markExecutedExternally(AuthenticatedUser actor, UUID migrationId) {
        MigrationEntity migration = requireMigration(migrationId);
        ProjectEntity project = requireProject(migration.getProjectId());
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.REVIEWER);

        if (!"APPROVED".equals(migration.getStatus())) {
            throw ApiException.conflict("APPROVAL_REQUIRED",
                    "Only explicitly APPROVED migrations can be marked as executed.");
        }
        migration.setStatus("EXECUTED_EXTERNALLY");
        migrationRepository.save(migration);

        auditService.record(project.getOrganizationId(), project.getId(), actor, member.getRole().name(),
                "MIGRATION", migration.getId(), "MIGRATION_MARKED_EXECUTED",
                Map.of("status", "EXECUTED_EXTERNALLY"));
        return toSummaryDto(migration);
    }

    @Transactional(readOnly = true)
    public ExportMigrationResponse exportSql(AuthenticatedUser actor, UUID migrationId) {
        MigrationEntity migration = requireMigration(migrationId);
        ProjectEntity project = requireProject(migration.getProjectId());
        accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);

        if (!"APPROVED".equals(migration.getStatus()) && !"EXECUTED_EXTERNALLY".equals(migration.getStatus())) {
            throw ApiException.conflict("APPROVAL_REQUIRED",
                    "Explicit approval is required before exporting this migration for execution.");
        }
        MigrationRevisionEntity rev = revisionRepository
                .findFirstByMigrationIdOrderByRevisionNumberDesc(migrationId)
                .orElseThrow(() -> ApiException.notFound("Revision not found."));

        List<String> checklist = List.of(
                "Verify target database backup/snapshot is recent and restorable.",
                "Confirm checksum matches approved SQL SHA-256: " + rev.getContentHash(),
                "Test migration against a staging clone with representative row counts.",
                "Prefix locking DDL with SET lock_timeout = '3s'; and SET statement_timeout = '60s';",
                "Run non-transactional DDL (CONCURRENTLY / ALTER TYPE) outside BEGIN/COMMIT blocks."
        );

        return new ExportMigrationResponse(
                migration.getId(),
                migration.getTitle(),
                rev.getRevisionNumber(),
                rev.getContentHash(),
                migration.getStatus(),
                migration.getRiskScore(),
                migration.getSeverity(),
                rev.getSqlContent(),
                checklist
        );
    }

    public MigrationSummaryDto toSummaryDto(MigrationEntity m) {
        String connName = null;
        String env = null;
        if (m.getConnectionId() != null) {
            DatabaseConnectionEntity conn = connectionRepository.findById(m.getConnectionId()).orElse(null);
            if (conn != null) {
                connName = conn.getName();
                env = conn.getEnvironment();
            }
        }
        Integer revNum = null;
        if (m.getLatestRevisionId() != null) {
            revNum = revisionRepository.findById(m.getLatestRevisionId())
                    .map(MigrationRevisionEntity::getRevisionNumber)
                    .orElse(null);
        }
        String creatorEmail = userRepository.findById(m.getCreatedBy())
                .map(UserEntity::getEmail)
                .orElse("unknown");
        return new MigrationSummaryDto(
                m.getId(), m.getProjectId(), m.getConnectionId(), connName, env,
                m.getTitle(), m.getDescription(), m.getStatus(), m.getRiskScore(), m.getSeverity(),
                m.getLatestRevisionId(), revNum, m.getLatestJobId(), m.getVersion(),
                m.getCreatedBy(), creatorEmail, m.getCreatedAt(), m.getUpdatedAt()
        );
    }

    public RevisionDto toRevisionDto(MigrationRevisionEntity r) {
        List<AppCodeSnippetDto> snippets = parseSnippets(r.getAppCodeContext());
        String email = userRepository.findById(r.getCreatedBy())
                .map(UserEntity::getEmail)
                .orElse("unknown");
        return new RevisionDto(
                r.getId(), r.getMigrationId(), r.getRevisionNumber(), r.getSqlContent(),
                r.getContentHash(), snippets, r.getChangeNote(), r.getCreatedBy(), email, r.getCreatedAt()
        );
    }

    public List<AppCodeSnippetDto> parseSnippets(String json) {
        List<AppCodeSnippetDto> out = new ArrayList<>();
        JsonNode node = jsonHelper.readTree(json);
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                String filename = item.path("filename").asString("");
                String content = item.path("content").asString("");
                String lang = item.path("language").isNull() ? null : item.path("language").asString(null);
                if (!filename.isBlank() && !content.isBlank()) {
                    out.add(new AppCodeSnippetDto(filename, lang, content));
                }
            }
        }
        return out;
    }

    private void validatePayloadLimits(String sql, List<AppCodeSnippetDto> snippets) {
        if (sql.getBytes(StandardCharsets.UTF_8).length > properties.limits().maxSqlBytes()) {
            throw ApiException.payloadTooLarge("SQL content exceeds maximum allowed size.");
        }
        if (snippets != null) {
            int totalBytes = 0;
            for (AppCodeSnippetDto s : snippets) {
                totalBytes += s.content().getBytes(StandardCharsets.UTF_8).length;
            }
            if (totalBytes > properties.limits().maxCodeContextBytes()) {
                throw ApiException.payloadTooLarge("Application code context exceeds maximum allowed size.");
            }
        }
    }

    private void validateConnectionInProject(UUID projectId, UUID connectionId) {
        DatabaseConnectionEntity conn = connectionRepository.findById(connectionId)
                .orElseThrow(() -> ApiException.notFound("Target database connection not found."));
        if (!conn.getProjectId().equals(projectId)) {
            throw ApiException.badRequest("CONNECTION_MISMATCH", "Selected database connection belongs to another project.");
        }
    }

    private MigrationEntity requireMigration(UUID id) {
        return migrationRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Migration not found."));
    }

    private ProjectEntity requireProject(UUID id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Project not found."));
    }

    private String blankToNull(String val) {
        return (val == null || val.isBlank()) ? null : val.trim();
    }
}
