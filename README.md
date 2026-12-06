# Venusta

**Can you track your money and ask an AI about it without your finances going to someone else's cloud?**

Venusta is an offline-first Android finance app. Your ledger stays on your phone, sync runs on a server you own, and AI runs on your phone or your own computer.

How it works: the app calculates every amount itself with exact integer money. The optional AI assistant reads those results through Finance tools, so it can explain your finances but never invent them. It can add, edit or delete entries from chat or an invoice photo: each change waits on a card for your tap, and every change has Undo.

```bash
git clone https://github.com/mugilnimbus/Venusta.git
```

## Names

| Item | Name |
|---|---|
| App | Venusta (`com.venusta.app`) |
| On-device AI app | Nimbus AI (`com.nimbus.ai.runtime`), from [Nimbus_Mobile_AI_Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime) |
| This repository | [mugilnimbus/Venusta](https://github.com/mugilnimbus/Venusta). Old `Nimbus_Finance` links lead here |
| Backup files | `.venustabackup`; older `.nimbusbackup` files still restore |

## Choose how to use Venusta

Each level adds only devices you trust.

| Level | You need | You get | Your data lives on | Setup |
|---|---|---|---|---|
| Ledger only | An Android phone | Full finance tracking, offline | Your phone | [Install the app](#install-the-app) |
| + On-device AI | The phone and Nimbus AI | An AI assistant that runs on the phone | Your phone | [On-device AI](#on-device-ai) |
| + Personal server | The phone and your own computer | Sync across phones, shared groups, server AI | Your phone and your computer | [Self-hosting guide](docs/SELF_HOSTING.md) |

## What it does

- Track income, expenses and accounts with a custom monthly cycle.
- Manage budgets, loans, credit cards, scheduled payments and subscriptions.
- Split shared expenses in groups, and settle up.
- Track investments with return on investment and multiple on invested capital.
- Scan an invoice and allocate its lines to categories.
- Read reports in cash-flow and economic views, and export CSV.
- Save encrypted backups to the phone, or share them to OneDrive, Google Drive or another app.
- Ask the assistant about your records, or tell it to add, change or delete an entry. Nothing changes until you tap the card.
- Move around with one glass dock: swipe it to change section, swipe up to ask the assistant.
- Choose Night or Pearl, and a glow colour: Venus (default), Aurora, Purple, Emerald, Ocean or Sunset.

Feature guide and metric definitions: [FINANCE_FEATURES.md](docs/FINANCE_FEATURES.md).

## How it works

![Venusta architecture](docs/images/architecture.svg)

The Venusta app owns the phone ledger and calculates every financial answer. Nimbus AI provides optional on-device inference through a Binder interface. For server use, the phone connects through Tailscale HTTPS to your server, which handles authenticated sync and optional inference. The [architecture page](docs/ARCHITECTURE.md) describes each part.

## Install the app

No GitHub Release is published yet, so build the APK from source. The build needs the Nimbus AI contract package, so clone both repositories into the same folder.

Requirements: Git, JDK 17 or newer, and the Android SDK Platform 35 (from [Android Studio](https://developer.android.com/studio) or its command-line tools). Set `ANDROID_HOME` to the SDK folder. The phone needs Android 8.0 or later.

1. Clone both repositories side by side:

   ```bash
   git clone https://github.com/mugilnimbus/Venusta.git
   git clone https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime.git
   ```

2. Publish the Nimbus AI contract into the `.packages` folder beside both repositories:

   ```bash
   cd Nimbus_Mobile_AI_Runtime
   ./gradlew :ai-contract:publishReleasePublicationToNimbusContractRepository
   ```

3. Build the Venusta APK:

   ```bash
   cd ../Venusta/android
   ./gradlew :app:assembleDebug
   ```

4. Turn on **USB debugging** on the phone, connect it, and install the APK:

   ```bash
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

5. Open Venusta. In **Settings → Profile & accounts**, set your name, currency and accounts. In **Settings → Cycle & reminders**, set the day your month starts.

On Windows, use `gradlew.bat` in place of `./gradlew`, or run `android\scripts\build-apk.ps1 -NoVersionBump`. It writes the APK and its checksum to `var\dist\`.

Before an update, save an encrypted backup. Install the update over the existing app. Do not uninstall an app that holds your only records. An APK signed with a different key cannot update the existing app.

## On-device AI

1. Build and install Nimbus AI on the same computer that built Venusta. The assistant connects only to a Nimbus AI that is signed with the same key:

   ```bash
   cd Nimbus_Mobile_AI_Runtime
   ./gradlew :ai-runtime:assembleDebug
   adb install -r ai-runtime/build/outputs/apk/debug/ai-runtime-debug.apk
   ```

2. In Nimbus AI, download a supported model that fits the phone's memory and storage.
3. In Venusta, open **Settings → Advanced options → AI assistant** and select **On device**.
4. Ask a question, and compare the answer with Home or Reports.

Model downloads need the internet. Inference stays on the phone.

## Personal server

The server adds sync, shared groups, encrypted server backups and optional server AI. It runs in Docker on your own computer and connects to phones through Tailscale. The short version, from the `server` folder:

```bash
uv run scripts/venusta.py setup --tailscale
uv run scripts/venusta.py status
uv run scripts/venusta.py dashboard
```

Then create an invitation in the dashboard, and choose **Settings → Sync & backup → Scan Venusta QR** on the phone. The [self-hosting guide](docs/SELF_HOSTING.md) has every step, the prerequisites, server AI, backups and troubleshooting.

## Need to know

- The phone is the source of truth. Venusta works offline; sync sends queued changes when the server is reachable again.
- An open app pulls changes from other phones and group members every minute, and when you return to it. **Sync now** in Settings pulls at once.
- Server sync is not a backup of everything: chat history, models and app settings stay on the phone. Save an encrypted backup too.
- Venusta cannot recover a backup password. Store it in a password manager.
- A registration invitation works once. Create one for each new person. It is not your Tailscale key or the server admin key.
- A Venusta password needs 12 to 128 characters. It goes only to your own server.
- Signing in with another account replaces the ledger on that phone with the other account's records. Save a backup first if the phone holds records that exist nowhere else.
- The assistant can be wrong. Check important answers against Home and Reports. Every assistant change has Undo until you clear the chat.
- On Xiaomi phones, `adb install` needs **Install via USB** in Developer options, and a tap on **Install** on the phone.

## Security and privacy

- Ledger data stays on the phone unless you turn on sync or send assistant context to your own inference server.
- Tailscale protects transport. Sync is not end-to-end encrypted against the server owner.
- The assistant changes records only through cards you tap. It cannot change sign-in, server, sync, backup, app-lock or erase settings.
- Do not post financial data, backups, credentials, invitation codes or private addresses in GitHub issues.

Report a vulnerability as described in [SECURITY.md](docs/SECURITY.md).

## Development

| Folder | Holds |
|---|---|
| `android/` | Venusta Android app (`com.venusta.app`), unit and device tests, Room schemas |
| `server/` | Ktor sync and inference API, PostgreSQL migrations, Docker and Tailscale files, `venusta.py` |
| `scripts/` | `setup.py`, which prepares a new computer, and `check.py`, which runs every check |
| `.github/` | Manual-start CI (Linux and Windows) and Dependabot updates |
| `docs/` | Requirements, architecture, API, decisions, security, guides |

Requirements: JDK 17, Android SDK Platform 35 and the Nimbus AI contract ([Install the app](#install-the-app), steps 1 and 2) for `android/`; Docker and [uv](https://docs.astral.sh/uv/) for `server/`. The server checks use a JDK 17 container when the computer has no JDK 17.

| Task | Command |
|---|---|
| Prepare a new computer (tools, Android SDK, Nimbus AI contract) | `uv run scripts/setup.py` |
| Run every check | `uv run scripts/check.py` |
| Android unit tests, lint and debug APK | `uv run scripts/check.py --android` |
| Server tests and jar | `uv run scripts/check.py --server` |
| Documentation links | `uv run scripts/check.py --docs` |
| Android unit tests only | `cd android && ./gradlew :app:testDebugUnitTest --dependency-verification=strict` |
| Server setup (Windows or Linux) | `cd server && uv run scripts/venusta.py setup --tailscale` |
| Architecture model check | `node docs/architecture/check.mjs` |
| Run CI on GitHub | Actions tab, **CI**, **Run workflow** |

[Requirements](docs/REQUIREMENTS.md) · [Architecture and test strategy](docs/ARCHITECTURE.md) · [API](docs/API.md) · [Decision records](docs/adr/README.md) · [Changelog](CHANGELOG.md)

## Status and limitations

- Version 1.0.0 plus the Unreleased changes in the [changelog](CHANGELOG.md). The APKs are debug-signed test builds, not production builds.
- No GitHub Release is published yet. The older 1.0.0 test APKs, under the Nimbus Finance name and app ID, are in the archived [Nimbus_Finance-legacy](https://github.com/mugilnimbus/Nimbus_Finance-legacy/tree/main/dist) repository.
- Server setup is tested on Linux with Docker Engine. Windows with Docker Desktop is supported by the script but not yet tested with it.
- Server AI needs a compatible NVIDIA GPU.
- Open work is tracked in [GitHub Issues](https://github.com/mugilnimbus/Venusta/issues).

## Troubleshooting

| Problem | What to check |
|---|---|
| Gradle cannot find `com.nimbus.mobile:nimbus-ai-contract` | Publish the contract ([Install the app](#install-the-app), step 2). Both repositories must be in the same folder |
| `SDK location not found` | Set `ANDROID_HOME` to the Android SDK folder |
| `INSTALL_FAILED_USER_RESTRICTED` | Allow installs over USB on the phone, then tap **Install** on its prompt |
| The assistant says Nimbus AI is not installed or not authorized | Build both apps on the same computer, so they share a signing key |
| Server and phone problems | [Self-hosting guide, troubleshooting](docs/SELF_HOSTING.md#troubleshooting) |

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
