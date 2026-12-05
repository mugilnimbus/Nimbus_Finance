# Implemented self-hosted architecture

Status: **Implemented MVP; private-network authorization and physical-phone sync verification are deployment steps**
Version: **Android 1.0.0 / AI Runtime 1.0.0 / server 1.0.0**

The private investment subsystem shares the canonical database. Android stores `Investment`, `InvestmentAccount`, `InvestmentEntry`, and `InvestmentValuation` in the same encrypted Room snapshot and durable outbox. `InvestmentEngine` derives business cash, paid-in capital, cost basis, P&L, assets/liabilities, stake value, distributions, ROI and MOIC. Account openings/nature/liquidity, disposal-adjusted valuations, encrypted recovery backups and version-aware atomic synchronization use the same domain model. Ktor validates the personal entity graph and PostgreSQL stores it in the existing scoped JSON entity/change-log tables. Group authorization never exposes investments to friends.

Version 1.0.0 keeps retained private-server inference behind the authenticated Venusta/Tailscale service without moving Finance tools or writes off the phone. The owner chooses Automatic, On device, or Private server. Server 1.0.0 exposes a sanitized streaming OpenAI Responses-compatible gateway, keeps session prompt/history in bounded memory, and proxies only to an isolated CUDA llama.cpp model router. The dashboard's runtime profile is authoritative for server context/output/reasoning; reasoning is disabled by default for compact structured Finance directives, and hidden reasoning events are neither forwarded nor retained. Phone session/lifetime telemetry reports only input, cached-input, output and total tokens plus the negotiated context use. Model lifecycle and server runtime controls live exclusively in the owner dashboard. Writes remain in explicit Finance screens.

The cash-planning engine derives a current-cycle cash requirement without adding stored balances: paid external cash, unmatched outgoing loan/schedule occurrences through cycle end and current group payables flow into one no-double-counting projection. It excludes internal asset transfers and incoming repayments. Completed occurrences move from due to paid via their canonical transaction/payment rather than being duplicated.

The report engine keeps one canonical `ReportLine` stream but exposes two explicit measures. **Cash flow** totals external movements into and out of liquid asset accounts, including full loan repayments and actual principal movements while excluding liquid-to-liquid internal transfers. **Economic** totals earned income and economic expense, keeping loan principal neutral and counting only interest. Date, scope, category and selected measure drive totals, charts, detail rows, donut drill-down and CSV together. Loan-payment normalization treats total payment as canonical and derives any mismatched one-cent interest remainder from its valid principal component.

The Home cycle composition presents Expected total outgo is the primary tappable headline, followed by a compact equal-height 2×2 grid for Paid, Still due, After commitments and cycle Spent. The financial projection, persistence and sync boundaries are unchanged.
Reviewed for: **1.0.0**

## Outcome

Venusta is an offline-first Android application with an optional private synchronization server. Every phone reads and writes its own Room database. The server orders and authorizes changes, but it is never required to view, add, split, or settle expenses.

## Runtime components

| Component | Implementation | Role |
|---|---|---|
| Android UI | Kotlin + Jetpack Compose | Personal finance, reports, groups, account and sync controls |
| Device database | Room/SQLite + Android Keystore AES-GCM | Encrypted atomic local finance snapshot and durable operation outbox |
| Device scheduler | WorkManager | Runs network sync plus offline loan/subscription reminders and low-balance checks |
| Device credentials | Android Keystore AES-GCM | Encrypts access and refresh tokens at rest |
| Portable phone backup | PBKDF2-HMAC-SHA256 + AES-GCM | Password-encrypted `.venustabackup` export and recovery |
| Invoice OCR and parser | Bundled ML Kit + deterministic minor-unit parser | Extracts invoice text/items locally and enforces exact reconciliation |
| Shared AI contract | Android AIDL library | Small asynchronous request/callback contract shared without LiteRT-LM |
| Optional AI Runtime APK | LiteRT-LM 0.16.1 + private multi-model `.litertlm` store | Chat, image/audio input, Android-managed large downloads, engine controls/monitoring and signature-protected inference for trusted apps |
| Optional server inference | llama.cpp OpenAI Responses server + Gemma 4 E2B GGUF | Streaming text inference for phones that cannot host the model; isolated from PostgreSQL and exposed only through authenticated Ktor routes |
| API | Kotlin/Ktor 3.5.2 | Rate-limited invite registration, sessions, authorization, group invitations, sync, and versioned health identity |
| Admin Dashboard | Ktor static resources + protected JSON routes | Server status, user/account administration, invitations, model lifecycle and inference runtime profile |
| Server database | PostgreSQL 17 | Users, sessions, membership, current entities and ordered change log |
| Deployment | Docker Compose | API, PostgreSQL, encrypted backups, optional Tailscale sidecar and optional isolated inference container |
| Private transport | Tailscale container | Private HTTPS proxy to the API without router port forwarding |

