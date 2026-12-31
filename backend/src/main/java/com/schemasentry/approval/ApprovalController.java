package com.schemasentry.approval;

import com.schemasentry.approval.ApprovalDtos.*;
import com.schemasentry.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class ApprovalController {

    private final ApprovalService approvalService;

    public ApprovalController(ApprovalService approvalService) {
        this.approvalService = approvalService;
    }

    @GetMapping("/approvals/pending")
    public List<PendingApprovalItem> pending(@AuthenticationPrincipal AuthenticatedUser user) {
        return approvalService.listPendingQueue(user);
    }

    @PostMapping("/migrations/{migrationId}/submit")
    public Map<String, String> submit(@AuthenticationPrincipal AuthenticatedUser user,
                                      @PathVariable UUID migrationId) {
        approvalService.submitForApproval(user, migrationId);
        return Map.of("status", "PENDING_APPROVAL");
    }

    @PostMapping("/migrations/{migrationId}/approvals")
    public ResponseEntity<ApprovalDto> decide(@AuthenticationPrincipal AuthenticatedUser user,
                                              @PathVariable UUID migrationId,
                                              @Valid @RequestBody ApprovalDecisionRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(approvalService.decide(user, migrationId, req));
    }

    @GetMapping("/migrations/{migrationId}/approvals")
    public List<ApprovalDto> history(@AuthenticationPrincipal AuthenticatedUser user,
                                     @PathVariable UUID migrationId) {
        return approvalService.listHistory(user, migrationId);
    }
}
