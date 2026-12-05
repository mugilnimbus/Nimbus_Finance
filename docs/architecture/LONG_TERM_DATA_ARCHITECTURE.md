# Long-term standardized data architecture

Status: **canonical contract implemented and tested; normalized physical-store cutover pending**
Reviewed for: **1.0.0**

This document fixes the durable storage target for Venusta. The canonical Kotlin money, book, journal, domain-record, snapshot-validation, and composable query contracts are implemented under `com.venusta.app.domain`. The complete Room-compatible normalized storage contract is fixed in `NORMALIZED_FINANCE_SCHEMA.sql`. Live application data still uses the encrypted `FinanceState` Room snapshot while the physical-table cutover remains pending. The owner explicitly waived compatibility migration work for existing installed data because a restorable backup exists; this does not waive accounting, idempotency, backup/restore, or device-verification gates for the new schema.

The target is deliberately hybrid:

- normalized relational tables hold current state and support fast local queries;
- a balanced double-entry journal is the monetary source of truth;
- domain tables preserve user workflows such as subscriptions, loans, groups, and investments;
- an outbox, accepted-operation receipts, ordered change feed, versions, and tombstones provide offline synchronization;
- attachments live as encrypted files/objects with relational metadata rather than base64 inside finance rows;
- assistant conversations and action receipts are encrypted, local-only by default, and separate from the finance ledger.

Pure JSON aggregate storage is not the long-term target. Pure event sourcing is also not the target: the journal is immutable monetary history, but ordinary domain state remains directly queryable.

## 1. Non-negotiable invariants

1. **Money uses signed 64-bit integer minor units.** Floating point is forbidden for stored or calculated money.
2. **Every posted monetary event balances.** Within one book and currency, the sum of all posting amounts for a journal entry must equal zero.
3. **A domain action and its journal, outbox row, and action receipt commit atomically.** Partial financial writes are impossible.
4. **Stable UUIDs identify records.** Names, labels, usernames, and category text are presentation—not identity.
5. **Corrections preserve history.** Posted journal entries are reversed and replaced; they are not silently edited or deleted.
6. **Current Venusta meanings survive migration.** Overall, Personal, Owed to you, Income, Spent, Account out, Cash flow, Economic, group position, loan principal/interest, investment cost basis, and cash requirement must produce parity with the current verified implementation.
7. **Local-first remains mandatory.** Screens read Room only, and a valid local command succeeds without waiting for a server.
8. **One currency never balances against another implicitly.** A first release may permit one currency per book; later foreign exchange must use explicit rate and conversion entries.
9. **Scope is structural.** Personal, group, and business data carry a book and authorization scope in the database, not only in UI filters.
10. **AI is not a financial source of truth.** Every assistant turn is interpreted by the selected local model, but the assistant receives typed query tools and change tools whose changes run only after the user confirms them. Deterministic Finance code filters, calculates, and returns financial facts; the model only chooses a tool and writes the final natural-language answer.

## 2. Canonical type and naming rules

The Android and server physical schemas may use platform-native representations, but they share one logical contract.

| Concept | Canonical rule |
|---|---|
| Identifier | Client-generated UUID; immutable |
| Money | `BIGINT` minor units plus ISO 4217 `currency_code` |
| Business date | Calendar `DATE`; Room may store the exact epoch-day integer |
| Recorded instant | UTC `TIMESTAMPTZ`; local display uses the recorded zone/offset when available |
| Optimistic version | Monotonic `BIGINT` per synchronized entity |
| Soft deletion | Nullable `deleted_at` plus an ordered tombstone change |
| Audit fields | `created_at`, `updated_at`, actor/device where applicable |
| Scope | `scope_type` plus immutable `scope_id`; a book also owns the accounting boundary |
| Enumerations | Closed uppercase codes in storage; localized labels only in UI |
| Notes | Bounded Unicode text; never interpreted as trusted instructions |

Common indexes cover active scope/date queries, foreign keys, outbox status, due occurrences, and ordered synchronization cursors. Server constraints enforce valid enum values, positive unsigned domain amounts where appropriate, and all parent/scope relationships.

## 3. Accounting books and journal

Each independent accounting boundary owns a `ledger_book`:

- `PERSONAL`: one private book per user;
- `GROUP`: one member-authorized shared book per group;
- `BUSINESS`: one owner-only book per startup or small business.

`ledger_accounts` are the chart of accounts inside a book. User-visible `financial_accounts` map to asset or liability ledger accounts; categories map to income or expense ledger accounts. System accounts cover equity/opening balances, receivables, payables, cost basis, realised gains/losses, and inter-book clearing.

### Core journal tables

