package com.schemasentry.analysis;

import com.schemasentry.analysis.AnalysisDtos.*;
import com.schemasentry.audit.AuditService;
import com.schemasentry.auth.*;
import com.schemasentry.common.*;
import com.schemasentry.connection.DatabaseConnectionRepository;
import com.schemasentry.connection.SchemaSnapshotEntity;
import com.schemasentry.connection.SchemaSnapshotRepository;
import com.schemasentry.migration.MigrationEntity;
import com.schemasentry.migration.MigrationRepository;
import com.schemasentry.migration.MigrationRevisionEntity;
import com.schemasentry.migration.MigrationRevisionRepository;
import com.schemasentry.project.ProjectEntity;
import com.schemasentry.project.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@Service
public class AnalysisService {

    private final AnalysisJobRepository jobRepository;
    private final AnalysisFindingRepository findingRepository;
    private final MigrationRepository migrationRepository;
    private final MigrationRevisionRepository revisionRepository;
    private final DatabaseConnectionRepository connectionRepository;
    private final SchemaSnapshotRepository snapshotRepository;
    private final ProjectRepository projectRepository;
    private final AccessControlService accessControl;
    private final AiServiceClient aiClient;
    private final AuditService auditService;
    private final JsonHelper jsonHelper;
    private final AppProperties properties;

    public AnalysisService(AnalysisJobRepository jobRepository,
                           AnalysisFindingRepository findingRepository,
                           MigrationRepository migrationRepository,
                           MigrationRevisionRepository revisionRepository,
                           DatabaseConnectionRepository connectionRepository,
                           SchemaSnapshotRepository snapshotRepository,
                           ProjectRepository projectRepository,
                           AccessControlService accessControl,
                           AiServiceClient aiClient,
                           AuditService auditService,
                           JsonHelper jsonHelper,
                           AppProperties properties) {
        this.jobRepository = jobRepository;
        this.findingRepository = findingRepository;
        this.migrationRepository = migrationRepository;
        this.revisionRepository = revisionRepository;
        this.connectionRepository = connectionRepository;
        this.snapshotRepository = snapshotRepository;
        this.projectRepository = projectRepository;
        this.accessControl = accessControl;
        this.aiClient = aiClient;
        this.auditService = auditService;
        this.jsonHelper = jsonHelper;
        this.properties = properties;
    }

