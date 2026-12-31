package com.schemasentry.analysis;

import com.schemasentry.audit.AuditService;
import com.schemasentry.common.AppProperties;
import com.schemasentry.common.JsonHelper;
import com.schemasentry.connection.SchemaSnapshotEntity;
import com.schemasentry.connection.SchemaSnapshotRepository;
import com.schemasentry.migration.MigrationEntity;
import com.schemasentry.migration.MigrationRepository;
import com.schemasentry.migration.MigrationRevisionEntity;
import com.schemasentry.migration.MigrationRevisionRepository;
import com.schemasentry.migration.MigrationService;
import com.schemasentry.project.ProjectEntity;
import com.schemasentry.project.ProjectRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

import java.lang.management.ManagementFactory;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;

@Component
public class AnalysisJobWorker {

    private static final Logger log = LoggerFactory.getLogger(AnalysisJobWorker.class);

    private final JdbcTemplate jdbcTemplate;
    private final AnalysisJobRepository jobRepository;
    private final AnalysisFindingRepository findingRepository;
    private final MigrationRepository migrationRepository;
    private final MigrationRevisionRepository revisionRepository;
    private final SchemaSnapshotRepository snapshotRepository;
    private final ProjectRepository projectRepository;
    private final MigrationService migrationService;
    private final AiServiceClient aiClient;
    private final AuditService auditService;
    private final JsonHelper jsonHelper;
    private final AppProperties properties;
    private final TransactionTemplate transactionTemplate;
    private final Semaphore permits;
    private final String workerId;

