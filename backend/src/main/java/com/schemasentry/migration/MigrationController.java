package com.schemasentry.migration;

import com.schemasentry.auth.AuthenticatedUser;
import com.schemasentry.migration.MigrationDtos.*;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class MigrationController {

    private final MigrationService migrationService;

    public MigrationController(MigrationService migrationService) {
        this.migrationService = migrationService;
    }

    @GetMapping("/projects/{projectId}/migrations")
    public Page<MigrationSummaryDto> list(@AuthenticationPrincipal AuthenticatedUser user,
                                          @PathVariable UUID projectId,
                                          @RequestParam(required = false) String status,
                                          @RequestParam(required = false) String severity,
                                          @RequestParam(required = false) UUID connectionId,
                                          @RequestParam(required = false) String q,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size) {
        return migrationService.listByProject(user, projectId, status, severity, connectionId, q, page, size);
    }

    @PostMapping("/projects/{projectId}/migrations")
    public ResponseEntity<MigrationDetailDto> create(@AuthenticationPrincipal AuthenticatedUser user,
                                                     @PathVariable UUID projectId,
                                                     @Valid @RequestBody CreateMigrationRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(migrationService.create(user, projectId, req));
    }

    @GetMapping("/migrations/{migrationId}")
    public MigrationDetailDto get(@AuthenticationPrincipal AuthenticatedUser user,
                                  @PathVariable UUID migrationId) {
        return migrationService.getDetail(user, migrationId);
    }

    @PostMapping("/migrations/{migrationId}/revisions")
    public ResponseEntity<MigrationDetailDto> addRevision(@AuthenticationPrincipal AuthenticatedUser user,
                                                          @PathVariable UUID migrationId,
                                                          @Valid @RequestBody CreateRevisionRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(migrationService.addRevision(user, migrationId, req));
    }

    @GetMapping("/migrations/{migrationId}/revisions")
    public List<RevisionDto> listRevisions(@AuthenticationPrincipal AuthenticatedUser user,
                                           @PathVariable UUID migrationId) {
        return migrationService.listRevisions(user, migrationId);
    }

    @PostMapping("/migrations/{migrationId}/mark-executed")
    public MigrationSummaryDto markExecuted(@AuthenticationPrincipal AuthenticatedUser user,
                                            @PathVariable UUID migrationId) {
        return migrationService.markExecutedExternally(user, migrationId);
    }

    @GetMapping("/migrations/{migrationId}/export")
    public ExportMigrationResponse export(@AuthenticationPrincipal AuthenticatedUser user,
                                          @PathVariable UUID migrationId) {
        return migrationService.exportSql(user, migrationId);
    }
}
