package com.schemasentry.project;

import com.schemasentry.auth.AuthenticatedUser;
import com.schemasentry.project.ProjectDtos.*;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects")
public class ProjectController {

    private final ProjectService projectService;

    public ProjectController(ProjectService projectService) {
        this.projectService = projectService;
    }

    @GetMapping
    public List<ProjectDto> list(@AuthenticationPrincipal AuthenticatedUser user) {
        return projectService.listForUser(user);
    }

    @PostMapping
    public ResponseEntity<ProjectDto> create(@AuthenticationPrincipal AuthenticatedUser user,
                                             @Valid @RequestBody CreateProjectRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(projectService.create(user, req));
    }

    @GetMapping("/{projectId}")
    public ProjectDto get(@AuthenticationPrincipal AuthenticatedUser user,
                          @PathVariable UUID projectId) {
        return projectService.get(user, projectId);
    }

    @PatchMapping("/{projectId}")
    public ProjectDto update(@AuthenticationPrincipal AuthenticatedUser user,
                             @PathVariable UUID projectId,
                             @Valid @RequestBody UpdateProjectRequest req) {
        return projectService.update(user, projectId, req);
    }

    @GetMapping("/{projectId}/dashboard")
    public DashboardResponse dashboard(@AuthenticationPrincipal AuthenticatedUser user,
                                       @PathVariable UUID projectId) {
        return projectService.dashboardForProject(user, projectId);
    }
}