| Table | Essential columns and purpose |
|---|---|
| `ledger_books` | `id`, `book_type`, `owner_scope_type`, `owner_scope_id`, `base_currency_code`, lifecycle fields |
| `ledger_accounts` | `id`, `book_id`, stable `code`, name, `account_class` (`ASSET`, `LIABILITY`, `EQUITY`, `INCOME`, `EXPENSE`), subtype, active/archive fields |
| `journal_entries` | `id`, `book_id`, `business_date`, recorded instant/zone, description, source type/id, status, reversal links, version fields |
| `journal_postings` | `id`, `journal_entry_id`, `ledger_account_id`, signed `amount_minor`, `currency_code`, optional category/dimension references |
| `cross_book_links` | Correlates separately balanced journal entries when money crosses personal, group, or business books |

The database must reject a transition from draft to posted unless postings balance per `(journal_entry_id, currency_code)`. Because ordinary SQL row constraints cannot calculate an arbitrary multi-row sum, posting is performed only through a transaction-bound command procedure/service that checks the invariant; the server additionally enforces it in its transaction boundary and tests it with database integration tests.

Examples:

- Grocery expense: debit Groceries expense, credit the selected bank asset.
- Credit-card purchase: debit category expense, credit the card liability; no cash leaves yet.
- Card repayment: debit card liability, credit bank asset; economic spending remains unchanged.
- Loan repayment: debit loan liability for principal, debit interest expense, credit bank asset for the exact total.
- Personal investment contribution: a balanced personal entry credits bank and debits investment/cost-basis asset; a separately balanced business entry receives capital, linked through `cross_book_links`.
- Owner-paid group expense: a personal entry credits the owner's bank and debits group receivable; the group book records expense and participant obligations. Both entries balance independently.

## 4. Normalized current-state tables

Domain tables explain *what workflow occurred* and point to the journal entries that explain *what it did to money*.

### Identity, scope, and accounts

- `users`, `device_sessions`, `registration_invites`
- `finance_groups`, `group_members`, `group_invites`
- `ledger_books`, `ledger_accounts`
- `financial_accounts`: stable user-facing account ID, book, backing ledger account, account type, liquid/non-liquid classification, opening date, archive state
- `categories`: stable UUID, book/scope, kind (`INCOME` or `EXPENSE`), display name, backing ledger account, active/archive state, optional built-in semantic key

A category rename updates display text without changing IDs or historical references. Category creation and all other mutations remain ordinary Finance command/UI operations; the assistant's query registry is read-only.

### Transactions, allocations, and budgets

- `transactions`: income/expense workflow record, selected financial account, positive total, category when unitemized, date/time, merchant/payee, payment method, note, and `journal_entry_id`
- `transaction_line_items`: ordered allocation rows with stable ID, positive amount, description, and `category_id`; exact sum must equal the parent total
- `expense_sets` and membership/reference fields for private collections
- `budgets`: book/scope, `category_id`, cycle rule, integer limit, active dates
- `transfers`: source/destination accounts, positive amount, business date, and journal/cross-book links

Line items allocate one parent movement; they never create additional cash postings or duplicate Activity rows.

### Loans and payment planning

- `loans`: direction, principal, purpose, lender/borrower, start/reconciliation data, rate mode/rate, repayment-plan fields, and account/cash treatment
- `loan_payments`: exact total, principal, interest, date/time, cash-effect flag, origin, and `journal_entry_id`; total must equal principal plus interest
- `scheduled_payments`: recurrence definition, category/account defaults, reminder policy, and lifecycle
- `scheduled_occurrences`: exact due date and status (`DUE`, `PAID`, `SKIPPED`, `CANCELLED`), with the linked transaction/payment ID when paid

Recurrence definitions do not imply payment. Only an occurrence-linked posted transaction or loan payment changes money.

### Groups

- `shared_entries`: group, type, payer/receiver member, amount, date/time, note, category, and group journal link
- `shared_entry_participants`: stable member ID and participation metadata
- `shared_entry_splits`: exact allocated minor units per participant; sum equals the parent amount
- `settlements`: payer, receiver, amount, date/time, and linked personal/group journal entries

Cached names may support offline display, but ownership and allocation always use stable user/member IDs.

### Investments and businesses

- `investments`: owner, type, ownership percentage, ledger scope, status, and associated personal/business books
- `investment_accounts`: named business-facing account mapped to a ledger account
- `investment_entries`: workflow type, amount, date/time, personal/business account references, and journal/cross-book links
- `investment_valuations`: effective date, stake value in minor units, currency, source/note

Valuations are dated measurements, not journaled cash. Realised sales, distributions, fees, salary, and capital movements use journal entries according to the existing personal/business boundary.

## 5. Attachments and large objects

Attachment bytes must leave finance JSON before the normalized storage cutover; the read-only assistant never receives attachment bodies.

