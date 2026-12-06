# ADR 0013: Private network access and hashed token sessions

| Field | Value |
|---|---|
| Status | Proposed |
| Version | 1.0.0 |
| Requirements | US-014, NFR-002, NFR-003, NFR-007 |
| Recovered from | `server/docker-compose.yml:68,224`, `infrastructure/tailscale/serve.json:16`, `Application.kt:505,539,962`, `001_initial_schema.sql:27`; the archived server README |

## Context

| Force | Detail |
|---|---|
| Problem | Phones need the server from anywhere, but the server holds every user's finances |
| Constraint | No router port forwarding and no public address |

## Decision

Phones reach the server only through a Tailscale sidecar that serves private HTTPS. The API listens on 127.0.0.1 and PostgreSQL has no host port. Passwords are Argon2id hashes. Sessions use a 15-minute access token and a 30-day refresh token, rotated on each refresh and stored only as SHA-256 hashes. Accounts need a one-use invitation.

## Alternatives

| Option | Rejected because |
|---|---|
| Port forwarding | Exposes the API to the internet (archived server README) |
| Tailscale Funnel | Public; turned off in `serve.json` |

## Consequences

| Effect | Detail |
|---|---|
| ✅ Benefit | A stolen database holds no usable password or token |
| ⚠️ Cost | Every phone needs Tailscale and the owner's approval on the tailnet |
| ⚠️ Cost | Rate limits see the sidecar's address, so all tailnet clients share one bucket (Issue #4) |
| ⚠️ Cost | The dashboard paths are reachable by every tailnet device (Issue #5) |
