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

### Changed

- The Android app ID is `com.venusta.app`, so Venusta installs as a new app. Move data with an encrypted backup: older `.nimbusbackup` files still restore.
- New backups are `.venustabackup` files.
- Server, Docker and setting names use Venusta. An existing server starts with a new, empty database volume; restore it from a backup.
- Home shows your available balance, one "Today" summary calculated by the app, and your three latest entries. The other Home panels follow your Home layout settings.
- Rows show a category icon; spending is shown in plain text and income in green.
- Finance app, server and docs are one public repository under Apache-2.0. The on-device AI runtime has its own repository.
- Release APKs are GitHub Release files, not tracked files.
- The assistant can prepare entries for you to save. It still cannot change settings or existing records.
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
