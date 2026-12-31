package com.schemasentry.connection;

import com.schemasentry.audit.AuditService;
import com.schemasentry.auth.AccessControlService;
import com.schemasentry.auth.AuthenticatedUser;
import com.schemasentry.auth.OrgRole;
import com.schemasentry.auth.OrganizationMemberEntity;
import com.schemasentry.common.ApiException;
import com.schemasentry.common.CryptoService;
import com.schemasentry.common.HashUtils;
import com.schemasentry.common.HostSafetyValidator;
import com.schemasentry.common.JsonHelper;
import com.schemasentry.connection.ConnectionDtos.*;
import com.schemasentry.project.ProjectEntity;
import com.schemasentry.project.ProjectRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class ConnectionService {

    private final DatabaseConnectionRepository connectionRepository;
    private final SchemaSnapshotRepository snapshotRepository;
    private final ProjectRepository projectRepository;
    private final AccessControlService accessControl;
    private final CryptoService cryptoService;
    private final HostSafetyValidator hostSafetyValidator;
    private final PgIntrospectionService introspectionService;
    private final AuditService auditService;
    private final JsonHelper jsonHelper;

    public ConnectionService(DatabaseConnectionRepository connectionRepository,
                               SchemaSnapshotRepository snapshotRepository,
                               ProjectRepository projectRepository,
                               AccessControlService accessControl,
                               CryptoService cryptoService,
                               HostSafetyValidator hostSafetyValidator,
                               PgIntrospectionService introspectionService,
                               AuditService auditService,
                               JsonHelper jsonHelper) {
        this.connectionRepository = connectionRepository;
        this.snapshotRepository = snapshotRepository;
        this.projectRepository = projectRepository;
        this.accessControl = accessControl;
        this.cryptoService = cryptoService;
        this.hostSafetyValidator = hostSafetyValidator;
        this.introspectionService = introspectionService;
        this.auditService = auditService;
        this.jsonHelper = jsonHelper;
    }

    @Transactional(readOnly = true)
    public List<ConnectionDto> list(AuthenticatedUser actor, UUID projectId) {
        ProjectEntity project = requireProject(projectId);
        accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        return connectionRepository.findByProjectIdOrderByCreatedAtDesc(projectId).stream()
                .map(this::toDto)
                .toList();
    }

    @Transactional
    public ConnectionDto create(AuthenticatedUser actor, UUID projectId, CreateConnectionRequest req) {
        ProjectEntity project = requireProject(projectId);
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.ADMIN);

        String name = req.name().trim();
        if (connectionRepository.existsByProjectIdAndNameIgnoreCase(projectId, name)) {
            throw ApiException.conflict("CONNECTION_EXISTS", "A connection with this name already exists in the project.");
        }
        hostSafetyValidator.validateHost(req.host());

        String encryptedPassword = cryptoService.encrypt(req.password());
        DatabaseConnectionEntity entity = new DatabaseConnectionEntity(
                UUID.randomUUID(),
                projectId,
                name,
                req.environment(),
                req.host().trim(),
                req.port(),
                req.databaseName().trim(),
                req.username().trim(),
                encryptedPassword,
                req.sslMode() == null ? "prefer" : req.sslMode(),
                actor.id(),
                Instant.now()
        );
        connectionRepository.save(entity);
        auditService.record(project.getOrganizationId(), projectId, actor, member.getRole().name(),
                "DATABASE_CONNECTION", entity.getId(), "CONNECTION_CREATED",
                Map.of("name", name, "environment", entity.getEnvironment(), "databaseName", entity.getDatabaseName()));
        return toDto(entity);
    }

    @Transactional
    public ConnectionDto update(AuthenticatedUser actor, UUID projectId, UUID connId, UpdateConnectionRequest req) {
        ProjectEntity project = requireProject(projectId);
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.ADMIN);
        DatabaseConnectionEntity entity = requireConnection(projectId, connId);

        if (req.name() != null && !req.name().isBlank()) entity.setName(req.name().trim());
        if (req.environment() != null) entity.setEnvironment(req.environment());
        if (req.host() != null && !req.host().isBlank()) {
            hostSafetyValidator.validateHost(req.host());
            entity.setHost(req.host().trim());
        }
        if (req.port() != null) entity.setPort(req.port());
        if (req.databaseName() != null && !req.databaseName().isBlank()) entity.setDatabaseName(req.databaseName().trim());
        if (req.username() != null && !req.username().isBlank()) entity.setUsername(req.username().trim());
        if (req.password() != null && !req.password().isEmpty()) {
            entity.setEncryptedPassword(cryptoService.encrypt(req.password()));
        }
        if (req.sslMode() != null) entity.setSslMode(req.sslMode());
        entity.setLastTestStatus("UNTESTED");
        entity.setReadOnlyVerified(false);
        connectionRepository.save(entity);

        auditService.record(project.getOrganizationId(), projectId, actor, member.getRole().name(),
                "DATABASE_CONNECTION", entity.getId(), "CONNECTION_UPDATED",
                Map.of("name", entity.getName(), "passwordChanged", req.password() != null && !req.password().isEmpty()));
        return toDto(entity);
    }

    @Transactional
    public void delete(AuthenticatedUser actor, UUID projectId, UUID connId) {
        ProjectEntity project = requireProject(projectId);
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.ADMIN);
        DatabaseConnectionEntity entity = requireConnection(projectId, connId);
        connectionRepository.delete(entity);
        auditService.record(project.getOrganizationId(), projectId, actor, member.getRole().name(),
                "DATABASE_CONNECTION", connId, "CONNECTION_DELETED", Map.of("name", entity.getName()));
    }

    @Transactional
    public ConnectionTestResult test(AuthenticatedUser actor, UUID projectId, UUID connId) {
        ProjectEntity project = requireProject(projectId);
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        DatabaseConnectionEntity entity = requireConnection(projectId, connId);

        ConnectionTestResult result = introspectionService.testConnection(entity);
        entity.setLastTestStatus(result.success() ? "OK" : "FAILED");
        entity.setLastTestMessage(result.message());
        entity.setReadOnlyVerified(result.readOnlyVerified());
        entity.setLastTestedAt(result.testedAt());
        connectionRepository.save(entity);

        auditService.record(project.getOrganizationId(), projectId, actor, member.getRole().name(),
                "DATABASE_CONNECTION", connId, "CONNECTION_TESTED",
                Map.of("success", result.success(), "readOnlyVerified", result.readOnlyVerified()));
        return result;
    }

    @Transactional
    public SchemaSnapshotDto captureSnapshot(AuthenticatedUser actor, UUID projectId, UUID connId) {
        ProjectEntity project = requireProject(projectId);
        OrganizationMemberEntity member = accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        DatabaseConnectionEntity entity = requireConnection(projectId, connId);

        Map<String, Object> schemaMap;
        try {
            schemaMap = introspectionService.introspectSchema(entity);
        } catch (IllegalStateException e) {
            throw ApiException.badGateway("INTROSPECTION_FAILED", e.getMessage());
        }

        // Hash structural content excluding timestamp so unchanged schemas reuse hash cleanly
        Map<String, Object> hashBasis = new java.util.LinkedHashMap<>(schemaMap);
        hashBasis.remove("capturedAt");
        String hash = HashUtils.sha256Hex(jsonHelper.toJson(hashBasis));
        String schemaJson = jsonHelper.toJson(schemaMap);
        @SuppressWarnings("unchecked")
        List<?> tables = (List<?>) schemaMap.getOrDefault("tables", List.of());

        SchemaSnapshotEntity snapshot = new SchemaSnapshotEntity(
                UUID.randomUUID(), connId, hash, schemaJson, tables.size(), actor.id(), Instant.now()
        );
        snapshotRepository.save(snapshot);

        entity.setLastTestStatus("OK");
        entity.setLastTestedAt(snapshot.getCapturedAt());
        connectionRepository.save(entity);

        auditService.record(project.getOrganizationId(), projectId, actor, member.getRole().name(),
                "SCHEMA_SNAPSHOT", snapshot.getId(), "SCHEMA_SNAPSHOT_CAPTURED",
                Map.of("connectionId", connId.toString(), "tableCount", tables.size(), "snapshotHash", hash));

        return toSnapshotDto(snapshot);
    }

    @Transactional(readOnly = true)
    public SchemaSnapshotDto getLatestSchema(AuthenticatedUser actor, UUID projectId, UUID connId) {
        ProjectEntity project = requireProject(projectId);
        accessControl.requireOrgRole(actor.id(), project.getOrganizationId(), OrgRole.DEVELOPER);
        requireConnection(projectId, connId);
        SchemaSnapshotEntity snapshot = snapshotRepository.findFirstByConnectionIdOrderByCapturedAtDesc(connId)
                .orElseThrow(() -> ApiException.notFound("No schema snapshot captured yet. Click Refresh Schema first."));
        return toSnapshotDto(snapshot);
    }

    private ProjectEntity requireProject(UUID projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> ApiException.notFound("Project not found."));
    }

    private DatabaseConnectionEntity requireConnection(UUID projectId, UUID connId) {
        DatabaseConnectionEntity entity = connectionRepository.findById(connId)
                .orElseThrow(() -> ApiException.notFound("Database connection not found."));
        if (!entity.getProjectId().equals(projectId)) {
            throw ApiException.notFound("Database connection not found in this project.");
        }
        return entity;
    }

    private ConnectionDto toDto(DatabaseConnectionEntity e) {
        var snap = snapshotRepository.findFirstByConnectionIdOrderByCapturedAtDesc(e.getId()).orElse(null);
        return new ConnectionDto(
                e.getId(), e.getProjectId(), e.getName(), e.getEnvironment(),
                e.getHost(), e.getPort(), e.getDatabaseName(), e.getUsername(), e.getSslMode(),
                e.isReadOnlyVerified(), e.getLastTestStatus(), e.getLastTestMessage(),
                e.getLastTestedAt(),
                snap != null ? snap.getCapturedAt() : null,
                snap != null ? snap.getTableCount() : null,
                e.getCreatedAt(), e.getUpdatedAt()
        );
    }

    private SchemaSnapshotDto toSnapshotDto(SchemaSnapshotEntity s) {
        return new SchemaSnapshotDto(
                s.getId(), s.getConnectionId(), s.getSnapshotHash(),
                s.getTableCount(), jsonHelper.readTree(s.getSchemaJson()), s.getCapturedAt()
        );
    }
}
