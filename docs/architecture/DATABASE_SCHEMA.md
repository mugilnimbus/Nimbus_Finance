# Implemented database schema

Status: **Android Room schema 3 / server 1.0.0; PostgreSQL tables remain unchanged because typed categories use the validated scoped JSON entity store and inference sessions remain memory-only**
Migrations: `server/src/main/resources/db/migration/001_initial_schema.sql`, `002_account_trash_and_deletion.sql`

This document describes the physical production schema in use today. The canonical replacement contract is now implemented in Kotlin and fixed as executable SQLite/Room-compatible reference DDL, but live reads and writes have not yet cut over from the encrypted snapshot. The design and cutover gates are specified in [Long-term standardized data architecture](LONG_TERM_DATA_ARCHITECTURE.md), and the full DDL is [NORMALIZED_FINANCE_SCHEMA.sql](NORMALIZED_FINANCE_SCHEMA.sql).

Money remains inside validated JSON payloads as signed 64-bit integer minor units. Identifiers are UUIDs. PostgreSQL timestamps use `TIMESTAMPTZ`.

## Canonical contract implemented before cutover

The following source contracts are compiled and unit tested:

- `domain/Money.kt`: exact currency definition, signed `Long` minor units, overflow-safe arithmetic, and multi-currency `MoneyBag` totals that never silently net currencies;
- `domain/Ledger.kt`: personal/group/business books, chart-of-accounts classes, debit-positive/credit-negative postings, per-currency balance checks, immutable posted history, exact reversals, and cross-book correlation;
- `domain/FinanceRecords.kt`: normalized accounts, categories, counterparties, transactions/allocations, transfers, budgets, loans/payments, schedules/occurrences, cards, investments/valuations/flows, groups/splits/settlements, attachment metadata, obligations, and current financial status;
- `domain/CanonicalFinanceSnapshot.kt`: whole-dataset uniqueness, referential, currency, scope, book, journal, reversal, split, and projection-evidence validation;
- `domain/FinanceQuery.kt`: composable deterministic filters, pagination-independent totals, grouping, sorting, separate economic/cash measures, multi-account references, and journal/domain evidence.

`NORMALIZED_FINANCE_SCHEMA.sql` is the canonical physical-table contract. It is valid SQLite DDL and currently defines 38 normalized tables plus the required indexes. It is a target contract, not evidence that Room schema 3 already stores user data in those tables.

## Android Room

### `app_snapshot`

| Column | Type | Constraint | Purpose |
|---|---|---|---|
| `id` | INTEGER | PK, always 1 | Singleton application record |
| `financeStateJson` | TEXT | NOT NULL | Legacy plaintext during migration; `encrypted:v2` marker afterward |
| `syncStateJson` | TEXT | NOT NULL | Legacy plaintext during migration; `encrypted:v2` marker afterward |
| `financeStateCiphertext` | TEXT | nullable only during v1 migration | AES-GCM encrypted finance aggregate |
| `syncStateCiphertext` | TEXT | nullable only during v1 migration | AES-GCM encrypted cursor, entity-version map, and outbox |

Room replaces this row inside one SQLite transaction. Consequently a visible local edit and its pending operation cannot be committed separately. Migration 1→2 adds ciphertext columns and encrypts prior JSON using AES-GCM with a non-exportable Android-Keystore key. The text columns become an `encrypted:v2` marker. The repository removes legacy plaintext preferences only after the encrypted row is durable. Decrypt/decode failure locks mutation and preserves the unreadable row for recovery.

Android 3.6 keeps invoice scanning inside the existing encrypted snapshot and scoped JSON entity store. OCR/model candidates are transient. Confirmation creates one ordinary parent `Transaction` with embedded `lineItems`, and one `PendingOperation`, atomically. Backup aggregate schema 2 normalizes additive time/payment/item fields while Room physical schema remains 2. `.litertlm` bytes remain only under AI Runtime private storage and never enter Finance Room, backup, sync, server, or source control.

## PostgreSQL identity and sessions

### `users`

`id UUID PK`, case-insensitive unique `username CITEXT`, `display_name`, Argon2id `password_hash`, `status`, `deleted_at`, `purge_after`, and audit timestamps. Status is `ACTIVE`, `DISABLED`, or `TRASHED`. A trashed account retains its rows but cannot authenticate; `purge_after` schedules permanent deletion 90 days after self-service Trash.