## Android data path

`FinanceViewModel` validates a user action and asks `FinanceRepository` to commit the next `FinanceState` plus one or more UUID-keyed `PendingOperation` values. Both JSON documents live in the single-row Room `app_snapshot` table and are replaced inside one SQLite transaction. State is published only after that transaction completes.

Version 1 data is imported from the legacy private preferences snapshot the first time the Room database is opened. After the encrypted Room row is durably committed, the plaintext preference is removed. An unreadable ciphertext/JSON row locks writes and opens recovery instead of being replaced with an empty ledger. Android automatic backup excludes the database, preferences, files and session state; portable recovery uses the user's password-encrypted `.venustabackup` file or synchronized server data.

`FinanceState.baseTheme` independently selects System default, Light, or Dark; System resolves against the phone setting. `FinanceState.colorTheme` selects Purple, Emerald, Ocean, or Sunset. `VenustaTheme` combines the neutral base surfaces with accent-driven Material controls and a base-aware `VenustaAccentPalette` containing the dark Home gradient/glow, contrast foregrounds, tinted glass navigation, indicator, shared marker, report lead colours, scanner guidance, and QR foreground. The app root observes the Room-backed state and recomposes immediately. Appearance stays phone-local and is intentionally excluded from sync operations.

`FinanceSummary` derives Home and Activity without creating a second financial source of truth. Overall balance sums liquid asset accounts only. Personal starts from dated opening assets minus opening liabilities, then applies earned/report net, lending receivables, borrowing principal/interest and investment gain; borrowed principal remains in Overall without becoming earned Personal value. Credit-card purchases increase the liability and Spent while card payment transfers reduce liquid cash and liability together. Owed to you is a positive-receivable total, not a net of unrelated debts. Activity merges personal entries, private expense-set entries, shared expense/income, settlements, transfers, loans, repayments and investments. `explainActivity` maps each projection back to that authoritative entity and exposes available cash, account/liability, Overall, Personal, report, group-share, principal, interest and settlement layers. Home Income is all-time earned income through today; Spent and budgets use the user's configurable monthly cycle through today. Every entry points to an owner-only `FinancialAccount` UUID, allowing multiple named banks and safe account renames/archives without rewriting history.

`PaymentSchedule` derives the next unpaid occurrence for one-time/custom/monthly/EMI loans and daily/weekly/monthly/yearly scheduled payments. A historical loan setup counts past due occurrences but generates only the instalments the user confirms. A cash loan independently stores cash treatment/signed account change and an optional reconciled lender balance/date. Debt-only and current-remainder imports mark historical repayments as no-current-cash; full-history imports reconstruct them. Financed vehicles, property, education, and product purchases add debt without adding principal to cash; only an explicitly entered down payment leaves the selected account. The exact contractual EMI overrides the formula suggestion. `PaymentReminderWorker` reads Room locally, sends one- or three-day/overdue notifications, and warns when tomorrow's outgoings exceed Overall. A scheduled payment changes cash only after user confirmation creates one transaction linked to the exact due occurrence. Undo or deleting that Activity row removes the transaction and reopens the occurrence.

The Compose presentation layer shares `PageHeader`, `DetailHeader`, descriptive `SectionTitle`, `AppCard`, `ActionTile`, and `SettingsActionRow` across the five destinations and Add flows. Activity rows open `ActivityDetailSheet` before edit/delete. `FinanceNavigationDock` renders an accent-aware floating glass overlay with five equal-width destinations, a circular selected-icon state, and sufficient icon/label height for supported display scales. It is layered over scrollable page content instead of occupying `Scaffold.bottomBar`; shared scroll-end clearance keeps final content reachable, while floating assistant/Add actions remain outside the dock. AI Runtime uses the same overlay rule across its four destinations, and Runtime Chat now folds capability-filtered image/audio pickers into one `+` menu inside a compact glass composer. `SettingsScreen` starts at a compact category index and renders one saveable internal `SettingsPage` at a time; subpage Back returns to the index, and all Finance AI/invoice-intelligence controls are confined to Advanced options. The editor save action remains fixed above keyboard/navigation insets.

