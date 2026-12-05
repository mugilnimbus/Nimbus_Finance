# Venusta — decision log

## Unreleased — Venusta name and the glass design

**Decision:** The app is named Venusta. Its look is frosted glass over a soft glow, with one glass dock for navigation and the assistant.

**Reason:** The owner asked for an AI-first, minimal design and a new name that starts with Venus. Plain "Venus" is close to existing finance and consumer brands, so the name is one distinct word.

| Rule | How it is applied |
|---|---|
| One name everywhere | App ID `com.venusta.app`, Kotlin packages, backup format, sync header, server, Docker and settings all use Venusta. Venusta installs as a new app; older `.nimbusbackup` files still restore |
| Names that stay | The GitHub repository and the separate Nimbus AI Runtime app |
| Blur without a library | Glass is drawn with Compose graphics layers on Android 12+, with a tinted fill on older phones. Haze was not used: it adds about 25 libraries |
| Money colours keep their meaning | Spending is plain text, income is green; the glow colour never marks money |
| Readable text | White text on every gradient keeps 4.5:1 contrast, checked by unit tests |
| Every gesture has a button | Swipes on the dock repeat what its buttons do |
| No microphone button | Android speech recognition can send audio off the phone |

## Unreleased — Assistant changes the ledger and basic settings, with Undo

**Decision:** The assistant may add, edit and delete any ledger record and change basic app settings. Every ledger change waits on a card for the user's tap. Basic settings change at once. Every assistant change has Undo in the chat until the chat is cleared.

**Reason:** The owner asked for full access with deletes confirmed in the chat and Undo. Security settings stay with the owner.

| Rule | How it is enforced |
|---|---|
| The model never writes | Each tool returns an unsaved change; the tap runs the normal Finance save or delete, with its checks and side effects |
| The card shows the change | Each changed field as it is and as it will be; a delete shows the record and its side effects, such as a loan's payments |
| Records come from Finance | Edit and delete take a `ref` from `find_activity` or `get_details`; an unknown ref is refused |
| Loans keep their plan | Only a loan's person and note change through the assistant; amounts and dates change in the Loans editor |
| Settings the assistant may change | Name, currency, colour, light or dark mode, month start, receipt scanner, Home panels |
| Settings it may not change | Sign-in, server, sync, backups, app lock, erasing data. Asking ends in an answer, not a retry |
| Undo restores exactly | Before and after copies of every record a change touched, encrypted with the chat message. Undo refuses when a record changed again since |
| Undo lasts | Until the chat is cleared; it survives an app restart |

- This decision supersedes "Settings, deletes, edits of existing records, transfers, loans and schedules stay outside the assistant" in the entry below.
- Tools: `add_expense`, `add_income`, `add_transfer`, `add_loan`, `add_loan_payment`, `add_investment`, `add_shared_expense`, `add_settlement`, `add_schedule`, `set_budget`, `edit_entry`, `delete_entry`, `change_setting`, `find_activity`, `get_details`.

## Unreleased — Assistant prepares ledger entries; the user saves them

**Decision:** The assistant may prepare one expense or income entry, from chat text or from an invoice photo. The entry is saved only when the user taps Save on its card, or saves it from the full review screen.

**Reason:** The owner asked for entries from chat and from invoice photos. A prepared entry that the user confirms keeps the earlier rule: the model never writes to storage.

| Rule | How it is enforced |
|---|---|
| The model never saves | `propose_entry` returns an unsaved draft; Save calls the normal Finance save path |
| Finance builds every value | Type, amount, category, account and date are checked against the ledger; future dates and unknown categories are refused |
| One tap saves only a clean entry | No warnings; items equal the total; a photo needs two separate reads (vision model and OCR) that found the same total |
| Anything uncertain goes to review | Duplicate, default account, ambiguous date, unbalanced items, other currency, model suggests income |
| The chat never claims a save | The reply after a prepared entry is fixed text from Finance, not model text |

- This decision supersedes the read-only assistant boundary in "Venusta 1.0.0 initial release" below. The seven read tools are unchanged.
- Settings, deletes, edits of existing records, transfers, loans and schedules stay outside the assistant.

## 1.0.0 — Two public repositories

**Decision:** Venusta is two public repositories under the Apache-2.0 license.

| Repository | Holds |
|---|---|
| [Nimbus_Finance](https://github.com/mugilnimbus/Nimbus_Finance) | Finance Android app (`android/`), personal server (`server/`), docs |
| [Nimbus_Mobile_AI_Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime) | On-device LLM runtime app and its Binder client contract |

**Reason:** Finance is one product with one release. The Runtime is a general on-device LLM server that any app can use, so it has its own design and release cycle.

- This decision supersedes "Simplified repositories" and "Private sources, single public install hub" below.
- Release APKs are GitHub Release files. They are not tracked in git.
- The four earlier repositories are archived with a `-legacy` name or their original name.

## 1.0.0 — Simplified repositories and focused source files

The current distribution is two private Android source repositories, a public server source repository and a public APK hub with tracked dist downloads. This supersedes earlier private-server and image-only publishing plans. No CI, publisher credentials, SBOM plugin or scripted container audit is configured. Local tests, dependency verification, build tools and server backup/recovery remain.

Finance assistant settings moved into AssistantSettingsCard.kt; Runtime chat/composer/rendering moved into RuntimeChatScreen.kt; server configuration and wire models moved into ServerConfig.kt and Protocol.kt. Financial semantics, persistent schemas and app signing identities are unchanged. Environment loading rejects invalid numeric bounds and empty secret files. Obsolete model/thread environment settings and the duplicate download CLI are removed; model controls stay in the dashboard.

Duplicate setup/GitHub guides were removed in favor of public READMEs. Build helpers no longer copy APKs into a personal OneDrive folder. Verification does not replace existing 1.0.0 APKs, restart services or test against a data-bearing phone.

## 1.0.0 — Owner-directed removal of GitHub automation

Removed GitHub publishing/verification/security workflows, dependency-update automation, repository audits and their supporting publishing/test scripts. This supersedes earlier automated-release decisions below. Builds and uploads are owner-operated; existing local APK builds, contract sharing, server setup, backup and restore helpers remain. No new automation may be introduced without asking the owner and receiving explicit approval. No recovery copies of the removed automation are retained.

## 1.0.0 — Private sources, single public install hub

The owner selected mugilnimbus/Nimbus_Finance as the only public repository. All three source repositories remain private. Public artifacts are APKs and an image-only server installation bundle, with user instructions in README and SVG architecture diagrams. Personal project references remain private and must never cross the release boundary. Publishing is a deliberate workflow with signing/digest checks and draft approval, not copying source or pushing automatically.

## 1.0.0 — Venusta 1.0.0 initial release

Finance is a private, offline-first Android application. UI reads local state; encrypted persistence and a durable outbox protect offline changes. Financial calculations use deterministic integer-money projections. The assistant exposes read-only validated tools, never database writes or Settings access. Optional synchronization and inference preserve explicit trust boundaries. Entry drafts and keyboard-safe floating controls are part of the 1.0.0 experience.

Public product versions begin at 1.0.0. This repository starts with a clean initial history and contains no pre-release changelog or archived release assets. Keep this log current as product intent and architecture evolve.

Internal Android counters, signed package identities, protocol/library versions and database migrations remain independent compatibility mechanisms; changing a public version must not invalidate existing data or trusted-client access.
