# Changelog

Each version lists what was added, changed, fixed and removed.

## Unreleased

### Added

- The app is named Venusta, with a new icon from NASA's Magellan image of Venus.
- A new look: frosted glass over a soft glow, in Night (dark) or Pearl (light), with six glow colours. Venus gold is the default.
- One glass dock replaces the tab bar and the floating buttons. Tap its left button for sections, swipe it to change section, tap or swipe up for the assistant, and use its camera and plus buttons to add entries. Settings hides the dock. The dock and the chat bar float over the screen, so content scrolls behind them, and they glow in your glow colour. The screen redraws only when something changes, so the display follows the phone's refresh-rate setting. On phones with adaptive refresh (Android 15 and later), Venusta asks for about 30 Hz in the assistant chat, 60 Hz for normal changes and the highest rate while scrolling.
- Add an expense or income from the assistant chat, for example "Spent 250 on lunch from Cash". The assistant prepares a card; nothing is saved until you tap Save.
- Money borrowed or lent in the assistant chat, for example "Got 400 from A, repay in 6 months", becomes a loan card, not income.
- After you save an entry from the chat, the chat says what was saved and where, with an Edit button that opens it.
- The assistant starts each chat with a short ledger overview: accounts and balances, loans, investments, groups and categories, all calculated by the app.
- Attach an invoice photo in the assistant chat. Finance reads it, shows the entry on a card, and opens the full review when any detail is uncertain.
- Invoice photos are read twice, by the vision model and by OCR, when the AI runtime is installed. The card shows when both reads found the same total.
- One message can hold several entries ("tea 2 and cake 4"); each gets its own card.
- Assistant cards for transfers, loan payments, investments, shared expenses, settlements, scheduled payments and budgets.
- Edit or delete any saved entry from the chat. The card shows each field as it is and as it will be; a delete is red and needs a tap.
- The assistant changes basic settings at once: name, currency, colour, light or dark mode, month start day, receipt scanner and Home panels. Security settings stay in Settings.
- Undo for every assistant change, kept with the chat message until the chat is cleared. Undo refuses when the record was changed again since.
- A saved entry shows in the chat as a card read from the ledger, with Edit.
- A ring in the chat header shows how full the model's context is; tap it for the session telemetry. Settings can hide it.
- The Venusta logo on the Home header, and a one-colour notification icon.
- Save an encrypted backup straight to the phone's storage with **Save to phone**, or share it to OneDrive, Google Drive or another app.
- `scripts/check.py` runs every check: Android unit tests, lint and APK, server tests and jar, documentation links.
- `docs/ARCHITECTURE.md` (main parts, runtime, test strategy) and `docs/API.md` (every server operation and who may call it).
- The self-hosting guide shows how to share expenses in a group.
- `server/scripts/venusta.py` sets up and runs the server on Windows and Linux: `setup`, `status`, `address`, `dashboard`, `add-model`, `backup`, `copy-backup`, `restore-drill`. It builds the server in a JDK 17 container when the computer has no JDK 17.
- The server AI model unloads after 5 idle minutes and frees GPU memory; the next request loads it again. The dashboard setting **Unload after idle** changes the time, and 0 keeps it loaded.
- `venusta.py restore` replaces the live server database with a backup. It asks you to type RESTORE, saves a safety backup first, and restores in one transaction, so a failed restore changes nothing.
- `scripts/setup.py` prepares a new computer for development: it checks git and JDK 17, finds the Android SDK, and publishes the Nimbus AI contract.
- CI on Linux and Windows that you start from the GitHub Actions tab, and monthly Dependabot updates for Gradle, Docker and GitHub Actions.
- The architecture model (`docs/architecture/index.html`): every part, line, journey and data item, with a checker.
- Requirements as user stories with Given/When/Then acceptance criteria, and decision records 0001 to 0009 for the product and architecture decisions.

### Changed