`ReportEngine` applies inclusive date, scope, category and measure filters before producing charts, detail rows and CSV. Every line exposes cash amount, separate economic income/expense impacts, and external liquid-account cash-in/cash-out impacts. All-finance economic reports use the current user's shared allocation; a selected shared-group report uses complete group amounts. Principal is neutral in Economic and included in Cash flow when it really moved; interest remains the borrowing cost. A private `ExpenseSet` is a named personal container referenced from normal transactions, not a member-authorized sharing group. Deleting it defaults to atomically deleting the container and every member transaction; the explicit Keep entries path detaches those transactions instead.

Personal and shared entries can contain up to three 5 MB `EntryAttachment` values. Each stores validated metadata and base64 bytes inside the same entity payload. This intentionally favors a simple offline-first/private deployment: the attachment is atomic with the note, available without the server, and automatically inherits the entity's owner/group authorization. Sync batches are bounded by payload size to avoid combining many attachment-heavy operations.

`SyncManager` performs push before pull:

1. Coalesce repeated offline edits to the same entity and read up to 100 durable pending operations, capped by the 24 MB request boundary.
2. Authenticate with the current access token, refreshing once on HTTP 401.
3. Push each operation with the last observed server `baseVersion`; the server validates references and commits the whole batch or rolls it all back. Accepted or duplicate operation IDs are removed locally.
4. Pull authorized changes after the last committed `serverSeq` cursor, paging bootstrap/pull responses.
5. Merge each ordered page, cursor and entity-version map into Room atomically.
6. Show **Up to date**, retain retryable work as **Offline**, or retain a stale/rejected edit as **Attention** rather than overwriting silently.

The private debug APK permits HTTP only for localhost, emulator loopback, and `10.0.2.2`. Release builds reject every non-HTTPS origin. URLs with credentials, paths, queries, or fragments are rejected before a sync client is constructed.

The application registers two validated internal entry points: `venusta://connect` for account enrollment and `venusta://join-group` for one specific shared group. The embedded CameraX/ML Kit scanner accepts only these Venusta QR payloads. Account QRs prefill the HTTPS server and one-use registration invitation; group QRs prefill the matching one-use group invitation. Neither contains a password or session token.

## Server data path

The API stores synchronized domain payloads in `sync_entities`. Security and ordering fields remain relational and server-controlled. An accepted mutation and its `change_log` entry commit in the same PostgreSQL transaction. `operation_id` is unique, making a retry idempotent.

Personal operations are rewritten to the authenticated user's UUID and are visible only to that user. Group operations require active membership. Creating a group also creates its administrator membership. Group invite codes and registration invite codes are stored only as SHA-256 hashes.

Passwords use Argon2id. Access and refresh tokens are opaque random values; only SHA-256 hashes are stored server-side. Access tokens expire after 15 minutes. Refresh tokens expire after 30 days and rotate on every use.

Users may self-delete with exact username and password confirmation. Trash mode revokes all sessions and makes the account inaccessible for 90 days; an owner can restore it. Startup, dashboard access, and an hourly server worker purge expired Trash. Immediate or administrator permanent deletion removes personal data and identity. Shared groups with remaining members are transferred and anonymized through ordered system changes so deletion does not damage their ledgers.

## Deployment boundary

PostgreSQL has no published host port. The API is published only on host loopback (`127.0.0.1:8080`) and on the internal Docker edge network. The optional Tailscale sidecar proxies private HTTPS to `finance-api:8080`. The CUDA inference container has no host port, no database network, no Docker socket, a read-only local-model mount, a read-only filesystem, dropped capabilities, bounded CPU/memory/PIDs, and only an internal network shared with the API. Its isolated cache volume is writable solely for owner-initiated model downloads.

The API runs as a non-root user with a read-only filesystem. Its small executable tmpfs is required by the Argon2 JNA runtime. Secrets are generated under ignored `.secrets/` files and mounted as Docker secrets.

The same API serves the private Admin Dashboard at `/dashboard`. Public dashboard requests can retrieve the configured server address, generate a bounded QR SVG, or use the normal registration/login endpoints. Owner-only dashboard routes require an ephemeral browser session created by the local `venusta.py dashboard` command. The helper exchanges the administrator key for a one-use launch token, and the browser receives a 30-minute `HttpOnly`, `SameSite=Strict` cookie.

The backup service writes a PostgreSQL custom dump in private tmpfs, lists it, encrypts it with GPG AES-256 AEAD OCB, decrypts/lists it again, and only then publishes the `.dump.gpg`, SHA-256, verification marker, and health timestamp under `data/backups`. Restore drills use an isolated randomly credentialed PostgreSQL container. The current API, backup, and PostgreSQL images scan with zero critical/high findings; the stable Tailscale operating-system layer also scans clean, while four upstream binary findings remain explicitly tracked.

