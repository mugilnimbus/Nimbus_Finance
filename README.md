# Venusta

**Can you track your money and ask an AI about it without your finances going to someone else's cloud?**

Venusta is an offline-first Android finance app. Your ledger stays on your phone, sync runs on a server you own, and AI runs on your phone or your own computer.

How it works: the app calculates every amount itself with exact integer money. The optional AI assistant reads those results through Finance tools, so it can explain your finances but never invent them. It can add, edit or delete entries from chat or an invoice photo: each change waits on a card for your tap, and every change has Undo.

```bash
git clone https://github.com/mugilnimbus/Nimbus_Finance.git
```

## Names

| Item | Name |
|---|---|
| App | Venusta |
| Android app ID | `com.venusta.app` |
| Backup files | `.venustabackup`; older `.nimbusbackup` files still restore |
| GitHub repository | Nimbus_Finance |
| On-device AI app | Nimbus AI Runtime, a separate app |

## Choose how to use Venusta

Each level adds only devices you trust.

| Level | You need | You get | Your data lives on |
|---|---|---|---|
| Ledger only | An Android phone | Full finance tracking, offline | Your phone |
| + On-device AI | The phone and [Nimbus Mobile AI Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime) | An AI assistant that runs on the phone | Your phone |
| + Personal server | The phone and your own computer | Sync across phones, shared groups, server AI | Your phone and your computer |

## What it does

- Track income, expenses and accounts with a custom monthly cycle.
- Manage budgets, loans, credit cards, scheduled payments and subscriptions.
- Split shared expenses in groups.
- Track investments with return on investment and multiple on invested capital.
- Scan an invoice and allocate its lines to categories.
- Read reports in cash-flow and economic views, and export CSV.
- Save encrypted backups.
- Ask the assistant about your records, type a new entry, or show it an invoice photo. It prepares a card; nothing is saved until you tap Save.
- Move around with one glass dock: swipe it to change section, swipe up to ask the assistant.
- Choose Night or Pearl, and a glow colour: Venus (default), Aurora, Purple, Emerald, Ocean or Sunset.

Feature and metric definitions are in [FINANCE_FEATURES.md](docs/FINANCE_FEATURES.md).

## How it works

![Venusta architecture](docs/images/architecture.svg)

The Venusta app owns the phone ledger and calculates every financial answer. The Runtime app provides optional on-device inference through a Binder interface. For server use, the phone connects through Tailscale HTTPS to your server, which handles authenticated sync and optional inference. The [architecture docs](docs/README.md) describe each part.

## Install the app

1. Download the Finance APK and `SHA256SUMS.txt` from the [latest release](https://github.com/mugilnimbus/Nimbus_Finance/releases/latest).
2. Verify the APK hash. On Linux run `sha256sum Venusta-v*.apk`. In PowerShell run `Get-FileHash ./Venusta-v1.0.0.apk -Algorithm SHA256`.
3. Compare the full hash with `SHA256SUMS.txt`.
4. Open the APK on Android. Allow installation from your browser or file manager, then disable that permission again.
5. Open Finance and set your accounts, currency and monthly cycle.

Android 8.0 or later is required.

Before an update, save and verify an encrypted app backup. Install the update over the existing app. Do not uninstall an app that holds your only records. An APK with a different signing identity cannot update the existing installation.

## On-device AI

1. Install [Nimbus Mobile AI Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime).
2. In Runtime, download a supported model that fits the phone's memory and storage.
3. In Finance, open **Settings → Advanced options → AI assistant** and select the on-device provider.
4. Test the assistant and compare an answer with Home or Reports.

Model downloads need the internet. Inference stays on the phone.

## Personal server

The server adds sync, shared groups and optional server AI. It runs in Docker on your own computer and connects to phones through Tailscale. Follow the [self-hosting guide](docs/SELF_HOSTING.md) for setup, phone login, AI, backups and troubleshooting.

## Security and privacy

- Ledger data stays on the phone unless you enable sync or send assistant context to your own inference server.
- Tailscale protects transport. Sync is not end-to-end encrypted against the server owner.
- AI tools cannot write financial entries. Check important answers against your records.
- Do not post financial data, backups, credentials, invitation codes or private addresses in GitHub issues.

Report a vulnerability as described in [SECURITY.md](docs/SECURITY.md).

## Development

The repository holds two independent Gradle builds.

| Folder | Holds |
|---|---|
| `android/` | Finance Android app (`com.venusta.app`), unit and device tests, Room schemas |
| `server/` | Ktor sync and inference API, PostgreSQL migrations, Docker and Tailscale files, server scripts |
| `docs/` | Product intent, architecture, decisions, security, self-hosting guide |

Requirements: JDK 17 and Android SDK Platform 35 for `android/`; Docker and [uv](https://docs.astral.sh/uv/) for `server/`. Server setup builds inside a JDK 17 container when the computer has no JDK 17.

The Finance app depends on the `com.nimbus.mobile:nimbus-ai-contract` package from [Nimbus_Mobile_AI_Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime). Clone that repository beside this one and publish the contract first. Gradle reads it from the `.packages` folder beside both repositories, or from `NIMBUS_CONTRACT_REPOSITORY`.

| Task | Command |
|---|---|
| Publish the AI contract (in Nimbus_Mobile_AI_Runtime) | `./gradlew :ai-contract:publishReleasePublicationToNimbusContractRepository` |
| Android unit tests | `cd android && ./gradlew :app:testDebugUnitTest --dependency-verification=strict` |
| Android APK (Windows helper) | `android\scripts\build-apk.ps1 -NoVersionBump` |
| Server tests and jar | `cd server && ./gradlew :server:test :server:buildFatJar --dependency-verification=strict` |
| Server setup (Windows or Linux) | `cd server && uv run scripts/venusta.py setup --tailscale` |

APK helpers write to the ignored `var/dist/` folder.

## Status and limitations

- Version 1.0.0. The 1.0.0 APKs are debug-signed test builds, not production builds.
- This repository has no GitHub Release yet. The 1.0.0 test APKs are in the archived [Nimbus_Finance-legacy](https://github.com/mugilnimbus/Nimbus_Finance-legacy/tree/main/dist) repository.
- The guided server setup supports Windows on Intel/AMD with Docker Desktop.
- Server AI needs a compatible NVIDIA GPU.
- Open work is tracked in [GitHub Issues](https://github.com/mugilnimbus/Nimbus_Finance/issues).

## Credits

| Used | For | License |
|---|---|---|
| Kotlin, Jetpack Compose, Room | Android app | Apache-2.0 |
| Ktor | Server API | Apache-2.0 |
| PostgreSQL | Server database | PostgreSQL License |
| Tailscale | Private network between phone and server | BSD-3-Clause |
| llama.cpp | Server inference | MIT |
| ML Kit | On-device text recognition and QR scanning | ML Kit Terms |
| CameraX | Camera for invoice and QR scanning | Apache-2.0 |
| ZXing | QR code creation | Apache-2.0 |
| argon2-jvm | Password hashing on the server | LGPL-3.0 |
| Venus image [PIA00271](https://science.nasa.gov/photojournal/venus-computer-simulated-global-view-of-the-northern-hemisphere/), NASA/JPL Magellan | App icon (`branding/make_icons.py`) | NASA media, no copyright; no NASA endorsement implied |

## License

[Apache-2.0](LICENSE).
