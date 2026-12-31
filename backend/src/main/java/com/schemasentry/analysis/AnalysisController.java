package com.schemasentry.analysis;

import com.schemasentry.analysis.AnalysisDtos.*;
import com.schemasentry.auth.AuthenticatedUser;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class AnalysisController {

    private final AnalysisService analysisService;

    public AnalysisController(AnalysisService analysisService) {
        this.analysisService = analysisService;
    }

    @PostMapping("/sql/validate")
    public JsonNode validate(@AuthenticationPrincipal AuthenticatedUser user,
                             @Valid @RequestBody ValidateSqlRequest req) {
        return analysisService.validateSql(user, req);
    }

    @PostMapping("/sql/format")
    public FormatSqlResponse format(@Valid @RequestBody FormatSqlRequest req) {
        return analysisService.formatSql(req);
    }

    @PostMapping("/migrations/{migrationId}/analyze")
    public ResponseEntity<TriggerAnalysisResponse> analyze(@AuthenticationPrincipal AuthenticatedUser user,
                                                           @PathVariable UUID migrationId,
                                                           @RequestBody(required = false) TriggerAnalysisRequest req) {
        TriggerAnalysisResponse res = analysisService.enqueueAnalysis(user, migrationId, req);
        HttpStatus status = res.cacheHit() ? HttpStatus.OK : HttpStatus.ACCEPTED;
        return ResponseEntity.status(status).body(res);
    }

    @GetMapping("/analysis-jobs/{jobId}")
    public JobStatusDto status(@AuthenticationPrincipal AuthenticatedUser user,
                               @PathVariable UUID jobId) {
        return analysisService.getJobStatus(user, jobId);
    }

    @GetMapping("/analysis-jobs/{jobId}/report")
    public AnalysisReportDto report(@AuthenticationPrincipal AuthenticatedUser user,
                                    @PathVariable UUID jobId) {
        return analysisService.getReport(user, jobId);
    }

    @GetMapping("/system/ai-status")
    public JsonNode aiStatus() {
        return analysisService.aiServiceHealth();
    }
}
