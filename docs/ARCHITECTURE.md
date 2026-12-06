# Architecture

This page is the short version. The [architecture model](architecture/index.html) holds every part and journey. Its main parts name the code that builds them.

## The whole system

![Venusta deployment choices](images/architecture.svg)

The phone owns the ledger and works offline. Nimbus AI and the personal server are optional. Each one adds only a device the owner trusts.

## Main parts

| Part | Where | Responsible for | Owns |
|---|---|---|---|
| Venusta app | `android/` | Ledger, calculations, reports, assistant tools, sync client | Encrypted Room database, outbox, chat history |
| Nimbus AI app | [Nimbus_Mobile_AI_Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime) | On-device model inference through a Binder interface | Model files, its own chat |
| Finance API | `server/server/` | Accounts, sessions, sync, groups, invitations, owner dashboard, inference relay | Nothing: state lives in PostgreSQL |
| PostgreSQL | `server/infrastructure/postgres/` | Synced records, change log, users, groups | Docker volume `finance-db-data` |
| Backup service | `server/infrastructure/backup/` | Daily encrypted, verified database dumps | `server/data/backups/` |
| Tailscale sidecar | `server/infrastructure/tailscale/` | Private HTTPS address for phones | Docker volume `tailscale-state` |
| Inference engine | `venusta-inference` service (llama.cpp) | Server AI on an NVIDIA GPU | `server/models/` |
| Setup script | `server/scripts/venusta.py` | Setup, status, backups, restore drill, dashboard login | `server/.env`, `server/.secrets/` |

## How an entry moves between phones

1. The app saves the entry in its encrypted Room database and adds it to the outbox.
2. The sync client pushes the outbox to `POST /v1/sync/push`. The API applies each batch in one transaction and adds it to the change log.
3. Another phone pulls `GET /v1/sync/pull` when the app opens, when it returns to the foreground, and every minute while it is open.
4. The other phone applies the changes and recalculates its own balances.

Group records go only to the group's members. Personal records go only to the owner's own phones.

## Decisions that shape the system

| Decision | Record |
|---|---|
| Native Android app; the ledger is kept encrypted on the phone, with integer money | [ADR 0001](adr/0001-android-app-with-encrypted-local-ledger.md) |
| Kotlin and Ktor server with PostgreSQL, run in Docker Compose | [ADR 0002](adr/0002-kotlin-server-with-postgresql.md) |
| Sync through an ordered change log; the last writer wins | [ADR 0003](adr/0003-sync-change-log-last-writer-wins.md) |
| The server is reached only over the private network, with hashed token sessions | [ADR 0004](adr/0004-private-network-and-token-sessions.md) |
| Phone and server backups are encrypted with a secret kept apart from the data, and verified | [ADR 0005](adr/0005-backups-encrypted-with-a-separate-secret.md) |
| AI runs on the phone or on the owner's server, never a cloud provider | [ADR 0006](adr/0006-ai-on-device-or-own-server.md) |
| The assistant prepares entries; the user saves them | [ADR 0007](adr/0007-assistant-prepares-entries.md) |
| The assistant changes records only through cards the user taps, with Undo | [ADR 0008](adr/0008-assistant-changes-with-undo.md) |
| Name Venusta and the glass design | [ADR 0009](adr/0009-venusta-name-and-glass-design.md) |
| Planned: double-entry ledger in any currency, saved one record at a time (accepted, not built) | [ADR 0010](adr/0010-double-entry-ledger-in-any-currency.md) |

## Runtime

| Service | Image | Host port | Started by |
|---|---|---|---|
| `finance-db` | `venusta-postgres:17` (built locally) | None | `venusta.py setup` |
| `finance-api` | Built from `server/server/Dockerfile` | `127.0.0.1:8080` only | `venusta.py setup` |
| `finance-backup` | Built from `server/infrastructure/backup/` | None | `venusta.py setup` |
| `tailscale` | Pinned `tailscale/tailscale` | None; HTTPS on the private network | `venusta.py setup --tailscale` |
| `venusta-inference` | Pinned llama.cpp CUDA image | None | `venusta.py setup --inference` |

`uv run scripts/venusta.py status` shows the containers, the API, server AI, the phone address and the latest verified backup.

## Test strategy

| Level | What it covers | How to run | Needs |
|---|---|---|---|
| Android unit tests | Money maths, reports, loans, sync merge, backup crypto, assistant tool contracts, Undo | `uv run scripts/check.py --android` | JDK, Android SDK, Nimbus AI contract |
| Android lint | Android API use, resources, accessibility warnings | Same command | Same |
| Server tests | Rate limits, sync request limits, wire protocol, configuration, inference relay | `uv run scripts/check.py --server` | JDK 17 or Docker |
| Documentation links | Every relative link in the Markdown files | `uv run scripts/check.py --docs` | Python through uv |
| Assistant evaluation | Real model answers against a fixed ledger | `./gradlew :app:testDebugUnitTest --tests '*AssistantEvalTest*'` with `VENUSTA_EVAL_URL` set | A running model endpoint |
| Device tests | UI, assistant, invoice pipeline and sync on a phone | `./gradlew :app:connectedDebugAndroidTest` | A phone without real records |
| Backup restore drill | The latest server backup restores into a throwaway database | `uv run scripts/venusta.py restore-drill` | The running server |

- Do not run device tests on a phone that holds real records: they write test data.
- A passing build, a mock test or a model reply is not proof that a feature works on a real phone.
