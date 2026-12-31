# SchemaSentry AI

AI-powered PostgreSQL database migration safety and intelligence platform.

## Architecture

- **`backend/` (Java 21, Spring Boot 4.1.4, Maven):** Auth (`HttpOnly` HS256 JWT cookie + CSRF), organizations & projects, AES-256-GCM encrypted PostgreSQL connections, read-only `pg_catalog` introspection, migrations/revisions, PostgreSQL-backed concurrent job queue (`FOR UPDATE SKIP LOCKED`, virtual threads, lease recovery, caching), checksum-bound approvals, and append-only audit logs.
- **`ai-service/` (Python 3.11, FastAPI, `pglast`, `google-genai`):** Stateless internal service. One deterministic `pglast` AST analyzer powers validation, formatting, full analysis, and re-validation of every AI-generated recommendation. Never holds target DB credentials.
- **`frontend/` (React 19, TypeScript, Tailwind CSS v4, CodeMirror 6, React Flow):** Dark/light developer UI served via Nginx same-origin `/api/v1` reverse proxy in Docker.
- **`postgres` (PostgreSQL 17):** System of record, job queue, completed-analysis cache, and seeded `sample_target` dev database (`sample-db/init.sql`). No Redis, Kafka, RabbitMQ, or Celery.

## Quick Start (Docker Compose)

1. Copy `.env.example` to `.env` and fill in secrets:
   - `POSTGRES_PASSWORD`
   - `JWT_SECRET` (32+ random bytes, Base64)
   - `CREDENTIALS_MASTER_KEY` (exactly 32 random bytes, Base64)
   - `INTERNAL_SERVICE_TOKEN` (random shared token)
   - `GEMINI_API_KEY` *(optional — deterministic `FALLBACK_RULE_ONLY` analysis works without it)*
2. Ensure Docker Desktop is running, then run:
   ```powershell
   docker compose up --build -d
   ```
3. Open `http://localhost:3000`, register an account, create a project, and optionally connect to `postgres:5432/sample_target` (inside Docker network) or `localhost:5432/sample_target` (when running backend locally).

## Local Development Verification

- **Backend tests:** `cd backend; mvn -B test` (set `JAVA_HOME` to JDK 21+ if default is JDK 17; set `TEST_POSTGRES_URL` to enable Spring Boot PostgreSQL context test).
- **AI service tests:** `cd ai-service; .venv\Scripts\python.exe -m pytest -v`
- **Frontend build:** `cd frontend; npm run build`

## Safety Guarantees

- Target DB passwords are encrypted at rest with AES-256-GCM (`v1:` envelope) and never returned in API responses or logged.
- Only structural `pg_catalog` metadata is introspected—never table row data.
- AI recommendations are deterministically re-parsed and re-scored by `pglast` and never execute automatically.
- Prompt-injection guard: AI adjustment (`-5` to `+15`) cannot downgrade deterministic `CRITICAL` destructive operations below `75`.
- Approvals are cryptographically bound to the exact SQL SHA-256 checksum; editing SQL resets approval status.
- MVP is advisory + approval + SQL export only (no direct production execution).