    public AnalysisJobWorker(JdbcTemplate jdbcTemplate,
                             AnalysisJobRepository jobRepository,
                             AnalysisFindingRepository findingRepository,
                             MigrationRepository migrationRepository,
                             MigrationRevisionRepository revisionRepository,
                             SchemaSnapshotRepository snapshotRepository,
                             ProjectRepository projectRepository,
                             MigrationService migrationService,
                             AiServiceClient aiClient,
                             AuditService auditService,
                             JsonHelper jsonHelper,
                             AppProperties properties,
                             TransactionTemplate transactionTemplate) {
        this.jdbcTemplate = jdbcTemplate;
        this.jobRepository = jobRepository;
        this.findingRepository = findingRepository;
        this.migrationRepository = migrationRepository;
        this.revisionRepository = revisionRepository;
        this.snapshotRepository = snapshotRepository;
        this.projectRepository = projectRepository;
        this.migrationService = migrationService;
        this.aiClient = aiClient;
        this.auditService = auditService;
        this.jsonHelper = jsonHelper;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
        this.permits = new Semaphore(Math.max(1, properties.jobs().maxConcurrentJobs()));
        this.workerId = ManagementFactory.getRuntimeMXBean().getName() + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @Scheduled(fixedDelayString = "${schemasentry.jobs.poll-delay-ms:1000}")
    public void poll() {
        if (!properties.jobs().enabled()) {
            return;
        }
        try {
            reclaimExpiredLeases();
            int available = permits.availablePermits();
            if (available <= 0) {
                return;
            }
            List<UUID> claimedIds = claimQueuedJobs(available);
            for (UUID jobId : claimedIds) {
                if (!permits.tryAcquire()) {
                    // Release claim cleanly back to QUEUED if permit vanished
                    jdbcTemplate.update(
                            "UPDATE analysis_jobs SET status = 'QUEUED', locked_by = NULL, locked_at = NULL, lease_expires_at = NULL WHERE id = ? AND locked_by = ?",
                            jobId, workerId
                    );
                    continue;
                }
                Thread.ofVirtual().name("analysis-worker-" + jobId.toString().substring(0, 8)).start(() -> {
                    try {
                        processJob(jobId);
                    } finally {
                        permits.release();
                    }
                });
            }
        } catch (Exception ex) {
            log.warn("Analysis job poll cycle error: {}", ex.getMessage());
        }
    }

    /** Atomically reclaims jobs whose worker crashed or exceeded lease timeout. */
    public void reclaimExpiredLeases() {
        int requeued = jdbcTemplate.update("""
                UPDATE analysis_jobs
                SET status = CASE WHEN attempt_count < max_attempts THEN 'QUEUED' ELSE 'FAILED' END,
                    error_code = CASE WHEN attempt_count < max_attempts THEN NULL ELSE 'WORKER_LEASE_EXPIRED' END,
                    error_message = CASE WHEN attempt_count < max_attempts THEN NULL ELSE 'Analysis worker lease expired after max attempts.' END,
                    next_attempt_at = NOW() + INTERVAL '5 seconds',
                    locked_by = NULL,
                    locked_at = NULL,
                    lease_expires_at = NULL,
                    updated_at = NOW()
                WHERE status = 'RUNNING'
                  AND lease_expires_at < NOW()
                """);
        if (requeued > 0) {
            log.info("Recovered {} expired analysis job lease(s)", requeued);
        }
    }

    /** Safe concurrent PostgreSQL claiming via FOR UPDATE SKIP LOCKED. */
    public List<UUID> claimQueuedJobs(int limit) {
        int leaseSeconds = Math.max(15, properties.jobs().leaseSeconds());
        return jdbcTemplate.query(
                """
                UPDATE analysis_jobs
                SET status = 'RUNNING',
                    locked_by = ?,
                    locked_at = NOW(),
                    started_at = COALESCE(started_at, NOW()),
                    lease_expires_at = NOW() + (? * INTERVAL '1 second'),
                    attempt_count = attempt_count + 1,
                    updated_at = NOW()
                WHERE id IN (
                    SELECT id FROM analysis_jobs
                    WHERE status = 'QUEUED'
                      AND next_attempt_at <= NOW()
                    ORDER BY created_at ASC
                    LIMIT ?
                    FOR UPDATE SKIP LOCKED
                )
                RETURNING id
                """,
                (rs, rowNum) -> UUID.fromString(rs.getString("id")),
                workerId, leaseSeconds, limit
        );
    }

    private void processJob(UUID jobId) {
        AnalysisJobEntity job = jobRepository.findById(jobId).orElse(null);
        if (job == null) return;

        MigrationEntity migration = migrationRepository.findById(job.getMigrationId()).orElse(null);
        MigrationRevisionEntity revision = revisionRepository.findById(job.getRevisionId()).orElse(null);
        if (migration == null || revision == null) {
            markFailed(jobId, "MISSING_MIGRATION", "Migration or revision no longer exists.", false, job.getAttemptCount(), job.getMaxAttempts());
            return;
        }

        // Reflect active analysis on parent migration if still latest revision
        jdbcTemplate.update(
                "UPDATE migrations SET status = 'ANALYZING', updated_at = NOW() WHERE id = ? AND latest_revision_id = ? AND status IN ('QUEUED', 'ANALYZING')",
                migration.getId(), revision.getId()
        );

        Object snapshotObj = null;
        if (job.getSchemaSnapshotId() != null) {
            SchemaSnapshotEntity snap = snapshotRepository.findById(job.getSchemaSnapshotId()).orElse(null);
            if (snap != null) {
                snapshotObj = jsonHelper.readTree(snap.getSchemaJson());
            }
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("correlationId", job.getCorrelationId());
        payload.put("migrationTitle", migration.getTitle());
        payload.put("sqlContent", revision.getSqlContent());
        payload.put("schemaSnapshot", snapshotObj);
        payload.put("appCodeSnippets", migrationService.parseSnippets(revision.getAppCodeContext()));
        payload.put("options", Map.of(
                "includeAi", job.isIncludeAi(),
                "rulesetVersion", properties.ai().rulesetVersion()
        ));

        try {
            JsonNode result = aiClient.analyze(payload, job.getCorrelationId());
            persistSuccess(job, migration, revision, result);
        } catch (AiServiceClient.AiCallException ex) {
            log.warn("Analysis job {} failed (code={}, transient={}, attempt={}/{}): {}",
                    jobId, ex.getErrorCode(), ex.isTransientError(), job.getAttemptCount(), job.getMaxAttempts(), ex.getMessage());
            markFailed(jobId, ex.getErrorCode(), ex.getMessage(), ex.isTransientError(), job.getAttemptCount(), job.getMaxAttempts());
        } catch (Exception ex) {
            log.error("Unexpected failure processing analysis job {}", jobId, ex);
            markFailed(jobId, "INTERNAL_ANALYSIS_ERROR", "Analysis failed due to an unexpected internal error.",
                    false, job.getAttemptCount(), job.getMaxAttempts());
        }
    }

    private void persistSuccess(AnalysisJobEntity job, MigrationEntity migration,
                                MigrationRevisionEntity revision, JsonNode result) {
        int detScore = result.path("deterministicScore").asInt(0);
        int aiAdj = result.path("aiAdjustment").asInt(0);
        int finalScore = result.path("finalScore").asInt(detScore);
        String severity = result.path("severity").asString("LOW");
        String aiStatus = result.path("aiProviderStatus").asString("FALLBACK_RULE_ONLY");
        String summary = result.path("summaryExplanation").asString("");
        String execNotes = result.path("executionNotes").asString("");
        String modelVer = result.path("modelVersion").isNull() || result.path("modelVersion").isMissingNode()
                ? null : result.path("modelVersion").asString(null);
        String rulesetVer = result.path("rulesetVersion").asString(properties.ai().rulesetVersion());
        long durationMs = result.path("durationMs").asLong(0);

        transactionTemplate.executeWithoutResult(status -> {
            // Lease-guarded update prevents a slow zombie worker from overwriting a retried attempt
            int updated = jdbcTemplate.update("""
                    UPDATE analysis_jobs
                    SET status = 'COMPLETED',
                        ai_provider_status = ?,
                        deterministic_score = ?,
                        ai_adjustment = ?,
                        final_score = ?,
                        severity = ?,
                        summary_explanation = ?,
                        lock_analysis_json = ?::jsonb,
                        schema_impact_json = ?::jsonb,
                        app_compatibility_json = ?::jsonb,
                        recommendations_json = ?::jsonb,
                        execution_notes = ?,
                        model_version = ?,
                        ruleset_version = ?,
                        duration_ms = ?,
                        error_code = NULL,
                        error_message = NULL,
                        locked_by = NULL,
                        lease_expires_at = NULL,
                        completed_at = NOW(),
                        updated_at = NOW()
                    WHERE id = ? AND status = 'RUNNING' AND locked_by = ?
                    """,
                    aiStatus, detScore, aiAdj, finalScore, severity, summary,
                    jsonNodeOrNull(result, "lockAnalysis"),
                    jsonNodeOrNull(result, "schemaImpact"),
                    jsonNodeOrNull(result, "appCompatibility"),
                    jsonNodeOrNull(result, "recommendations"),
                    execNotes, modelVer, rulesetVer, durationMs,
                    job.getId(), workerId
            );

            if (updated == 0) {
                log.warn("Skipped stale worker completion for job {} (workerId={})", job.getId(), workerId);
                return;
            }

            findingRepository.deleteByJobId(job.getId());
            JsonNode findingsNode = result.path("findings");
            if (findingsNode.isArray()) {
                List<AnalysisFindingEntity> entities = new ArrayList<>();
                for (JsonNode f : findingsNode) {
                    entities.add(new AnalysisFindingEntity(
                            UUID.randomUUID(),
                            job.getId(),
                            truncate(f.path("ruleCode").asString("UNKNOWN"), 64),
                            truncate(f.path("category").asString("OTHER"), 32),
                            truncate(f.path("severity").asString("LOW"), 16),
                            truncate(f.path("source").asString("DETERMINISTIC"), 16),
                            f.path("lineStart").isNull() || f.path("lineStart").isMissingNode() ? null : f.path("lineStart").asInt(),
                            f.path("lineEnd").isNull() || f.path("lineEnd").isMissingNode() ? null : f.path("lineEnd").asInt(),
                            f.path("affectedObject").isNull() || f.path("affectedObject").isMissingNode()
                                    ? null : truncate(f.path("affectedObject").asString(), 255),
                            truncate(f.path("title").asString("Finding"), 255),
                            f.path("description").asString(""),
                            f.path("evidenceSql").isNull() || f.path("evidenceSql").isMissingNode() ? null : f.path("evidenceSql").asString(),
                            f.path("mitigation").isNull() || f.path("mitigation").isMissingNode() ? null : f.path("mitigation").asString(),
                            f.path("scoreImpact").asInt(0)
                    ));
                }
                findingRepository.saveAll(entities);
            }

            jdbcTemplate.update("""
                    UPDATE migrations
                    SET status = CASE WHEN status IN ('APPROVED', 'PENDING_APPROVAL', 'EXECUTED_EXTERNALLY') THEN status ELSE 'ANALYZED' END,
                        risk_score = ?,
                        severity = ?,
                        latest_job_id = ?,
                        updated_at = NOW()
                    WHERE id = ? AND latest_revision_id = ?
                    """,
                    finalScore, severity, job.getId(), migration.getId(), revision.getId()
            );

            ProjectEntity project = projectRepository.findById(migration.getProjectId()).orElse(null);
            if (project != null) {
                auditService.recordSystem(project.getOrganizationId(), project.getId(),
                        "ANALYSIS_JOB", job.getId(), "ANALYSIS_COMPLETED", job.getCorrelationId(),
                        Map.of(
                                "migrationId", migration.getId().toString(),
                                "finalScore", finalScore,
                                "severity", severity,
                                "aiProviderStatus", aiStatus
                        ));
            }
        });
    }

    private String jsonNodeOrNull(JsonNode parent, String field) {
        JsonNode child = parent.path(field);
        if (child.isMissingNode() || child.isNull()) {
            return "null";
        }
        return child.toString();
    }

    private void markFailed(UUID jobId, String errorCode, String errorMessage,
                            boolean retryable, int attemptCount, int maxAttempts) {
        if (retryable && attemptCount < maxAttempts) {
            long backoffSeconds = Math.min(60, 5L * attemptCount * attemptCount);
            Instant next = Instant.now().plusSeconds(backoffSeconds);
            jdbcTemplate.update("""
                    UPDATE analysis_jobs
                    SET status = 'QUEUED',
                        error_code = ?,
                        error_message = ?,
                        next_attempt_at = ?,
                        locked_by = NULL,
                        locked_at = NULL,
                        lease_expires_at = NULL,
                        updated_at = NOW()
                    WHERE id = ? AND status = 'RUNNING' AND locked_by = ?
                    """,
                    errorCode, errorMessage, Timestamp.from(next), jobId, workerId
            );
            return;
        }
        int updated = jdbcTemplate.update("""
                UPDATE analysis_jobs
                SET status = 'FAILED',
                    error_code = ?,
                    error_message = ?,
                    locked_by = NULL,
                    lease_expires_at = NULL,
                    completed_at = NOW(),
                    updated_at = NOW()
                WHERE id = ? AND status = 'RUNNING' AND locked_by = ?
                """,
                errorCode, errorMessage, jobId, workerId
        );
        if (updated > 0) {
            jobRepository.findById(jobId).ifPresent(job ->
                    jdbcTemplate.update(
                            "UPDATE migrations SET status = 'ANALYSIS_FAILED', latest_job_id = ?, updated_at = NOW() WHERE id = ? AND latest_revision_id = ? AND status IN ('QUEUED', 'ANALYZING')",
                            job.getId(), job.getMigrationId(), job.getRevisionId()
                    ));
        }
    }

    private String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