    public JsonNode validateSql(AuthenticatedUser actor, ValidateSqlRequest req) {
        if (req.sqlContent().getBytes(StandardCharsets.UTF_8).length > properties.limits().maxSqlBytes()) {
            throw ApiException.payloadTooLarge("SQL content exceeds maximum allowed size.");
        }
        Object snapshotObj = null;
        if (req.connectionId() != null) {
            var conn = connectionRepository.findById(req.connectionId())
                    .orElseThrow(() -> ApiException.notFound("Connection not found."));
            var project = projectRepository.findById(conn.getProjectId())
                    .orElseThrow(() -> ApiException.notFound("Project not found."));
            accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
            SchemaSnapshotEntity snap = snapshotRepository
                    .findFirstByConnectionIdOrderByCapturedAtDesc(conn.getId()).orElse(null);
            if (snap != null) {
                snapshotObj = jsonHelper.readTree(snap.getSchemaJson());
            }
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sqlContent", req.sqlContent());
        payload.put("schemaSnapshot", snapshotObj);
        payload.put("appCodeSnippets", req.appCodeSnippets() == null ? List.of() : req.appCodeSnippets());
        try {
            return aiClient.validateSql(payload, CorrelationIdFilter.current());
        } catch (AiServiceClient.AiCallException ex) {
            throw ApiException.badGateway(ex.getErrorCode(), ex.getMessage());
        }
    }

    public FormatSqlResponse formatSql(FormatSqlRequest req) {
        if (req.sqlContent().getBytes(StandardCharsets.UTF_8).length > properties.limits().maxSqlBytes()) {
            throw ApiException.payloadTooLarge("SQL content exceeds maximum allowed size.");
        }
        try {
            JsonNode res = aiClient.formatSql(Map.of("sqlContent", req.sqlContent()), CorrelationIdFilter.current());
            return new FormatSqlResponse(res.path("formattedSql").asString(req.sqlContent()));
        } catch (AiServiceClient.AiCallException ex) {
            throw ApiException.badGateway(ex.getErrorCode(), ex.getMessage());
        }
    }

    @Transactional
    public TriggerAnalysisResponse enqueueAnalysis(AuthenticatedUser actor, UUID migrationId,
                                                   TriggerAnalysisRequest req) {
        MigrationEntity migration = migrationRepository.findById(migrationId)
                .orElseThrow(() -> ApiException.notFound("Migration not found."));
        ProjectEntity project = projectRepository.findById(migration.getProjectId())
                .orElseThrow(() -> ApiException.notFound("Project not found."));
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);

        UUID targetRevId = (req != null && req.revisionId() != null)
                ? req.revisionId()
                : migration.getLatestRevisionId();
        MigrationRevisionEntity rev = revisionRepository.findByIdAndMigrationId(targetRevId, migrationId)
                .orElseThrow(() -> ApiException.notFound("Revision not found for this migration."));

        boolean includeAi = req == null || req.includeAi() == null || req.includeAi();
        boolean force = req != null && Boolean.TRUE.equals(req.force());

        SchemaSnapshotEntity snapshot = null;
        if (migration.getConnectionId() != null) {
            snapshot = snapshotRepository
                    .findFirstByConnectionIdOrderByCapturedAtDesc(migration.getConnectionId())
                    .orElse(null);
        }
        String snapshotHash = snapshot != null ? snapshot.getSnapshotHash() : "none";
        String codeHash = HashUtils.sha256Hex(rev.getAppCodeContext());
        String cacheKey = HashUtils.sha256Hex(
                rev.getContentHash() + "|" + snapshotHash + "|" + codeHash + "|"
                        + properties.ai().rulesetVersion() + "|" + includeAi
        );

        // Deduplicate an in-flight identical analysis job
        var active = jobRepository.findFirstByCacheKeyAndStatusInOrderByCreatedAtDesc(
                cacheKey, List.of("QUEUED", "RUNNING"));
        if (active.isPresent()) {
            AnalysisJobEntity existing = active.get();
            return new TriggerAnalysisResponse(existing.getId(), migrationId, rev.getId(),
                    existing.getStatus(), false, true, existing.getCorrelationId());
        }

        // Reuse completed cached job (only if AI status was OK when AI is requested)
        if (!force) {
            var cached = jobRepository.findReusableCachedJob(cacheKey, includeAi);
            if (cached.isPresent()) {
                AnalysisJobEntity hit = cached.get();
                if (rev.getId().equals(migration.getLatestRevisionId())) {
                    migration.setLatestJobId(hit.getId());
                    migration.setRiskScore(hit.getFinalScore());
                    migration.setSeverity(hit.getSeverity());
                    if ("DRAFT".equals(migration.getStatus()) || "ANALYSIS_FAILED".equals(migration.getStatus())) {
                        migration.setStatus("ANALYZED");
                    }
                    migrationRepository.save(migration);
                }
                auditService.record(project.getOrganizationId(), project.getId(), actor, member.getRole().name(),
                        "ANALYSIS_JOB", hit.getId(), "ANALYSIS_CACHE_HIT",
                        Map.of("migrationId", migrationId.toString(), "cacheKey", cacheKey));
                return new TriggerAnalysisResponse(hit.getId(), migrationId, rev.getId(),
                        hit.getStatus(), true, false, hit.getCorrelationId());
            }
        }

        String correlationId = CorrelationIdFilter.current();
        AnalysisJobEntity job = new AnalysisJobEntity(
                UUID.randomUUID(),
                migrationId,
                rev.getId(),
                snapshot != null ? snapshot.getId() : null,
                cacheKey,
                includeAi,
                properties.jobs().maxAttempts(),
                correlationId,
                Instant.now()
        );
        jobRepository.save(job);

        if (rev.getId().equals(migration.getLatestRevisionId())) {
            migration.setLatestJobId(job.getId());
            migration.setStatus("QUEUED");
            migrationRepository.save(migration);
        }

        auditService.record(project.getOrganizationId(), project.getId(), actor, member.getRole().name(),
                "ANALYSIS_JOB", job.getId(), "ANALYSIS_ENQUEUED",
                Map.of("migrationId", migrationId.toString(), "revisionNumber", rev.getRevisionNumber(), "includeAi", includeAi));

        return new TriggerAnalysisResponse(job.getId(), migrationId, rev.getId(),
                job.getStatus(), false, false, correlationId);
    }

