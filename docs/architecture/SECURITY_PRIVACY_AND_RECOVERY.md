# Security, privacy, recovery, and supply-chain baseline

Status: **reviewed for Android 1.0.0, AI Runtime 1.0.0, and server 1.0.0**

Private-server inference is opt-in. The authenticated Ktor gateway enforces account/session ownership, rate and size bounds, rejects server tools, and retains prompts/history only in bounded process memory. Its CUDA llama.cpp container has no host port, PostgreSQL network, credentials, or writeable local-model mount. Selecting this path necessarily sends the bounded conversation and structured Finance tool results to the owner's computer over private HTTPS. The phone reports readiness and token/context usage without exposing model, engine, device or hardware metadata.

This document distinguishes implemented controls from cutovers and device checks that are still gated. It is the authoritative stack-wide hardening reference; assistant-specific threats remain in the [assistant risk register](AI_ASSISTANT_RISK_REGISTER.md).

## Trust boundaries

| Boundary | Implemented control |
|---|---|
| Finance data on phone | Room snapshot/outbox encrypted with an Android-Keystore AES-GCM key; unreadable state locks instead of resetting; Android automatic backup excludes ledger/session files |
| Portable phone recovery | `.venustabackup` version 3 uses PBKDF2-HMAC-SHA256 with 600,000 iterations, a 32-byte salt, AES-GCM, authenticated header data, and a 12-character/three-character-class creation policy; restore authenticates supported V2/V3 formats, while exports use the Venusta V3 header |
| Finance ↔ AI Runtime | Explicit signature-protected Binder service; caller/session isolation; bounded retained sessions; Gemma 4 E2B identity pinned by Finance; Finance database, credentials, Settings, writes, raw notes, and attachments are not chat tools |
| Phone ↔ server | Release builds accept HTTPS origins only; debug HTTP is limited to localhost, emulator loopback, and `10.0.2.2`; access tokens are short-lived and refresh tokens rotate |
| API authorization | Personal scope is rewritten to the authenticated user; group scope requires active membership; UUID operations are idempotent; stale base versions conflict instead of silently overwriting |
| Abuse resistance | Separate fixed-window limits cover authentication IP/identity, public username lookup, administrator routes, invite redemption, account deletion, and authenticated sync sessions; sensitive limiter keys are hashed and `429` includes `Retry-After` |
| Admin Dashboard | Owner launch tokens are one-use and short-lived; the session cookie is `HttpOnly` and `SameSite=Strict`, is `Secure` on the private HTTPS hostname, and has an explicit non-Secure exception only for `localhost`/loopback administration; CSP blocks third-party script/object/frame loading |
| Container host | PostgreSQL has no host port; API binds only host loopback and the private edge; no Docker socket is mounted; services have memory/CPU/PID bounds, dropped capabilities where supported, no-new-privileges, read-only filesystems, and bounded tmpfs mounts |
| Server secrets | Passwords, administrator key, backup passphrase, and Tailscale authorization material are ignored host files mounted as Docker secrets; health responses expose version/revision/build/schema identity but no secret or finance data |
| Source control | `.env`, `.secrets`, database volumes, backups, model files, APKs, signing material, build output, local tools, and graph analysis are ignored and rejected by the repository audit |

## Screen and temporary-file privacy

Finance Settings exposes these phone-local controls:

- optional biometric or device-credential app lock;
- configurable relock delay from immediate to five minutes;
- task-switcher preview hiding, enabled by default;
- optional screenshot and screen-sharing blocking;
- bounded cleanup of generated share copies, report exports, invoice captures, and invoice-AI temporary files after 15 minutes.

App lock is disabled by default because enabling it is an explicit owner decision. Screenshot blocking is also opt-in because it prevents ordinary screenshots and some accessibility/support workflows. Neither setting is synchronized to other users.

## Database backup contract

The backup job follows a fail-closed sequence:

1. `pg_dump` writes a PostgreSQL custom-format dump to private tmpfs.
2. `pg_restore --list` proves that the dump is structurally readable.
3. GPG batch mode encrypts with AES-256 and OpenPGP AEAD OCB using the mounted passphrase file.
4. The encrypted file is decrypted and listed again before publication.
5. SHA-256 and `.verified` sidecars are written only after successful verification.
6. `.last-success-epoch` drives container and operator health; `.last-error` records failures.
7. Verified backups are retained outside the PostgreSQL volume for 30 days by default.

`venusta.py restore-drill` decrypts the newest verified backup into an isolated, randomly credentialed container of the project's own PostgreSQL image, restores it, checks expected tables and row counts, and removes the temporary container. `venusta.py copy-backup` verifies and copies the newest encrypted artifact and sidecars outside the repository without copying the passphrase.

A fresh deployment must pass an isolated restore drill before its backups are relied on. This release preparation does not claim a live-data restore test.

## Supply-chain controls

- Direct Gradle artifacts are covered by SHA-256 dependency verification metadata.
- Dependency locking is enabled for all projects; lock state is regenerated only by an explicit verified dependency update.
- Dependency inventories and container vulnerability reviews are manual. No SBOM plugin or audit automation is configured.
- GitHub audits, dependency-review/update automation and publishing workflows are not configured. They were removed at the owner's request in 1.0.0.
- Local unit tests, Android lint, server builds and strict dependency verification remain available through the existing build tools.
- Runtime base images are pinned by digest. Local wrappers apply current Alpine security updates before deployment.

Container vulnerability status must be assessed against the exact deployment images before publication and after dependency/image updates. No current vulnerability clearance is claimed by this document. Review and document unresolved findings rather than inferring safety from successful builds.

## Observability without financial leakage

- `/health/live` and `/health/ready` expose status, server version, source revision, build time, and schema version only.
- `venusta.py status` shows container state, local readiness, private address, verified backup name/size/age, and the last backup error.
- Finance assistant session telemetry shows prompt, cached-input, output and total tokens plus context use. On the private server it shows "Private server model" and does not expose server model/backend identity, hardware, request internals, timing details or hidden model reasoning.
- Application logs must not include passwords, tokens, administrator keys, backup passphrases, raw finance payloads, OCR text, attachment contents, or complete chat prompts.

## Deliberately gated work

The following are not claimed as complete:

- The normalized 38-table finance store and balanced journal are implemented contracts and tests, but production truth remains the encrypted Room aggregate plus PostgreSQL scoped JSON until parity, rollback, restore, offline-replay, and physical-device gates pass.
- Attachment bytes still travel inline with authorized entity payloads. The approved long-term design moves them to encrypted object files with relational metadata, inherited authorization, integrity hashes, retention, and garbage collection.
- Physical-device acceptance for 1.0.0 must cover assistant/UI behaviour, on-device inference, invoice scanning, biometric unlock, recents/screenshot protection, thermal/battery stress and real-password backup restoration.
- Private HTTPS sync and generation require end-to-end checks from an authorized phone over Tailscale, including DNS, authentication, offline replay and model readiness.

These gates prevent a safe design or compiled contract from being mislabeled as a completed storage migration or physical-device result.