`attachments` stores metadata: immutable ID, owning entity type/ID, scope, file name, MIME type, byte count, SHA-256 digest, encryption version, storage key, and lifecycle fields. Local bytes live in app-private encrypted files; server bytes live in private object/file storage encrypted at rest. Authorization is derived from the owning entity and rechecked on every fetch.

Required controls:

- transactional staging so a domain record never points to a missing committed file;
- garbage collection only after retention and reference checks;
- MIME sniffing, bounded size/count, decompression limits, and image/PDF sanitization;
- no attachment body in Room rows, sync change rows, logs, or assistant prompts;
- encrypted portable backup includes a manifest, hashes, metadata, and encrypted blobs.

## 6. Offline synchronization schema

### Android Room

Room contains the normalized finance tables plus:

| Table | Purpose |
|---|---|
| `sync_outbox` | Durable typed operation with `operation_id`, entity/scope, command version, base entity version, payload, status, attempt/error metadata |
| `sync_cursor` | Last fully applied server sequence for each authorized stream |
| `entity_versions` | Last accepted server version per synchronized entity |
| `sync_conflicts` | Durable user-visible conflict details without overwriting the local edit |
| `migration_checkpoints` | Idempotent progress, counts, hashes, and completion state for snapshot migration |

The normalized SQLite database should use a supported Room-compatible encrypted SQLite provider with a random database key wrapped by Android Keystore. This retains queryability that per-field ciphertext would remove. Session tokens remain separately Keystore-encrypted. An unreadable database stays locked and recoverable; it is never replaced with an empty ledger automatically.

### Server PostgreSQL

Normalized tables are the synchronized current-state truth. Generic JSON remains only at the protocol/audit boundary:

| Table | Purpose |
|---|---|
| `accepted_operations` | Unique `operation_id`, actor/session, request hash, result/version metadata; provides idempotency receipts |
| `change_log` | Monotonic `server_seq`, entity/scope, action, accepted version, bounded serialized change for authorized pull |
| `entity_tombstones` | Deleted entity identity, scope, final version, deletion time, retention state |
| `audit_events` | Security and administrative events; excludes secret values and attachment/chat bodies |
| `schema_migrations` | Immutable migration version/checksum record |

An uploaded command is authenticated and authorized, validates the base version and all references, applies domain state plus journal plus accepted-operation plus change-log rows in one PostgreSQL transaction, and then returns the receipt. Retry of the same operation returns the same outcome without a second financial effect.

Client and server do not need byte-identical table layouts. They do need the same stable IDs, types, invariants, command versions, and financial semantics.

## 7. Assistant storage and query boundary

The embedded finance assistant receives no raw SQL, repository object, or direct mutation capability; its change tools return unsaved changes that the user confirms. Every natural-language user turn goes through the selected local model; there is no keyword/rule-based intent matcher or parallel deterministic intent-routing path. The local model calls a small versioned allowlist of typed Finance queries and change tools and produces the final conversational answer after receiving the result.

Local encrypted tables are separate from finance truth:

- `assistant_conversations`: title, created/updated time, optional expiry, no finance scope authority;
- `assistant_messages`: role, bounded visible content, delivery state, model/protocol metadata; never hidden chain-of-thought;
- `assistant_tool_trace`: bounded tool name, sanitized arguments, timing, result count/evidence IDs, and token telemetry for user-visible transparency; no hidden reasoning.

Conversation persistence is local-only and independently clearable. The server does not receive chat history. Financial facts come from indexed deterministic projections such as the composable activity query, current financial status, loans, credit cards, payment schedules/subscriptions, group positions, and investments. Tool outputs carry exact integer-minor-unit values, currency definitions, interpreted ranges, result counts, and bounded evidence IDs. The model may summarize and explain those returned facts, but it cannot calculate authoritative totals or claim data that a tool did not return.

### Context management contract

Every model turn receives a bounded, structured context assembled by Finance:

1. a minimal system instruction: act as the user's finance assistant, use tools for financial facts, never invent data, and answer naturally;
2. compact session facts: current date, timezone, base/display currency, authenticated scope, and sync freshness;
3. the retained visible conversation within the configured context window;
4. concise schemas for the small read-only tool set;
5. only the requested bounded tool result, with exact ranges, currencies, totals, and evidence IDs.

The model may iteratively call read tools or ask a clarification within a strict turn/size/time budget. Finance validates every emitted tool call against its schema and current authorization scope. Missing, malformed, unsupported, ambiguous, or out-of-scope arguments produce a structured error or clarification request; they never fall through to guessed execution. Dates such as “yesterday” or “this cycle” are chosen by the model and resolved to exact bounds by the deterministic tool layer.