    @Transactional(readOnly = true)
    public JobStatusDto getJobStatus(AuthenticatedUser actor, UUID jobId) {
        AnalysisJobEntity job = requireAuthorizedJob(actor, jobId);
        return new JobStatusDto(
                job.getId(), job.getMigrationId(), job.getRevisionId(), job.getStatus(),
                job.getAttemptCount(), job.getMaxAttempts(), job.getAiProviderStatus(),
                job.getErrorCode(), job.getErrorMessage(), job.getCorrelationId(),
                job.getStartedAt(), job.getCompletedAt(), job.getUpdatedAt()
        );
    }

    @Transactional(readOnly = true)
    public AnalysisReportDto getReport(AuthenticatedUser actor, UUID jobId) {
        AnalysisJobEntity job = requireAuthorizedJob(actor, jobId);
        MigrationEntity migration = migrationRepository.findById(job.getMigrationId())
                .orElseThrow(() -> ApiException.notFound("Migration not found."));
        MigrationRevisionEntity rev = revisionRepository.findById(job.getRevisionId())
                .orElseThrow(() -> ApiException.notFound("Revision not found."));

        List<FindingDto> findings = findingRepository.findByJobId(jobId).stream()
                .sorted(Comparator.comparingInt(AnalysisService::severityRank).reversed()
                        .thenComparingInt(AnalysisFindingEntity::getScoreImpact).reversed())
                .map(f -> new FindingDto(
                        f.getId(), f.getRuleCode(), f.getCategory(), f.getSeverity(), f.getSource(),
                        f.getLineStart(), f.getLineEnd(), f.getAffectedObject(), f.getTitle(),
                        f.getDescription(), f.getEvidenceSql(), f.getMitigation(), f.getScoreImpact()
                ))
                .toList();

        return new AnalysisReportDto(
                job.getId(), migration.getId(), migration.getTitle(), migration.getStatus(),
                rev.getId(), rev.getRevisionNumber(), rev.getContentHash(), job.getSchemaSnapshotId(),
                job.getStatus(), job.getAiProviderStatus(), job.getDeterministicScore(),
                job.getAiAdjustment(), job.getFinalScore(), job.getSeverity(),
                job.getSummaryExplanation(), findings,
                jsonHelper.readTree(job.getLockAnalysisJson()),
                jsonHelper.readTree(job.getSchemaImpactJson()),
                jsonHelper.readTree(job.getAppCompatibilityJson()),
                jsonHelper.readTree(job.getRecommendationsJson()),
                job.getExecutionNotes(), job.getModelVersion(), job.getRulesetVersion(),
                job.getDurationMs(), job.getCorrelationId(), job.getCompletedAt()
        );
    }

    public JsonNode aiServiceHealth() {
        return aiClient.healthInfo();
    }

    private AnalysisJobEntity requireAuthorizedJob(AuthenticatedUser actor, UUID jobId) {
        AnalysisJobEntity job = jobRepository.findById(jobId)
                .orElseThrow(() -> ApiException.notFound("Analysis job not found."));
        MigrationEntity migration = migrationRepository.findById(job.getMigrationId())
                .orElseThrow(() -> ApiException.notFound("Migration not found."));
        ProjectEntity project = projectRepository.findById(migration.getProjectId())
                .orElseThrow(() -> ApiException.notFound("Project not found."));
        accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        return job;
    }

    private static int severityRank(AnalysisFindingEntity f) {
        return switch (f.getSeverity()) {
            case "CRITICAL" -> 4;
            case "HIGH" -> 3;
            case "MEDIUM" -> 2;
            default -> 1;
        };
    }
}
