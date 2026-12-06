# Architecture decision records

One record for each major decision. A record is never edited to change its decision: a new record supersedes it.

| ADR | Decision | Version | Status |
|---|---|---|---|
| [0006](0006-assistant-prepares-entries.md) | Assistant prepares ledger entries; the user saves them | Unreleased | Accepted |
| [0007](0007-assistant-changes-with-undo.md) | Assistant changes the ledger and basic settings, with Undo | Unreleased | Accepted |
| [0008](0008-venusta-name-and-glass-design.md) | Venusta name and the glass design | Unreleased | Accepted |
| [0011](0011-android-app-with-encrypted-local-ledger.md) | Native Android app with an encrypted local ledger | 1.0.0 | Accepted |
| [0012](0012-sync-change-log-last-writer-wins.md) | Sync through an ordered change log, last writer wins | 1.0.0 | Accepted |
| [0013](0013-private-network-and-token-sessions.md) | Private network access and hashed token sessions | 1.0.0 | Accepted |
| [0014](0014-ai-on-device-or-own-server.md) | AI runs on the phone or on the owner's server only | 1.0.0 | Accepted |
| [0015](0015-kotlin-server-with-postgresql.md) | Kotlin server with PostgreSQL, run in Docker Compose | 1.0.0 | Accepted |
| [0016](0016-backups-encrypted-with-a-separate-secret.md) | Backups are encrypted with a secret kept apart from the data | 1.0.0 | Accepted |

The records hold product and architecture decisions only. Numbers 0001 to 0005, 0009 and 0010 held repository and release notes; they were removed and stay in the git history. Records 0011 to 0016 are recovered from the code and older notes, and the owner accepted them.