### `registration_invites`

Hashed administrator- or user-issued invite codes with expiry, usage limit/count and revocation metadata. `created_by_user_id` is nullable for administrator invites and cascades user-created unused invitations when their creator is permanently deleted. Raw codes are returned once and never stored.

### `device_sessions`

One row per login/phone: user, display-only device name, hashed access token and expiry, hashed refresh token and expiry, last-seen and revocation timestamps. Refresh rotates both token hashes transactionally.

## PostgreSQL sharing

### `finance_groups`

Group UUID, creator UUID and creation/deletion timestamps. Group display content is stored as the current `GROUP` entity payload.

### `group_members`

Composite key `(group_id, user_id)`, role (`ADMIN` or `MEMBER`), join/leave timestamps and last membership change sequence. Active membership gates every group push and pull.

### `group_invites`

Hashed code, group, creator, expiry, usage limit/count and revocation timestamp. Only an active group administrator can create one.

## PostgreSQL synchronization

### `sync_entities`

| Column | Purpose |
|---|---|
| `entity_type`, `entity_id` | Domain discriminator and UUID |
| `scope_type`, `scope_id` | `PERSONAL` + user UUID or `GROUP` + group UUID |
| `owner_user_id` | User who last wrote the current value |
| `version` | Server-controlled optimistic version |
| `server_seq` | Sequence of the last accepted mutation |
| `payload JSONB` | Current serialized domain value, null for deletion |
| `deleted_at`, timestamps | Tombstone and audit timing |

Primary key: `(entity_type, entity_id, scope_type, scope_id)`.

Supported entity types are `PROFILE`, `FINANCIAL_ACCOUNT`, `CATEGORY`, `TRANSACTION`, `BUDGET`, `EXPENSE_SET`, `TRANSFER`, `LOAN`, `LOAN_PAYMENT`, `SCHEDULED_PAYMENT`, `INVESTMENT`, `INVESTMENT_ACCOUNT`, `INVESTMENT_ENTRY`, `INVESTMENT_VALUATION`, `GROUP`, `GROUP_EXPENSE`, and `SETTLEMENT`. `GROUP_MEMBER` is emitted from the relational membership table during bootstrap/pull. `PROFILE` carries the per-user monthly-cycle start day. `FINANCIAL_ACCOUNT` is an owner-only stable UUID/name/type/active record; finance payloads reference that UUID so account renames preserve history. `TRANSACTION` may reference an expense set or the scheduled-payment occurrence that created it. `LOAN` and `LOAN_PAYMENT` are personal owner-only entities with due/reminder metadata and exact principal/interest parts. A loan payload also carries `purpose`, `downPaymentMinor`, signed `initialAccountChangeMinor`, `cashTreatment`, backward-compatible `initialCashImpactMinor`, and an optional paired `reconciledBalanceMinor`/`reconciledEpochDay`. A payment carries `affectsCashBalance` and `origin`, so historical liability reconciliation can remain visible without changing present account cash. Missing fields decode to full-history/real-cash defaults for existing records. `SCHEDULED_PAYMENT` stores exact completed due dates and has no cash effect by itself; its linked transaction stores schedule and due-date IDs so deletion can reopen that occurrence. `INVESTMENT` is the passive/startup aggregate; `INVESTMENT_ACCOUNT` is a business-only account; `INVESTMENT_ENTRY` carries capital, operations, payouts, sales, assets, business loans, transfers, and attachments; `INVESTMENT_VALUATION` stores the dated value of the owner's stake. All four are personal scope. `GROUP_EXPENSE` is the backward-compatible shared-entry discriminator and carries `type=EXPENSE|INCOME`, category, account, and attachments.

Attachments are embedded in their owning entity JSON as UUID, file name, MIME type, exact size, and base64 bytes. The API accepts no more than three attachments per entry and 5 MB per attachment. Therefore personal attachments inherit owner-only scope and shared attachments inherit active-group-member scope without a separate blob ACL. Current values and ordered change history can contain attachment bytes; encrypted PostgreSQL backups cover both.

