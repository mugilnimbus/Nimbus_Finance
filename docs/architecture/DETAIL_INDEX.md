# Self-hosted synchronization architecture

Status: **Android 1.0.0 / Nimbus AI 1.0.0 / server 1.0.0 implemented; normalized physical-store and encrypted-object cutovers remain gated**
Reviewed for: **1.0.0**

This package describes the current Venusta implementation: an offline-first Android application that can use this Windows computer as a private synchronization server running in Docker.

## Documents

- [Implemented system architecture](IMPLEMENTED_SYSTEM_ARCHITECTURE.md)
- [Approved long-term standardized data architecture](LONG_TERM_DATA_ARCHITECTURE.md)
- [Embedded finance assistant risk register](AI_ASSISTANT_RISK_REGISTER.md)
- [Security, privacy, recovery, and supply-chain controls](SECURITY_PRIVACY_AND_RECOVERY.md)
- [Finance assistant and invoice AI flows](AI_ASSISTANT_AND_INVOICE_FLOWS.md)
- [Database schema](DATABASE_SCHEMA.md)
- [Architecture diagrams](DIAGRAMS.md)

## Decision summary

- Room/SQLite is the Android source of truth for every screen.
- Local writes never wait for the server.
- A durable outbox synchronizes changes when connectivity returns.
- The backend is a small Kotlin/Ktor API plus PostgreSQL in Docker Compose.
- PostgreSQL is never exposed directly to phones or the public internet.
- Tailscale is packaged as an optional Docker sidecar; joining the user's tailnet requires a one-time auth key.
- The private Admin Dashboard provides owner status, user overview, one-use invitations, and QR phone enrollment without putting credentials in QR codes.
- Personal rows are owner-only; group rows require active membership.
- Money remains integer minor units and no automatic currency conversion is performed.
- Reports expose two projections over the same rows: Cash flow includes external liquid-account principal movements, while Economic keeps principal neutral and counts only interest as borrowing cost.
- Home and Activity are derived local projections: available balance combines actual personal/group cash movements, receivables/payables remain separately visible, and Activity combines personal, expense-set, shared, settlement, and transfer records.
- Named private expense sets remain owner-only, while shared groups remain membership-authorized; both can be selected independently in historical/custom reports and exact CSV exports.
- User-managed financial accounts have stable owner-only IDs, so multiple banks, renames, archives, and historical balances remain independent and synchronized.
- Completing a scheduled payment records the exact due occurrence; Undo or deleting its linked Activity entry reopens it in Upcoming Payments.
- Expense-set deletion defaults to cascading through member transactions, with an explicit Keep entries alternative.
- Financed purchases record principal as debt without false cash and can record a real initial/down payment separately.
- Personal and shared entries may carry up to three inline 5 MB attachments that inherit the entry's sync authorization.
- Account deletion supports recoverable 90-day Trash, administrator restore, immediate permanent deletion, and anonymous preservation of joint records required by remaining members.
- Appearance independently supplies a System/Light/Dark base and a contrast-tested Purple/Emerald/Ocean/Sunset accent, so the base controls neutral surfaces while the accent propagates through Home, navigation, reports, group markers, scanner guidance, and QR rendering.
- Room schema 3 encrypts the atomic snapshot/outbox and assistant session material with Android-Keystore keys and adds normalized assistant confirmations, receipts, journal entries, and postings. Automatic Android backup of ledger/session state remains blocked; password-encrypted portable recovery remains available for finance data.
- The approved long-term target replaces snapshot/JSON financial truth with normalized current-state tables and a balanced double-entry journal, while preserving local-first atomic outbox behavior through a gated migration.
- The embedded assistant uses typed read tools across Home, Activity, Reports, Invest, and Groups, and change tools whose results wait on a confirm card with Undo. It cannot access security settings, raw SQL, attachments, unrestricted repository objects, or credentials.
- Optional app lock, task-preview hiding, screenshot/screen-share blocking, strict production HTTPS, bounded temporary caches, rate limiting, resource-constrained containers, verified encrypted restore drills, dependency verification and local tests form the current defence-in-depth baseline. CI starts only by hand, and no publishing workflow is configured (ADR 0010).