If the local model/runtime is missing, incompatible, stopped, or out of memory, the assistant cannot interpret a new natural-language request. It presents an honest unavailable state and a shortcut to the corresponding normal app screen. Existing Finance screens, deterministic calculations, and synchronization remain fully operational.

Settings has no assistant tool registration. This is enforced by the command/query registry and authorization policy, not merely by hiding Settings in the chat UI.

## 8. Query and mutation paths

```mermaid
flowchart LR
    U[User text or voice] --> P[Local model intent and tool planner]
    P --> R[Read-only typed tool registry]
    R --> Q[Deterministic query service]
    Q --> N[Bounded structured result]
    N --> A[Local model final answer]
    UI[Finance UI action] --> V[Typed command validation]
    V --> T[Atomic local transaction]
    T --> D[Domain rows]
    T --> J[Balanced journal]
    T --> O[Outbox and action receipt]
    O --> S[Background sync]
```

The local model always interprets the user's assistant turn and may request clarification, select read tools, and narrate their results. It cannot manufacture IDs or perform database mutation. Normal Finance UI actions use the same canonical command/journal boundary and can later be exposed only through a separately approved capability change.

## 9. Migration from the current schema

Migration is phased and reversible. No phase deletes the current encrypted snapshot or generic server entities merely because the new tables were created.

### Phase 0 — Freeze semantics and fixtures

- Record the current Room schema 3 assistant/journal phase and PostgreSQL migrations as the source baseline for the remaining domain-table cutover.
- Build golden ledgers covering accounts/openings, itemized transactions, groups/splits/settlements, transfers, cash and financed loans, schedules, investments, deletions, and offline conflicts.
- Capture current Home, Activity, Reports, CSV, account balances, group positions, loan balances, and investment results for parity comparison.

### Phase 1 — Introduce the command and journal contract

- Define versioned typed UI commands and deterministic read interfaces; expose only the read interfaces to the assistant.
- Implement journal generation and invariant tests behind the current UI without switching persisted reads.
- Add idempotency IDs and action receipts to every UI/domain mutation before physical-store cutover.

### Phase 2 — Add normalized Room tables in parallel

- Create normalized tables, encrypted database configuration, indexes, and migration checkpoints.
- In one resumable migration, decode the current snapshot, preserve every UUID, write domain rows/journal entries, and compare counts and deterministic hashes.
- Keep the encrypted legacy snapshot intact. Reopening the app must safely resume or roll back an incomplete migration.

### Phase 3 — Prove financial parity

- Run old and new calculation engines against the same migrated fixtures.
- Require exact minor-unit equality for every user-visible total and every report line.
- Verify balance equations, item allocation sums, loan component sums, group allocation sums, schedule occurrence linkage, and deletion cascades.
- Exercise password backup/restore and process-death/restart before accepting the new store.

### Phase 4 — Normalize server current state

- Add forward-only PostgreSQL migrations for normalized domain/journal/receipt/blob metadata tables.
- Backfill from `sync_entities` while preserving entity UUID, scope, version, tombstone status, and `server_seq` history.
- Dual-read comparison is allowed; uncontrolled permanent dual-write is not. One transaction-bound adapter owns any temporary compatibility write.

### Phase 5 — Controlled cutover

- Switch deterministic reads first, then writes, behind a migration-complete marker.
- Test offline edits, duplicate delivery, stale versions, paging, group membership loss, device reinstall, and server restore.
- Retain a rollback-capable encrypted export and legacy source rows for a defined release window.
- Remove legacy snapshot/entity payload paths only after production backup and restore drills pass and no supported client depends on them.

## 10. Acceptance gates

The migration is not complete until all are true:

- zero unbalanced posted journal entries;
- zero orphan domain, posting, category, account, attachment, or schedule links;
- exact old/new parity for all golden financial outputs;
- duplicate command and duplicate sync delivery create one effect only;
- command, journal, outbox, and receipt survive or roll back together under forced failure;
- encrypted migration, lock/recovery, backup, restore, and wrong-password tests pass;
- personal/group/business authorization and cross-book isolation pass server integration tests;
- attachment loss, tamper, oversized input, and cleanup cases pass;
- supported upgrade paths work from real prior Room/server versions;
- physical-device offline, process-death, low-storage, performance, and thermal checks pass;
- read-only assistant queries produce the same deterministic facts as equivalent UI/report queries.

## 11. Explicitly deferred decisions

Before implementation begins, small architecture spikes must select and benchmark:

- the Room-compatible encrypted SQLite provider and key rotation/recovery procedure;
- local attachment encryption/streaming and server object-storage implementation;
- the first supported multi-currency boundary and explicit FX model;
- the exact normalized PostgreSQL table split for investment and group projections;
- retention durations for tombstones, change rows, assistant history, and action receipts.

These choices may refine physical storage, but they may not weaken the invariants or migration gates above.
