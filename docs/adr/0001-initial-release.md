# 0001. Venusta 1.0.0 initial release

| Field | Value |
|---|---|
| Status | Accepted. Its read-only assistant boundary is superseded by ADR 0006 and ADR 0007 |
| Version | 1.0.0 |
| Recovered from | 65d5db8:docs/project/DECISION_LOG.md (initial release entry) |

Finance is a private, offline-first Android application. UI reads local state; encrypted persistence and a durable outbox protect offline changes. Financial calculations use deterministic integer-money projections. The assistant exposes read-only validated tools, never database writes or Settings access. Optional synchronization and inference preserve explicit trust boundaries. Entry drafts and keyboard-safe floating controls are part of the 1.0.0 experience.

Public product versions begin at 1.0.0. This repository starts with a clean initial history and contains no pre-release changelog or archived release assets. Keep this log current as product intent and architecture evolve.

Internal Android counters, signed package identities, protocol/library versions and database migrations remain independent compatibility mechanisms; changing a public version must not invalidate existing data or trusted-client access.