- The owner dashboard icon is the Venus logo.
- The GitHub repository is `mugilnimbus/Venusta`. Old `Nimbus_Finance` links and clone addresses lead to it.
- The on-device AI app is named Nimbus AI everywhere in Venusta. Its Android ID and contract package do not change.
- The README installs the app from source, with every command, and lists what to know before use.
- Decisions are architecture decision records in `docs/adr/`. Requirements are numbered in `docs/REQUIREMENTS.md`.
- The Android app ID is `com.venusta.app`, so Venusta installs as a new app. Move data with an encrypted backup: older `.nimbusbackup` files still restore.
- New backups are `.venustabackup` files.
- Server, Docker and setting names use Venusta. An existing server starts with a new, empty database volume; restore it from a backup.
- Home shows your available balance, one "Today" summary calculated by the app, and your three latest entries. The other Home panels follow your Home layout settings.
- Rows show a category icon; spending is shown in plain text and income in green.
- Finance app, server and docs are one public repository under Apache-2.0. The on-device AI runtime has its own repository.
- Release APKs are GitHub Release files, not tracked files.
- Every entry editor uses one layout: the amount on top, then rows for category, account, date and the rest. Category and account open a searchable picker with recent choices first. Clear has a five-second Undo instead of a confirmation.
- The Add sheet has three quick tiles (expense or income, scan a receipt, move money) and grouped rows below.
- The Home spending donut is replaced by a stacked bar with the top five categories in aligned rows.
- Bottom sheets close with a downward swipe or Back, and an editor keeps its draft when closed.
- Activity searches match an exact amount, so "2.40" finds an entry whose note is in another language.
- An entry from the chat with no account named goes to the main Bank account, not the first account in the list.
- On the private server, session telemetry shows "Private server model".
- The assistant's default context is 8,192 tokens.
- A sync change the server refuses is held aside and shown; other changes and new records from the server still sync.

### Fixed

**Invoice scanning**

- A loyalty-points or savings line no longer replaces the invoice total; a zero total is ignored.
- A quantity before a price ("Coffee 2 3.50") no longer joins the price.
- A three-letter word before a price ("Green tea 300") stays in the item name.
- Phone, order and card numbers are no longer read as items.
- Dates are read strictly; year-first dates work; an ambiguous day and month, a future date, and a foreign currency are flagged.
- A printed date, time and payment method win over the model's values.
- The model can no longer preselect Income; it can only suggest it.
- Expense lines offer expense categories only, and switching to Income offers income categories.
- A double tap on Save no longer saves the invoice twice; a failed image attachment is shown after saving.

**App**

- Floating buttons no longer cover amounts or the Mark paid button.
- Editing a scheduled payment's start date or interval keeps paid occurrences paid.
- A save while local data is locked for recovery no longer closes the app.
- A double tap on Send in the assistant no longer sends the message twice.
- Two parallel token refreshes no longer sign the phone out.
- A change still waiting to sync is no longer overwritten by an older change from the server.
- "Spent 12 on lunch with cash" no longer gets a "recorded" reply without a card.
- A transfer shows its amount in Activity and on Home.
- The assistant renews an expired sign-in instead of failing with "A valid access token is required".
- The invoice scanner stays open while a scan runs.
- Changes from your other phones and group members arrive when you return to the app, and every minute while it is open. Before, they arrived only after a restart or a change of your own.
- A new shared entry is paid by you by default, not by the group's first member.
- "1 members" and "1 entries" read "1 member" and "1 entry".
- The restore hint names `.nimbusbackup` files again.

**Server**

- One invalid change in a sync batch is refused alone, with `INVALID_CHANGE`, instead of failing the whole request.
- Changes commit in sequence order, so a phone cannot skip a change made at the same time on another phone.
- Sync and bootstrap pages are limited in size as well as in count.
- Request bodies are limited before they are read: 24 MB for sync push, 64 KB for every other route.
- A replayed change ID only matches the same user's earlier change.
- Accepting a group invitation no longer demotes a group admin.
- Login takes the same time for an unknown user as for a wrong password.
- The group-invitation rate limit no longer resets with each new guess.
- An unreachable private model returns 503; a stalled model stream ends after 2 minutes with an error event.
- The inference status check starts loading the selected model, so the assistant no longer stays at "preparing" after the model was unloaded.
- The restore drill uses the project's own PostgreSQL image, so it needs no image download.

### Removed

- The old detailed architecture notes (`docs/project/`, and the older pages in `docs/architecture/`). The architecture model, the requirements and the decision records replace them.
- The PowerShell setup scripts that `venusta.py` replaces: `setup-server.ps1`, `server-status.ps1`, `get-server-address.ps1`, `open-dashboard.ps1`, `create-backup.ps1`, `copy-verified-backup.ps1`, `restore-drill.ps1`.
- The assistant no longer offers `propose_entry`; the `add_*` tools replace it. Calls to the old name still work.

## 1.0.0

First release for users.

### Added

**Finance app**

- Track income and expenses without an internet connection.
- Organize accounts, budgets, shared group expenses, loans, scheduled payments and investments.
- Review finances in reports and save encrypted backups.
- Sync records through your own server.
- Ask an AI assistant about your records, on the phone or on your server.

**Server**

- Run your own server for sync and AI assistance.
- Manage the server and AI models through an owner dashboard.
- Keep encrypted server backups and connect phones through Tailscale.