`FINANCIAL_ACCOUNT` carries opening balance/date, `ASSET|LIABILITY` nature, and `LIQUID|NON_LIQUID` availability. `INVESTMENT` carries `ledgerScope=WHOLE_COMPANY|OWNERS_SHARE`. Shared expenses and settlements carry optional stable server user IDs beside cached offline display names. The API validates account, expense-set, schedule, loan, investment, investment-account, and group-member references inside the same PostgreSQL transaction as the pushed batch. Sync requests are capped at 24 MB and bootstrap records are paged.

Each loan payload has an `interestMode`: `KNOWN_RATE`, `DERIVED_FROM_PAYMENT`, or `VARIABLE_RATE`. `annualInterestBps` is the normalized rate used by schedules and balance calculations. `HomePanelPreferences`, `invoiceScanMode` and `showCashRequirement` are phone-local presentation preferences, not synchronized entities. Cash requirements derive from canonical transactions, transfers, loans/payments, scheduled occurrences and group balances, not a duplicate stored balance. Report measures are derived in memory. Loan-payment JSON is normalized so `principalMinor + interestMinor == amountMinor`, keeping the total authoritative and preserving a valid principal.

### Standardized personal transaction payload

`TRANSACTION` additionally carries optional `minuteOfDay` (0–1439), `paymentMethod` (up to 80 characters), and up to 200 embedded `lineItems`. Each line contains a UUID, description, positive integer-minor-unit amount, and category. When lines exist, their sum must exactly equal parent `amountMinor`. The parent is the only cash/account movement; line items are category/report allocations and never independent entities or Activity rows. Older payloads decode with empty/default values, while malformed allocations are rejected by the server and removed during local backup normalization rather than being double-counted.

### `change_log`

Append-only ordered mutation log. `server_seq BIGSERIAL` is the download cursor. `operation_id UUID UNIQUE` is the idempotency key. Each row also records actor/session, scope, entity, action, submitted base version, accepted server version, payload and acceptance time.

### `schema_migrations`

Applied migration version, SHA-256 checksum and timestamp. Startup refuses to silently accept a changed migration checksum.

### `audit_events`

Security-event envelope for actor, session, event type, result, metadata and time. The table exists; expanded event coverage is follow-up hardening.

## Entity relationships

```mermaid
erDiagram
    USERS ||--o{ DEVICE_SESSIONS : owns
    USERS ||--o{ REGISTRATION_INVITES : creates
    USERS ||--o{ FINANCE_GROUPS : creates
    USERS ||--o{ GROUP_MEMBERS : joins
    FINANCE_GROUPS ||--o{ GROUP_MEMBERS : contains
    FINANCE_GROUPS ||--o{ GROUP_INVITES : offers
    USERS ||--o{ GROUP_INVITES : creates
    USERS ||--o{ SYNC_ENTITIES : writes
    USERS ||--o{ CHANGE_LOG : acts
    DEVICE_SESSIONS ||--o{ CHANGE_LOG : submits
    SYNC_ENTITIES ||--o{ CHANGE_LOG : versions
```

## Scope invariants

- The API replaces `PERSONAL/SELF` with the authenticated user UUID.
- A personal pull returns only rows where `scope_id` equals that user UUID.
- A group push requires an active `group_members` row.
- A group pull returns rows only for groups with an active membership row.
- PostgreSQL is reachable only on the internal Compose network.

## Account lifecycle and historical foreign keys

Migration 002 adds Trash metadata to `users` and the creator reference to `registration_invites`. It changes `finance_groups.created_by_user_id`, `group_invites.created_by_user_id`, `sync_entities.owner_user_id`, `change_log.actor_user_id`, and `change_log.device_session_id` to nullable references with `ON DELETE SET NULL` where required. This permits a permanent identity deletion while retaining an ordered, anonymous shared record for surviving group members. `audit_events.user_id` also uses `ON DELETE SET NULL`, although the deletion workflow removes the target user's audit rows.

Disable/restore changes status and revokes sessions without deleting rows. Trash additionally stores deletion/purge timestamps. Permanent deletion removes personal entities and change history. A group with no remaining member is deleted; otherwise ownership is transferred and the deleted participant's structured username/display-name fields are anonymized in both current entities and older shared change-log payloads before membership removal. Short-lived owner launch tokens and owner browser sessions remain API-memory-only and are never written to PostgreSQL.
