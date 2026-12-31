package com.schemasentry.audit;

import com.schemasentry.auth.AccessControlService;
import com.schemasentry.auth.AuthenticatedUser;
import com.schemasentry.auth.OrgRole;
import com.schemasentry.common.ApiException;
import com.schemasentry.common.JsonHelper;
import com.schemasentry.project.ProjectEntity;
import com.schemasentry.project.ProjectRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/audit-logs")
public class AuditController {

    private final AuditLogRepository auditLogRepository;
    private final ProjectRepository projectRepository;
    private final AccessControlService accessControl;
    private final JsonHelper jsonHelper;

    public AuditController(AuditLogRepository auditLogRepository,
                           ProjectRepository projectRepository,
                           AccessControlService accessControl,
                           JsonHelper jsonHelper) {
        this.auditLogRepository = auditLogRepository;
        this.projectRepository = projectRepository;
        this.accessControl = accessControl;
        this.jsonHelper = jsonHelper;
    }

    @GetMapping
    public Page<AuditDtos.AuditLogDto> list(@AuthenticationPrincipal AuthenticatedUser user,
                                            @PathVariable UUID projectId,
                                            @RequestParam(required = false) String action,
                                            @RequestParam(required = false) String entityType,
                                            @RequestParam(required = false) String correlationId,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "30") int size) {
        ProjectEntity project = projectRepository.findById(projectId)
                .orElseThrow(() -> ApiException.notFound("Project not found."));
        accessControl.requireOrgRole(user.id(), project.getOrganizationId(), OrgRole.DEVELOPER);

        int safeSize = Math.min(Math.max(size, 1), 100);
        return auditLogRepository.searchByProject(
                projectId,
                emptyToNull(action),
                emptyToNull(entityType),
                emptyToNull(correlationId),
                PageRequest.of(Math.max(page, 0), safeSize)
        ).map(a -> new AuditDtos.AuditLogDto(
                a.getId(), a.getProjectId(), a.getActorId(), a.getActorEmail(),
                a.getActorRole(), a.getEntityType(), a.getEntityId(), a.getAction(),
                jsonHelper.readTree(a.getMetadataJson()), a.getCorrelationId(), a.getCreatedAt()
        ));
    }

    private String emptyToNull(String value) {
        return (value == null || value.isBlank()) ? null : value.trim();
    }
}
