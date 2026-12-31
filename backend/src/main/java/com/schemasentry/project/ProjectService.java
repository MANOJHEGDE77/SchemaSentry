package com.schemasentry.project;

import com.schemasentry.audit.AuditService;
import com.schemasentry.auth.*;
import com.schemasentry.common.ApiException;
import com.schemasentry.common.AppProperties;
import com.schemasentry.common.HashUtils;
import com.schemasentry.connection.DatabaseConnectionRepository;
import com.schemasentry.migration.MigrationEntity;
import com.schemasentry.migration.MigrationRepository;
import com.schemasentry.project.ProjectDtos.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Service
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final OrganizationMemberRepository memberRepository;
    private final MigrationRepository migrationRepository;
    private final DatabaseConnectionRepository connectionRepository;
    private final AccessControlService accessControl;
    private final AuditService auditService;
    private final AppProperties properties;

    public ProjectService(ProjectRepository projectRepository,
                          OrganizationMemberRepository memberRepository,
                          MigrationRepository migrationRepository,
                          DatabaseConnectionRepository connectionRepository,
                          AccessControlService accessControl,
                          AuditService auditService,
                          AppProperties properties) {
        this.projectRepository = projectRepository;
        this.memberRepository = memberRepository;
        this.migrationRepository = migrationRepository;
        this.connectionRepository = connectionRepository;
        this.accessControl = accessControl;
        this.auditService = auditService;
        this.properties = properties;
    }

    @Transactional(readOnly = true)
    public List<ProjectDto> listForUser(AuthenticatedUser actor) {
        List<OrganizationMemberEntity> memberships = memberRepository.findByUserId(actor.id());
        if (memberships.isEmpty()) return List.of();

        Map<UUID, String> roles = new HashMap<>();
        List<UUID> orgIds = new ArrayList<>();
        for (OrganizationMemberEntity m : memberships) {
            orgIds.add(m.getOrganizationId());
            roles.put(m.getOrganizationId(), m.getRole().name());
        }

        return projectRepository.findByOrganizationIdInOrderByCreatedAtDesc(orgIds).stream()
                .map(p -> toDto(p, roles.getOrDefault(p.getOrganizationId(), "DEVELOPER")))
                .toList();
    }

    @Transactional
    public ProjectDto create(AuthenticatedUser actor, CreateProjectRequest req) {
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), req.organizationId(), OrgRole.ADMIN);
        String name = req.name().trim();
        String slug = uniqueSlug(req.organizationId(), name);
        ProjectEntity project = new ProjectEntity(
                UUID.randomUUID(), req.organizationId(), name, slug,
                req.description() != null ? req.description().trim() : null,
                actor.id(), Instant.now()
        );
        projectRepository.save(project);
        auditService.record(req.organizationId(), project.getId(), actor, member.getRole().name(),
                "PROJECT", project.getId(), "PROJECT_CREATED", Map.of("name", name, "slug", slug));
        return toDto(project, member.getRole().name());
    }

    @Transactional(readOnly = true)
    public ProjectDto get(AuthenticatedUser actor, UUID projectId) {
        ProjectEntity project = requireProject(projectId);
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        return toDto(project, member.getRole().name());
    }

    @Transactional
    public ProjectDto update(AuthenticatedUser actor, UUID projectId, UpdateProjectRequest req) {
        ProjectEntity project = requireProject(projectId);
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.ADMIN);
        if (req.name() != null && !req.name().isBlank()) project.setName(req.name().trim());
        if (req.description() != null) project.setDescription(req.description().trim());
        projectRepository.save(project);
        auditService.record(project.getOrganizationId(), projectId, actor, member.getRole().name(),
                "PROJECT", projectId, "PROJECT_UPDATED", Map.of("name", project.getName()));
        return toDto(project, member.getRole().name());
    }

    @Transactional(readOnly = true)
    public DashboardResponse dashboardForProject(AuthenticatedUser actor, UUID projectId) {
        ProjectEntity project = requireProject(projectId);
        accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);

        long totalMigrations = migrationRepository.countByProjectId(projectId);
        long totalAnalyzed = migrationRepository.countByProjectIdAndRiskScoreIsNotNull(projectId);
        long highRiskCount = migrationRepository.countByProjectIdAndSeverityIn(projectId, List.of("HIGH", "CRITICAL"));
        long pendingApprovals = migrationRepository.countByProjectIdAndStatus(projectId, "PENDING_APPROVAL");
        double avgRisk = Math.round(
                Optional.ofNullable(migrationRepository.averageRiskScoreByProject(projectId)).orElse(0.0) * 10.0
        ) / 10.0;

        Map<String, Long> dist = new LinkedHashMap<>();
        dist.put("LOW", 0L);
        dist.put("MEDIUM", 0L);
        dist.put("HIGH", 0L);
        dist.put("CRITICAL", 0L);
        for (Object[] row : migrationRepository.countBySeverityGrouped(projectId)) {
            if (row[0] != null && row[1] != null) {
                dist.put(row[0].toString(), ((Number) row[1]).longValue());
            }
        }

        List<RecentMigrationItem> recent = migrationRepository.findTop8ByProjectIdOrderByUpdatedAtDesc(projectId)
                .stream()
                .map(m -> toRecentItem(m, project.getName()))
                .toList();

        List<RecentMigrationItem> pending = migrationRepository
                .findByProjectIdInAndStatusOrderByRiskScoreDescUpdatedAtAsc(List.of(projectId), "PENDING_APPROVAL")
                .stream()
                .limit(6)
                .map(m -> toRecentItem(m, project.getName()))
                .toList();

        return new DashboardResponse(totalMigrations, totalAnalyzed, highRiskCount, pendingApprovals,
                avgRisk, dist, recent, pending, currentPolicy());
    }

    public PolicyDto currentPolicy() {
        return new PolicyDto(
                properties.risk().mediumThreshold(),
                properties.risk().highThreshold(),
                properties.risk().criticalThreshold(),
                properties.risk().requireApprovalScore(),
                properties.jobs().maxConcurrentJobs(),
                properties.ai().rulesetVersion()
        );
    }

    private RecentMigrationItem toRecentItem(MigrationEntity m, String projectName) {
        return new RecentMigrationItem(
                m.getId(), m.getProjectId(), projectName, m.getTitle(), m.getStatus(),
                m.getRiskScore(), m.getSeverity(), m.getLatestJobId(), m.getUpdatedAt()
        );
    }

    private ProjectDto toDto(ProjectEntity p, String role) {
        return new ProjectDto(
                p.getId(), p.getOrganizationId(), p.getName(), p.getSlug(), p.getDescription(),
                role, migrationRepository.countByProjectId(p.getId()),
                connectionRepository.countByProjectId(p.getId()),
                p.getCreatedAt(), p.getUpdatedAt()
        );
    }

    private ProjectEntity requireProject(UUID id) {
        return projectRepository.findById(id)
                .orElseThrow(() -> ApiException.notFound("Project not found."));
    }

    private String uniqueSlug(UUID orgId, String name) {
        String base = HashUtils.slugify(name);
        String candidate = base;
        int attempt = 1;
        while (projectRepository.existsByOrganizationIdAndSlug(orgId, candidate)) {
            candidate = base + "-" + attempt++;
        }
        return candidate;
    }
}
