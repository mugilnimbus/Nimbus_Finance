# Architecture decision records

One record for each major decision. A record is never edited to change its decision: a new record supersedes it.

| ADR | Decision | Version | Status |
|---|---|---|---|
| [0001](0001-initial-release.md) | Venusta 1.0.0 initial release | 1.0.0 | Accepted |
| [0002](0002-private-sources-public-install-hub.md) | Private sources, single public install hub | 1.0.0 | Superseded by ADR 0005 |
| [0003](0003-no-github-automation.md) | Owner-directed removal of GitHub automation | 1.0.0 | Superseded by ADR 0010 |
| [0004](0004-simplified-repositories.md) | Simplified repositories and focused source files | 1.0.0 | Superseded by ADR 0005 for the repositories; the source-file split stays |
| [0005](0005-two-public-repositories.md) | Two public repositories | 1.0.0 | Accepted |
| [0006](0006-assistant-prepares-entries.md) | Assistant prepares ledger entries; the user saves them | Unreleased | Accepted |
| [0007](0007-assistant-changes-with-undo.md) | Assistant changes the ledger and basic settings, with Undo | Unreleased | Accepted |
| [0008](0008-venusta-name-and-glass-design.md) | Venusta name and the glass design | Unreleased | Accepted |
| [0009](0009-repository-and-ai-app-names.md) | GitHub repository Venusta and the Nimbus AI app | Unreleased | Accepted |
| [0010](0010-ci-and-dependabot.md) | Checks run on GitHub, and Dependabot raises updates | Unreleased | Accepted |
| [0011](0011-android-app-with-encrypted-local-ledger.md) | Native Android app with an encrypted local ledger | 1.0.0 | Proposed |
| [0012](0012-sync-change-log-last-writer-wins.md) | Sync through an ordered change log, last writer wins | 1.0.0 | Proposed |
| [0013](0013-private-network-and-token-sessions.md) | Private network access and hashed token sessions | 1.0.0 | Proposed |
| [0014](0014-ai-on-device-or-own-server.md) | AI runs on the phone or on the owner's server only | 1.0.0 | Proposed |

Records 0011 to 0014 are recovered from the code and older notes. They stay Proposed until the owner confirms them.
