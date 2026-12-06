# ADR 0003: Sync through an ordered change log, last writer wins

| Field | Value |
|---|---|
| Status | Accepted |
| Version | 1.0.0 |
| Requirements | US-015, NFR-001, NFR-005 |
| Recovered from | `server/.../db/migration/001_initial_schema.sql:83`, `Application.kt:593-690,865`, `data/SyncResolution.kt`, commits 249c071 and e76d55d |

## Context

| Force | Detail |
|---|---|
| Problem | Several phones and group members change the same records, sometimes offline |
| Constraint | A batch must never half-apply, and a lost response must be safe to resend |
| Constraint | A group member must receive only that group's records |

## Decision

The phone pushes queued changes with an operation ID and the version it changed. The server applies a batch in one transaction, appends each change to a change log with a sequence number under one lock, and refuses a stale version. The phone rebases a stale change on the newer copy and sends it again, so the last writer wins. A refused change is held aside. Phones pull the log after a cursor.

## Alternatives

| Option | Rejected because |
|---|---|
| Field-by-field merge | Not built; the app reports Attention instead (b3ec09d:docs/architecture/IMPLEMENTED_SYSTEM_ARCHITECTURE.md:132) |
| Other options | Not recorded |

## Consequences

| Effect | Detail |
|---|---|
| ✅ Benefit | Resends are idempotent: a known operation ID answers DUPLICATE |
| ✅ Benefit | Pulls are in commit order, so no change is skipped |
| ⚠️ Cost | A concurrent edit to the same record silently replaces the other phone's edit |
| ⚠️ Cost | The data formats are defined twice, in the app and the server (Issue #7) |
