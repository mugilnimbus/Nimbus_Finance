# Architecture

This page is the short version. The [architecture model](architecture/index.html) holds every part and journey. The [detailed architecture](architecture/DETAIL_INDEX.md) and the [implementation map](project/LOW_LEVEL_ARCHITECTURE.md) hold the rest.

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
| Offline-first ledger, integer money, read-only assistant at 1.0.0 | [ADR 0001](adr/0001-initial-release.md) |
| CI starts only by hand; Dependabot raises updates; no publishing workflow | [ADR 0010](adr/0010-ci-and-dependabot.md), which supersedes ADR 0003 |
| Two public repositories | [ADR 0005](adr/0005-two-public-repositories.md) |
| The assistant changes records only through cards the user taps, with Undo | [ADR 0007](adr/0007-assistant-changes-with-undo.md) |
| Names: Venusta and Nimbus AI | [ADR 0008](adr/0008-venusta-name-and-glass-design.md), [ADR 0009](adr/0009-repository-and-ai-app-names.md) |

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
