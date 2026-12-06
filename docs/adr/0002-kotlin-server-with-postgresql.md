# ADR 0002: Kotlin server with PostgreSQL, run in Docker Compose

| Field | Value |
|---|---|
| Status | Accepted |
| Version | 1.0.0 |
| Requirements | US-008, US-015, US-017, NFR-002, NFR-009 |
| Recovered from | `server/server/build.gradle.kts`, `Application.kt` (`migrate`), `server/docker-compose.yml`, `server/infrastructure/postgres/Dockerfile` |

## Context

| Force | Detail |
|---|---|
| Problem | Phones of several users must share groups and sync one ordered change log |
| Constraint | Every change in one push batch must apply together or not at all |
| Constraint | The owner runs the server on one home computer, on Windows or Linux |
| Constraint | The app and the server share data formats, so one language for both keeps them aligned |

## Decision

| Part | Choice |
|---|---|
| Language and runtime | Kotlin on JDK 17, the same language as the app |
| HTTP | Ktor 3 with Netty and kotlinx.serialization JSON |
| Database | PostgreSQL 17, reached through JDBC and the HikariCP connection pool. Plain SQL, no ORM |
| Schema changes | Numbered SQL files in `db/migration`, applied at start-up. Each applied file's SHA-256 is stored, and a changed file stops the server |
| Passwords | Argon2id (`argon2-jvm`) |
| Deployment | Docker Compose: API, database, backup service, and optional Tailscale and inference containers. The API runs as a non-root user. `venusta.py` sets it up |

## Alternatives

| Option | Rejected because |
|---|---|
| Not recorded | No source names another server stack |

## Consequences

| Effect | Detail |
|---|---|
| ✅ Benefit | One push batch is one database transaction, with an advisory lock on the change log (ADR 0003) |
| ✅ Benefit | The same setup command runs on Windows and Linux; only Docker and uv are needed |
| ⚠️ Cost | Migrations are a hand-written list in `Application.kt`; each new file must be added there |
| ⚠️ Cost | Server tests do not run against a real PostgreSQL; database behaviour is checked by real runs on a test stack |