Every service has CPU, memory, and PID bounds. API, backup, and Tailscale drop all Linux capabilities, run with no-new-privileges and read-only filesystems, and receive only narrow tmpfs/volume mounts. PostgreSQL runs from a minimal Alpine PostgreSQL 17.11 image. Public, authentication, administrator, invite, deletion, and sync endpoints apply purpose-specific rate limits; limiter keys that could reveal identity or tokens are hashed.

## Implemented API

| Method | Route | Authorization |
|---|---|---|
| `GET` | `/health/live` | Public |
| `GET` | `/health/ready` | Public |
| `POST` | `/v1/admin/registration-invites` | Deployment administrator key |
| `POST` | `/v1/auth/register` | Valid registration invite |
| `GET` | `/v1/auth/username-availability` | Public; no-store validation result |
| `POST` | `/v1/auth/login` | Username and password |
| `POST` | `/v1/auth/refresh` | Active refresh token |
| `POST` | `/v1/auth/logout` | Access token |
| `POST` | `/v1/registration-invites` | Access token; one use, maximum 5 per user per 24 hours |
| `GET` | `/v1/me` | Access token |
| `GET` | `/v1/inference/status` | Access token; readiness and caller-only token/context counters |
| `POST` | `/v1/inference/sessions` | Access token; open immutable retained inference profile |
| `POST` | `/v1/responses` | Access token + caller-owned session ID; streaming OpenAI Responses request |
| `POST` | `/v1/inference/sessions/{sessionId}/cancel` | Access token + session ownership |
| `DELETE` | `/v1/inference/sessions/{sessionId}` | Access token + session ownership |
| `POST` | `/v1/me/profile` | Access token; update display name |
| `DELETE` | `/v1/me/account` | Access token + exact username + password; 90-day Trash or immediate permanent deletion |
| `POST` | `/v1/groups/{groupId}/invites` | Group administrator |
| `POST` | `/v1/group-invites/accept` | Access token + invite code |
| `POST` | `/v1/sync/push` | Access token + scoped authorization |
| `GET` | `/v1/sync/pull` | Access token; results filtered by scope |
| `GET` | `/v1/sync/bootstrap` | Access token; full authorized snapshot |
| `GET` | `/dashboard` | Public dashboard shell; owner controls remain locked |
| `GET` | `/v1/dashboard/config` | Public server enrollment configuration |
| `GET` | `/v1/dashboard/qr.svg` | Public QR SVG for a bounded caller-supplied value |
| `POST` | `/v1/dashboard/admin/launch` | Deployment administrator key; local helper exchange |
| `POST` | `/v1/dashboard/admin/redeem` | Single-use, 60-second launch token |
| `GET` | `/v1/dashboard/admin/summary` | Active owner browser session |
| `POST` | `/v1/dashboard/admin/registration-invites` | Active owner browser session |
| `POST` | `/v1/dashboard/admin/users/{username}/status` | Active owner browser session; disable or restore |
| `DELETE` | `/v1/dashboard/admin/users/{username}` | Active owner browser session + typed username; permanent deletion |
| `POST` | `/v1/dashboard/admin/logout` | Active owner browser session |

## Current MVP limits

- The Android conflict UI reports Attention and preserves the stale local operation, but it does not yet offer field-by-field merge controls.
- Room intentionally keeps one encrypted aggregate snapshot. This is simple and atomic for a small private deployment, but very large attachment libraries will eventually need normalized rows/blob storage.
- Per-device session listing/revocation, group-member removal, and tombstone compaction are not yet exposed. Disabling a user revokes all active sessions. Purpose-specific authentication, lookup, administrator, invite, deletion, and sync rate limits are implemented; a distributed limiter is unnecessary while one private API instance is the supported topology.
- Tailscale cannot be connected automatically without an auth key created by the tailnet owner.
- Server inference uses compatible downloaded GGUF models selected through the owner dashboard; the Android `.litertlm` file cannot be reused by the server container. Remote Finance chat is text-only; invoice images continue to use on-device vision/OCR.
- Physical-phone acceptance for 1.0.0 is separate from automated build verification. Check UI/insets, retained AI sessions, tools, invoice OCR/PDF, image bridge, privacy controls, backup restoration and private HTTPS generation on the intended device.
- Inline attachments increase Room/PostgreSQL/change-log and backup size; the enforced limit is three files of 5 MB each per entry.

Gated storage work is defined by [Long-term standardized data architecture](LONG_TERM_DATA_ARCHITECTURE.md).
