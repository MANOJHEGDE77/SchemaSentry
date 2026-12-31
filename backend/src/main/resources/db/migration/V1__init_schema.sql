-- SchemaSentry AI initial PostgreSQL schema.
-- Handles domain data, durable SKIP LOCKED analysis job queue, completed-job cache,
-- checksum-bound approvals, and append-only audit history.

CREATE TABLE organizations (
    id          UUID PRIMARY KEY,
    name        VARCHAR(160) NOT NULL,
    slug        VARCHAR(120) NOT NULL UNIQUE,
    created_at  TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE users (
    id            UUID PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    full_name     VARCHAR(160) NOT NULL,
    token_version INTEGER      NOT NULL DEFAULT 1,
    is_active     BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE TABLE organization_members (
    id              UUID PRIMARY KEY,
    organization_id UUID        NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    user_id         UUID        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    role            VARCHAR(32) NOT NULL CHECK (role IN ('OWNER', 'ADMIN', 'REVIEWER', 'DEVELOPER')),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (organization_id, user_id)
);

CREATE INDEX idx_org_members_user ON organization_members(user_id);

CREATE TABLE projects (
    id              UUID PRIMARY KEY,
    organization_id UUID         NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    name            VARCHAR(160) NOT NULL,
    slug            VARCHAR(120) NOT NULL,
    description     TEXT,
    created_by      UUID         NOT NULL REFERENCES users(id),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (organization_id, slug)
);

CREATE INDEX idx_projects_org ON projects(organization_id, created_at DESC);

CREATE TABLE database_connections (
    id                 UUID PRIMARY KEY,
    project_id         UUID         NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    name               VARCHAR(160) NOT NULL,
    environment        VARCHAR(16)  NOT NULL CHECK (environment IN ('DEV', 'STAGING', 'PROD')),
    host               VARCHAR(255) NOT NULL,
    port               INTEGER      NOT NULL CHECK (port BETWEEN 1 AND 65535),
    database_name      VARCHAR(160) NOT NULL,
    username           VARCHAR(160) NOT NULL,
    encrypted_password TEXT         NOT NULL,
    ssl_mode           VARCHAR(32)  NOT NULL DEFAULT 'prefer'
        CHECK (ssl_mode IN ('disable', 'prefer', 'require', 'verify-ca', 'verify-full')),
    read_only_verified BOOLEAN      NOT NULL DEFAULT FALSE,
    last_test_status   VARCHAR(16)  NOT NULL DEFAULT 'UNTESTED'
        CHECK (last_test_status IN ('UNTESTED', 'OK', 'FAILED')),
    last_test_message  TEXT,
    last_tested_at     TIMESTAMPTZ,
    created_by         UUID         NOT NULL REFERENCES users(id),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    UNIQUE (project_id, name)
);

CREATE INDEX idx_db_connections_project ON database_connections(project_id, created_at DESC);

CREATE TABLE schema_snapshots (
    id            UUID PRIMARY KEY,
    connection_id UUID        NOT NULL REFERENCES database_connections(id) ON DELETE CASCADE,
    snapshot_hash VARCHAR(64) NOT NULL,
    schema_json   JSONB       NOT NULL,
    table_count   INTEGER     NOT NULL DEFAULT 0,
    captured_by   UUID        NOT NULL REFERENCES users(id),
    captured_at   TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_schema_snapshots_conn ON schema_snapshots(connection_id, captured_at DESC);

CREATE TABLE migrations (
    id                 UUID PRIMARY KEY,
    project_id         UUID         NOT NULL REFERENCES projects(id) ON DELETE CASCADE,
    connection_id      UUID         REFERENCES database_connections(id) ON DELETE SET NULL,
    title              VARCHAR(220) NOT NULL,
    description        TEXT,
    latest_revision_id UUID,
    latest_job_id      UUID,
    status             VARCHAR(32)  NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN (
            'DRAFT', 'QUEUED', 'ANALYZING', 'ANALYZED', 'ANALYSIS_FAILED',
            'PENDING_APPROVAL', 'CHANGES_REQUESTED', 'APPROVED', 'REJECTED',
            'EXECUTED_EXTERNALLY'
        )),
    risk_score         INTEGER      CHECK (risk_score IS NULL OR (risk_score BETWEEN 0 AND 100)),
    severity           VARCHAR(16)  CHECK (severity IS NULL OR severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    version            BIGINT       NOT NULL DEFAULT 0,
    created_by         UUID         NOT NULL REFERENCES users(id),
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_migrations_project_status ON migrations(project_id, status, updated_at DESC);
CREATE INDEX idx_migrations_project_updated ON migrations(project_id, updated_at DESC);

CREATE TABLE migration_revisions (
    id               UUID PRIMARY KEY,
    migration_id     UUID        NOT NULL REFERENCES migrations(id) ON DELETE CASCADE,
    revision_number  INTEGER     NOT NULL,
    sql_content      TEXT        NOT NULL,
    content_hash     VARCHAR(64) NOT NULL,
    app_code_context JSONB       NOT NULL DEFAULT '[]'::jsonb,
    change_note      TEXT,
    created_by       UUID        NOT NULL REFERENCES users(id),
    created_at       TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    UNIQUE (migration_id, revision_number)
);

CREATE INDEX idx_migration_revisions_mig ON migration_revisions(migration_id, revision_number DESC);

CREATE TABLE analysis_jobs (
    id                     UUID PRIMARY KEY,
    migration_id           UUID        NOT NULL REFERENCES migrations(id) ON DELETE CASCADE,
    revision_id            UUID        NOT NULL REFERENCES migration_revisions(id) ON DELETE CASCADE,
    schema_snapshot_id     UUID        REFERENCES schema_snapshots(id) ON DELETE SET NULL,
    cache_key              VARCHAR(64) NOT NULL,
    include_ai             BOOLEAN     NOT NULL DEFAULT TRUE,
    status                 VARCHAR(16) NOT NULL DEFAULT 'QUEUED'
        CHECK (status IN ('QUEUED', 'RUNNING', 'COMPLETED', 'FAILED')),
    attempt_count          INTEGER     NOT NULL DEFAULT 0,
    max_attempts           INTEGER     NOT NULL DEFAULT 3,
    next_attempt_at        TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    locked_by              VARCHAR(128),
    locked_at              TIMESTAMPTZ,
    lease_expires_at       TIMESTAMPTZ,
    correlation_id         VARCHAR(64) NOT NULL,
    ai_provider_status     VARCHAR(24) NOT NULL DEFAULT 'PENDING'
        CHECK (ai_provider_status IN ('PENDING', 'OK', 'FALLBACK_RULE_ONLY', 'SKIPPED')),
    error_code             VARCHAR(64),
    error_message          TEXT,
    deterministic_score    INTEGER,
    ai_adjustment          INTEGER,
    final_score            INTEGER     CHECK (final_score IS NULL OR (final_score BETWEEN 0 AND 100)),
    severity               VARCHAR(16) CHECK (severity IS NULL OR severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    summary_explanation    TEXT,
    lock_analysis_json     JSONB,
    schema_impact_json     JSONB,
    app_compatibility_json JSONB,
    recommendations_json   JSONB,
    execution_notes        TEXT,
    model_version          VARCHAR(64),
    ruleset_version        VARCHAR(32),
    duration_ms            BIGINT,
    started_at             TIMESTAMPTZ,
    completed_at           TIMESTAMPTZ,
    created_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at             TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_analysis_jobs_claim ON analysis_jobs(status, next_attempt_at, created_at);
CREATE INDEX idx_analysis_jobs_lease ON analysis_jobs(lease_expires_at) WHERE status = 'RUNNING';
CREATE INDEX idx_analysis_jobs_cache ON analysis_jobs(cache_key) WHERE status = 'COMPLETED';
CREATE INDEX idx_analysis_jobs_migration ON analysis_jobs(migration_id, created_at DESC);

CREATE TABLE analysis_findings (
    id              UUID PRIMARY KEY,
    job_id          UUID         NOT NULL REFERENCES analysis_jobs(id) ON DELETE CASCADE,
    rule_code       VARCHAR(64)  NOT NULL,
    category        VARCHAR(32)  NOT NULL,
    severity        VARCHAR(16)  NOT NULL CHECK (severity IN ('LOW', 'MEDIUM', 'HIGH', 'CRITICAL')),
    source          VARCHAR(16)  NOT NULL CHECK (source IN ('DETERMINISTIC', 'AI')),
    line_start      INTEGER,
    line_end        INTEGER,
    affected_object VARCHAR(255),
    title           VARCHAR(255) NOT NULL,
    description     TEXT         NOT NULL,
    evidence_sql    TEXT,
    mitigation      TEXT,
    score_impact    INTEGER      NOT NULL DEFAULT 0
);

CREATE INDEX idx_analysis_findings_job ON analysis_findings(job_id, severity);

CREATE TABLE migration_approvals (
    id                    UUID PRIMARY KEY,
    migration_id          UUID        NOT NULL REFERENCES migrations(id) ON DELETE CASCADE,
    revision_id           UUID        NOT NULL REFERENCES migration_revisions(id) ON DELETE CASCADE,
    approved_content_hash VARCHAR(64) NOT NULL,
    reviewer_id           UUID        NOT NULL REFERENCES users(id),
    decision              VARCHAR(24) NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED', 'CHANGES_REQUESTED')),
    override_critical     BOOLEAN     NOT NULL DEFAULT FALSE,
    comment               TEXT,
    created_at            TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_migration_approvals_mig ON migration_approvals(migration_id, created_at DESC);

CREATE TABLE audit_logs (
    id              UUID PRIMARY KEY,
    organization_id UUID         NOT NULL REFERENCES organizations(id) ON DELETE CASCADE,
    project_id      UUID         REFERENCES projects(id) ON DELETE SET NULL,
    actor_id        UUID         REFERENCES users(id) ON DELETE SET NULL,
    actor_email     VARCHAR(255),
    actor_role      VARCHAR(32),
    entity_type     VARCHAR(64)  NOT NULL,
    entity_id       UUID,
    action          VARCHAR(64)  NOT NULL,
    metadata_json   JSONB        NOT NULL DEFAULT '{}'::jsonb,
    correlation_id  VARCHAR(64),
    ip_address      VARCHAR(64),
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT NOW()
);

CREATE INDEX idx_audit_logs_org ON audit_logs(organization_id, created_at DESC);
CREATE INDEX idx_audit_logs_project ON audit_logs(project_id, created_at DESC);
CREATE INDEX idx_audit_logs_entity ON audit_logs(entity_type, entity_id, created_at DESC);
