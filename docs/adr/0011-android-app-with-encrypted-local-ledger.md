# ADR 0011: Native Android app with an encrypted local ledger

| Field | Value |
|---|---|
| Status | Proposed |
| Version | 1.0.0 |
| Requirements | US-001, NFR-001, NFR-006 |
| Recovered from | `android/app/build.gradle.kts`, `data/LocalDatabase.kt`, `data/LocalCipher.kt`, `domain/Money.kt`; ADR 0001 |

## Context

| Force | Detail |
|---|---|
| Problem | The ledger must work with no network and never lose an entry |
| Constraint | Money must add up exactly in every currency |
| Constraint | Financial data must be unreadable to other apps and to Android cloud backup |

## Decision

Kotlin with Jetpack Compose and Room, Android 8.0 or later. The whole ledger and the sync outbox are one AES-GCM encrypted row, with the key in the Android Keystore. Money is a whole number of hundredths.

## Alternatives

| Option | Rejected because |
|---|---|
| Not recorded | No source names another stack |
| Normalized tables with a double-entry journal | Planned, not built (R-95); the aggregate stays the store of record |

## Consequences

| Effect | Detail |
|---|---|
| ✅ Benefit | Every save is one encrypted write; offline use is the normal case |
| ⚠️ Cost | Each save rewrites the whole aggregate, on the main thread (`FinanceRepository.kt:365`) |
| ⚠️ Cost | Attachments travel as base64 inside the aggregate and the change log (R-96 Planned) |
