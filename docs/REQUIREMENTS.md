# Requirements

Venusta · 1.0.0 as-built baseline, with the Unreleased changes

| Field | Value |
|---|---|
| Status | Baseline, approved by the owner. As-built: what the system does now, recovered from code, tests and notes |
| Risk tier | 3, high assurance (money, credentials, personal data, an AI that changes stored data) |
| Decisions | [Architecture decision records](adr/README.md) |
| Design | [Architecture model](architecture/index.html): each journey lists the stories it serves |
| Features and metric definitions | [FINANCE_FEATURES.md](FINANCE_FEATURES.md) |

A criterion cites the test that proves it. "No test" means the behavior is in the code (cited) but no automated test covers it. A line that starts with "Planned:" is designed and not built.

## Users

| User type | Needs to do | Needs to see |
|---|---|---|
| Phone user | Record money offline, split costs in groups, ask the assistant, back up the ledger | Exact totals, what is due, what changed and why |
| Group member | Add shared expenses, settle up | Only the groups they joined, and who owes whom |
| Server owner | Set up the server, invite people, run backups and restores, choose the server model | Server health, users, invitations, backups |

## User stories

| ID | Story | Detailed rules | Priority | Release |
|---|---|---|---|---|
| US-001 | As a phone user, I want to record income and expenses without a network, so that no entry is lost | R-05, R-06, R-09, R-29 | Must | 1.0.0 |
| US-002 | As a phone user, I want several accounts, transfers and opening balances, so that each balance matches my bank | R-34, R-35, R-36, R-43 | Must | 1.0.0 |
| US-003 | As a phone user, I want budgets and a monthly cycle that starts on my pay day, so that Spent matches my month | R-47, R-59 | Must | 1.0.0 |
| US-004 | As a phone user, I want to track money I borrowed or lent, so that debt never shows as income | R-44, R-45, R-49, R-50, R-94 | Must | 1.0.0 |
| US-005 | As a phone user, I want reminders for subscriptions and scheduled payments, so that I pay on time | R-51, R-52 | Should | 1.0.0 |
| US-006 | As a phone user, I want to track investments and small businesses apart from my cash, so that returns are correct | R-63 to R-71 | Should | 1.0.0 |
| US-007 | As a phone user, I want reports in cash-flow and economic views with CSV export, so that I can check any period | R-24, R-31, R-32, R-40, R-41 | Must | 1.0.0 |
| US-008 | As a group member, I want to split expenses and settle up in a group, so that friends see only that group | R-08, R-21, R-25, S-03 | Must | 1.0.0 |
| US-009 | As a phone user, I want to read an invoice photo into an entry, so that I type less | R-78 to R-81, R-92, R-93 | Should | 1.0.0 |
| US-010 | As a phone user, I want to ask the assistant about my money, so that I get exact answers in plain words | R-01, R-03, R-97 to R-99, R-102 | Should | 1.0.0 |
| US-011 | As a phone user, I want the assistant to add, change or delete records only after my tap, with Undo, so that a mistake costs nothing | R-02 | Should | Unreleased |
| US-012 | As a phone user, I want an encrypted backup file I can keep on a cloud drive, so that I can restore on a new phone | R-72 | Must | 1.0.0 |
| US-013 | As a phone user, I want an app lock and screenshot blocking, so that others cannot read my finances | R-14 | Should | 1.0.0 |
| US-014 | As a phone user, I want to create an account from an invitation and sign in, so that my phones share one ledger | R-22, R-23, S-01 | Must | 1.0.0 |
| US-015 | As a phone user, I want changes to reach my other phones and group members within a minute, so that everyone sees the same records | R-73, S-02, S-04, S-11 to S-14 | Must | 1.0.0 |
| US-016 | As a server owner, I want a private dashboard for users, invitations and models, so that I never type SQL | R-19, S-08, S-09, R-62 | Must | 1.0.0 |
| US-017 | As a server owner, I want a verified daily backup and a restore drill, so that I know a backup works before I need it | R-16, S-07 | Must | 1.0.0 |
| US-018 | As a server owner, I want to restore the live database from a backup with one command, so that I can recover after a failure | — | Must | Unreleased |
| US-019 | As a phone user, I want to use a model on my own server, so that a small phone can use a larger model | R-04 | Could | 1.0.0 |
| US-020 | As a user, I want to delete my account, with 90 days in Trash first, so that I can change my mind | R-61, S-10 | Must | 1.0.0 |

## Acceptance criteria

| ID | Story | Given | When | Then |
|---|---|---|---|---|
| AC-001.1 | US-001 | Any amount | It is stored | It is a whole number of hundredths and sums never round (`domain/CanonicalFinanceDomainTest.kt`: money parses exactly, money bag conserves exact totals) |
| AC-001.2 | US-001 | An amount with three decimals | The user types it | The field refuses it (`ui/AmountFormatTest.kt`: enteredAmountsRejectMoreThanTwoDecimals) |
| AC-001.3 | US-001 | No network | The user saves an entry | It is saved on the phone and queued for sync (`FinanceRepository.kt` update; no test of the offline case) |
| AC-002.1 | US-002 | Two accounts | Money moves between them | Both balances change and Overall does not (`ReportEngineTest.kt`: accountTransferMovesBalancesWithoutChangingOverallBalance; `TransferActivityTest.kt`) |
| AC-002.2 | US-002 | An opening balance and a credit card | Totals are calculated | Cash and net worth stay separate (`FeatureCorrectionsTest.kt`: openingBalancesAndCreditCardsProduceCashAndNetWorthSeparately) |
| AC-003.1 | US-003 | A cycle that starts on day 25 | Today is the 10th | The cycle began on the 25th of last month (`PaymentScheduleTest.kt`: customMonthlyCycleUsesPreviousMonthBeforeResetDay) |
| AC-004.1 | US-004 | Borrowed cash | It is spent | The debt counts once in Personal (`PaymentScheduleTest.kt`: spendingBorrowedCashCountsTheDebtOnce) |
| AC-004.2 | US-004 | Cash lent to a friend | Totals are calculated | Personal does not change (`PaymentScheduleTest.kt`: lendingCashLeavesPersonalUnchanged) |
| AC-004.3 | US-004 | A loan instalment | It is paid | The full instalment is cash out and only interest is Spent (`PaymentScheduleTest.kt`: fullLoanInstalmentIsCashRequiredWhileOnlyInterestIsSpent) |
| AC-005.1 | US-005 | A paid schedule | Its expense is deleted | The same occurrence is due again (`FeatureCorrectionsTest.kt`: reopeningPaidScheduleReturnsExactOccurrence) |
| AC-005.2 | US-005 | A schedule with paid months | Its start date moves | Paid months stay paid (`ScheduleRebaseTest.kt`: movingTheStartDateKeepsPaidMonthsPaid) |
| AC-006.1 | US-006 | A capital contribution | It is saved | Cash goes down and it is not spending or income (`InvestmentEngineTest.kt`: contributionMovesCashButIsNotSpendingOrIncome) |
| AC-006.2 | US-006 | A capital return below cost | It is saved | The loss shows (`InvestmentEngineTest.kt`: capitalReturnBelowBasisReportsTheLoss) |
| AC-007.1 | US-007 | A filtered report | It is exported | The CSV has exactly the shown lines (`ReportEngineTest.kt`: scopedCsvContainsOnlyDisplayedGroupAndEscapesNotes, categoryFilterAppliesToDisplayedLinesAndCsvSource) |
| AC-007.2 | US-007 | A loan payment | Both views are shown | Cash flow has the full payment and Economic only the interest (`ReportEngineTest.kt`: cashFlowIncludesFullLoanPaymentWhileEconomicReportIncludesOnlyInterest) |
| AC-008.1 | US-008 | A group of three | An expense is split equally | Debts add up and no cent is lost (`FinanceMathTest.kt`: equalSplitProducesExpectedDebts, remainderIsConserved) |
| AC-008.2 | US-008 | A settlement | It is saved | It posts to the chosen account (`PaymentScheduleTest.kt`: settlementPostsToTheChosenOwnedAccount) |
| AC-008.3 | US-008 | A user in two groups | They invite someone to one group | Only that group is shared (`sync/GroupSyncIsolationTest.kt`: invitePreparationSelectsOnlyRequestedGroup) |
| AC-008.4 | US-008 | A change to a group the user is not in | It is pushed | The server refuses it with NOT_GROUP_MEMBER (`Application.kt`, `NOT_GROUP_MEMBER`; no test) |
| AC-009.1 | US-009 | An invoice photo | It is read | Items use existing categories and add up to the total (`InvoiceIntelligenceTest.kt`: invoice items use only existing categories and reconcile to total) |
| AC-009.2 | US-009 | A model reading and an OCR reading | Their totals differ | The card is flagged for review (`InvoiceParserFixesTest.kt`: cross check marks agreeing totals and flags different ones) |
| AC-010.1 | US-010 | A question | The assistant answers | Every amount comes from a Finance tool (`FinanceAssistantTest.kt`: system prompt is compact and delegates all finance facts) |
| AC-010.2 | US-010 | A wrong tool call | The model sends it | The model gets the exact mistake and may retry in the same session (`FinanceAssistantTest.kt`: tool mismatch feedback names the mistake and exact correction) |
| AC-011.1 | US-011 | A request to add, edit or delete | The assistant acts | A card shows the change and nothing is saved (`AssistantAddToolsTest.kt`: severalCardsAreDescribedTogetherAndNotSaved; `FinanceAssistantTest.kt`: assistant offers add, change and read tools but nothing that saves without the user) |
| AC-011.2 | US-011 | A request to change a security setting | The assistant acts | It is refused (`AssistantChangeToolsTest.kt`: securitySettingsAreOutOfReach) |
| AC-011.3 | US-011 | A confirmed edit, delete or add | The user taps Undo | Each record comes back as it was (`LedgerRecordsTest.kt`: anEditADeleteAndAnAddAllComeBack) |
| AC-011.4 | US-011 | A record changed again after the assistant change | The user taps Undo | Undo is skipped and says why (`LedgerRecordsTest.kt`: aRecordChangedAgainSinceIsNeverOverwritten) |
| AC-012.1 | US-012 | A backup password | A backup is saved | The file holds no readable JSON and restores with the password (`BackupCryptoTest.kt`: encryptedBackupRoundTripsWithoutExposingJson) |
| AC-012.2 | US-012 | A backup from before the rename | It is restored | It restores (`BackupCryptoTest.kt`: nimbusBackupsFromBeforeTheRenameStillRestore) |
| AC-013.1 | US-013 | App lock on | The app was in the background longer than the delay | It asks to unlock (`MainActivity.kt:59`; no test) |
| AC-014.1 | US-014 | An enrollment QR | It is scanned | Only an HTTPS server and an invitation are filled in (`EnrollmentLinkTest.kt`: enrollmentQrPrefillsHttpsServerAndInvite, rejectsCleartextOrUnrelatedLinks) |
| AC-014.2 | US-014 | An expired access token | A call is made | The token is renewed once and the call runs again (`TokenRenewalTest.kt`: anExpiredTokenIsRenewedOnceAndTheCallRunsAgain) |
| AC-014.3 | US-014 | Too many sign-in tries | Another try comes | It is refused until the window ends (`server:AbuseLimiterTest.kt`: rejectsRequestsAfterBoundAndResetsAfterWindow) |
| AC-015.1 | US-015 | A change another phone made first | This phone pushes | Its change is rebased and sent again (`data/SyncResolutionTest.kt`: staleVersionIsRebasedAndSentAgain) |
| AC-015.2 | US-015 | One refused change in the queue | Sync runs | It is held aside and the others still sync (`data/SyncResolutionTest.kt`: aRefusedChangeIsHeldAndInnocentChangesStayQueued) |
| AC-015.3 | US-015 | Changes with parents and children | They are pushed | Parents go first and deletes go last (`GroupSyncIsolationTest.kt`: pendingBatchOrdersReferenceParentsBeforeChildrenAndReversesDeletes; `server:ProtocolTest.kt`: syncBatchOrdersReferenceParentsBeforeChildrenAndReversesDeletes) |
| AC-015.4 | US-015 | The app is open | A minute passes | It pulls changes (`FinanceApp.kt` foreground loop; checked on two devices, no automated test) |
| AC-016.1 | US-016 | The owner runs `venusta.py dashboard` | The launch token is used | It works once and the session lasts 30 minutes (`server:ProtocolTest.kt`: ownerLaunchTokenIsSingleUseAndCreatesShortSession) |
| AC-016.2 | US-016 | A phone address that is not private HTTPS | The owner creates an invitation | It is refused (`Dashboard.kt`; no test) |
| AC-017.1 | US-017 | A daily backup | It is made | It is published only after it decrypts and lists (`backup.sh:44`; no test) |
| AC-017.2 | US-017 | The latest backup | `venusta.py restore-drill` runs | It restores into a throwaway database and reports row counts (checked by a real run; no automated test) |
| AC-018.1 | US-018 | A backup file | The owner runs `venusta.py restore --from <file>` and types RESTORE | A safety backup is saved, then the live database is replaced and the API starts (checked by a real run on a test stack; no automated test) |
| AC-018.2 | US-018 | The owner does not type RESTORE | The command runs | Nothing changes (checked by a real run on a test stack; no automated test) |
| AC-019.1 | US-019 | The server model is not loaded | The phone asks | It gets 503 INFERENCE_UNAVAILABLE and the model starts loading (`InferenceRoutes.kt`; no test) |
| AC-019.2 | US-019 | Two users | Each opens a session | Each sees only their own session (`server:InferenceRoutesTest.kt`: retainedSessionIsOwnerIsolatedAndSingleGeneration) |
| AC-020.1 | US-020 | A user deletes their account to Trash | 90 days pass | The account is purged (`server:ProtocolTest.kt`: trashMigrationAddsRetentionColumnsAndHistoricalSetNullReferences; purge timing has no test) |

## Non-functional requirements

| ID | Category | Requirement | Target |
|---|---|---|---|
| NFR-001 | Reliability | A saved entry is never lost because the network or server is down | 0 lost entries; the outbox survives restarts |
| NFR-002 | Security | Passwords and tokens | Argon2id; password 12–128 characters; access token 15 min, refresh 30 days; only token hashes stored |
| NFR-003 | Security | Rate and size limits | Sign-in 20 per 60 s per address and 8 per 300 s per username; sync 180 per 60 s; bodies 24 MB for push, 64 KB otherwise |
| NFR-004 | Data protection | Backups | Server: daily, verified, encrypted, 30 days kept; RPO 24 h; RTO 24 h (`venusta.py restore`). Phone: encrypted file on demand |
| NFR-005 | Performance | Sync delay between phones | Under 60 s while both apps are open |
| NFR-006 | Data protection | Data at rest on the phone | Ledger, outbox, chat and session encrypted with an Android Keystore key; Android auto-backup off |
| NFR-007 | Security | Network exposure | Phones reach the server only through Tailscale HTTPS; no public port; API bound to 127.0.0.1 |
| NFR-008 | Privacy | Assistant context | Only the facts a tool returns go to the model; assistant turns are not stored on the server |
| NFR-009 | Compatibility | Platforms | Android 8.0 or later; server on Linux with Docker Engine (tested), Windows with Docker Desktop (untested) |

## Baseline requirements

| ID | Requirement | Status | Evidence |
|---|---|---|---|
| BASE-01 | Clear error messages with an error code, error ID in logs | Partly: every API error has a code; no error ID | `Protocol.kt` ApiError |
| BASE-02 | Configuration validated at startup | Met | `server:ServerConfigTest.kt` |
| BASE-03 | Timeout on every external call | Met | `SyncApi.kt:68`, `RemoteResponsesAi.kt:280`, `InferenceRoutes.kt:53` |
| BASE-04 | Version and dependency status on `/health` | Met | `GET /health/ready` reports version, revision, schema and the database |
| BASE-05 | Structured logs with a correlation ID | Not met | Plain logback logs; [Issue #17](https://github.com/mugilnimbus/Venusta/issues/17) |
| BASE-06 | Size and rate limits on inputs | Met | NFR-003 |
| BASE-07 | No secrets in code or logs | Partly met: config errors hide values; no secret scan yet | `server:ServerConfigTest.kt`: invalidNumbersFailWithoutPrintingTheirValues |
| BASE-08 | Dependabot alerts enabled | Met | `.github/dependabot.yml` |
| BASE-09 | Troubleshooting table and runbook | Met | README and [SELF_HOSTING.md](SELF_HOSTING.md#troubleshooting) |
| BASE-10 | Metrics, traces and alerts for key journeys | Not met | llama.cpp exposes metrics; the API has none; [Issue #18](https://github.com/mugilnimbus/Venusta/issues/18) |
| BASE-11 | Retries with backoff, idempotency | Met | WorkManager retry; operation IDs make pushes idempotent |

## AI baseline

| ID | Requirement | Status | Evidence |
|---|---|---|---|
| AI-01 | One gateway for model calls | Met | `AssistantTurnRunner.kt` drives both backends |
| AI-02 | Model, prompt version and parameters logged per call | Partly: local telemetry has model and tokens; no prompt version | `FinanceAssistantController.kt` |
| AI-03 | Each run traced | Not met | [Issue #19](https://github.com/mugilnimbus/Venusta/issues/19) |
| AI-04 | Structured output validated against a schema | Met | `FinanceAssistantTest.kt`: parser rejects multiple directives in one model turn |
| AI-05 | Timeouts and a fallback path | Met | 180 s read; manual screens work without the model (R-102) |
| AI-06 | Token budget per request | Met | `AssistantToolsTest.kt`: defaultResultsFitTheDefaultOnDeviceContext |
| AI-07 | Untrusted input treated as data | Met | Tool results are data; invoice text is bounded context (R-81) |
| AI-08 | No stored change without validation and approval | Met | US-011 |
| AI-09 | Sensitive data redacted from traces | Met | No traces leave the phone |
| AI-10 | Golden dataset and component eval | Met | `eval/AssistantEvalTest.kt` with `cases.json` |
| AI-11 | Quality, cost and correction-rate metrics with thresholds | Not met | Eval scores are recorded per run; no threshold; [Issue #20](https://github.com/mugilnimbus/Venusta/issues/20) |

## Rules that protect data

| ID | Rule |
|---|---|
| P-01 | Save an encrypted backup before uninstalling an app that holds the only copy of records |
| P-02 | Keep the app signing key; back it up before changing it |
| P-03 | Test on a throwaway device or account, never on a phone with real records |
| P-04 | Never commit credentials, databases, backups, models, signing material or personal notes |
| P-05 | Never post financial data, invite codes, tokens, keys, backups or unredacted logs in an Issue |
| P-06 | Never delete server volumes (`docker compose down -v`, volume prune), and never delete server data to work around a failure |
| P-07 | Keep the owner dashboard owner-only: no port forwarding, no Tailscale Funnel |
| P-08 | Test restores in a throwaway database (`restore-drill`); replace the live database only with `restore`, after its safety backup |
| P-09 | Keep the backup passphrase apart from the backups |
| P-10 | The admin key never goes to a phone; never share account passwords |

## Exceptions

| ID | Reason |
|---|---|
| — | None. Rows marked "Not met" are open work; each links its GitHub Issue |

## Releases

| Release | Scope | Main risk to prove |
|---|---|---|
| 1.0.0 | US-001 to US-017, US-019, US-020 | Sync never loses or double-counts a change |
| Next | US-011, US-018, release signing (Issue #2) | The assistant never changes data without the user's tap |

## Questions and owner decisions

| ID | Question | Owner decision |
|---|---|---|
| Q-01 | Is risk tier 3 right? | Yes: tier 3 |
| Q-02 | Old notes say posted history is corrected only by linked reversals; the app edits and deletes in place. Keep edit and delete? | Keep edit and delete in place; no reversal entries |
| Q-03 | What recovery time (RTO) is acceptable for the server? | 24 hours (NFR-004) |

## Detailed rules

The rules below are the full as-built behaviour that the stories above group. Each story names its rules.

- **R-01** Provide a natural-language finance assistant on every primary destination except Settings. The owner can choose retained on-device inference, retained private-server inference through the existing authenticated Tailscale service, or Automatic mode. On-device turns use the supported Gemma 4 E2B path; private-server turns use the owner's selected compatible model. All financial facts come from a small deterministic Finance tool set on the phone. The assistant can add, edit or delete ledger records from chat text or an invoice photo; the user confirms each change on a card. The model chooses tools and writes the final natural response; it never calculates authoritative ledger values.
- **R-02** Let the assistant change data only through the normal Finance save and delete paths. Each ledger change waits on a card for the user's tap. Basic settings change at once. Every assistant change has Undo until the chat is cleared. Sign-in, server, sync, backup, app lock and erase settings stay outside the assistant ([ADR 0008](adr/0008-assistant-changes-with-undo.md)).
- **R-03** Treat the assistant as strict layers: User, retained request/session context, minimal system prompt, Gemma 4 E2B, read-tool gateway, deterministic Finance engine, and encrypted database. Send bounded exact results back through those layers for the final natural answer. If Gemma's tool name or arguments do not match the contract, explain the exact mistake and correction to Gemma inside the same retained session so it can retry; do not surface the internal failed call as the user's answer.
- **R-04** Keep displayed assistant conversations and lifetime telemetry encrypted locally. When private-server inference is selected, disclose that bounded user turns and Finance tool results travel through the owner's authenticated Venusta API to an isolated model container; do not persist them in PostgreSQL or sync them to other users. Maintain personal/group/business authorization boundaries in the phone tool layer and never report remote sync completion before it is confirmed.

- **R-05** Track expenses, income, balances, and budgets across daily, monthly, and yearly periods.
- **R-06** Work without an internet connection and never lose a locally completed entry because connectivity is unavailable.
- **R-07** Keep personal finances private. A friend can only see information explicitly placed in a shared group.
- **R-08** Support friend groups, equal expense splits, debt calculation, settlements, and a shareable group summary.
- **R-09** Store monetary values as integer minor units to avoid floating-point rounding errors.
- **R-10** Let each phone independently choose a base theme—System default, Light, or Dark—and a highlight colour without changing shared financial data. System default follows the phone, while explicit Light or Dark stays fixed. Venus is the default glow colour. The glow colour must consistently control every primary highlight, balance gradient/glow, glass navigation treatment, report accent, group marker, and app-generated QR foreground with readable contrast on either base.
- **R-11** Use the Venus image from NASA's Magellan mission as the launcher icon ([ADR 0009](adr/0009-venusta-name-and-glass-design.md)).
- **R-12** Make destructive actions explicit and reversible where practical.
- **R-13** Do not embed backend administrator credentials or signing secrets in the repository or APK.
- **R-14** Let the owner enable biometric/device-credential lock, choose a short relock delay, hide the task preview, and block screenshots/screen sharing. Clear only allowlisted expired generated caches; never use a broad storage deletion.
- **R-15** Require private HTTPS in production, rate-limit sensitive API actions, expose no database port, run least-privilege resource-bounded containers, and identify the running server version/revision/build/schema without returning financial data.
- **R-16** Treat a backup as successful only after dump validation, authenticated encryption, decrypt/list verification, checksum publication, and a clean isolated restore drill. Keep an encrypted copy outside the repository and keep its passphrase separately.
- **R-17** Keep dependency checksums, locks and local tests. CI runs the same checks when the owner starts it, and Dependabot raises dependency updates. Do not add publishing tooling or new credential requirements without explicit approval.
- **R-18** Keep the GitHub repository reproducible and safe to clone: commit source, public configuration templates, migrations, tests, and documentation; exclude machine credentials, live database state, encrypted backups, local SDK/JDK downloads, APKs, signing material, build output, and generated analysis.
- **R-19** Provide a private, protected Admin Dashboard that lets the server owner see status, create one-use registration invitations, and generate phone-enrollment QR codes without exposing passwords or administrator credentials.
- **R-20** Use the same Venusta icon in the Android launcher, Admin Dashboard header, and dashboard browser tab so the private app and server are immediately recognizable as one product.
- **R-21** Keep group membership strictly group-specific: inviting or joining one group must never synchronize unrelated groups.
- **R-22** Use a unique username as the sign-in identity and a separate editable Name as the display identity, with availability checks before account creation.
- **R-23** Provide an in-app QR camera for both account enrollment and one-group invitations, routing the user directly to the appropriate next step.
- **R-24** Show understandable visual reports, including income/spending history and category spending proportions.
- **R-25** Treat Home overall balance as money actually received minus money actually paid, including full shared-group payments/receipts and settlements. Never add group receivables or payables into that cash total a second time; show the separate signed group position as **owed to you** or **you owe**.
- **R-26** Show personal transactions, shared expenses, and settlements in one Activity timeline, while preserving their origin and deletion rules.
- **R-27** Support two distinct grouping concepts: member-authorized shared groups and private named expense sets for a trip, project, event, or other personal collection.
- **R-28** Deleting a private expense set must clearly offer either deleting the set and every contained transaction or keeping the transactions as ordinary personal entries. The default destructive action removes the contained entries from Activity, reports, budgets, and balances as one local/synchronized operation.
- **R-29** Let users edit personal expenses/income and shared-group expenses/income after entry, with the same synchronized entity ID.
- **R-30** Allow up to three image/file attachments of at most 5 MB each on a personal or shared entry; attachments must remain available offline, in backup, and to only the same authorized synchronization scope as the entry.
- **R-31** Provide reports for any past month, past year, or custom date interval, filterable by all finances, personal entries, one shared group, or one private expense set. Export exactly the filtered report as CSV.
- **R-32** Keep summary surfaces compact and request-driven: Overall, current-cycle and report metrics open plain-language calculation dialogs when tapped; Home and Reports category donuts open the same expandable category-to-transaction drill-down; report category, date and scope filters must feed the same lines used by charts, entries and CSV.
- **R-33** Display economic outflows, liabilities, deductions and negative balances with a minus sign consistently. Preserve positive magnitudes only where a field is explicitly an unsigned input or limit. Expanded Activity details show the exact recorded transaction time when available and say when a legacy record has no time.
- **R-34** Model account-to-account transfers explicitly. A bank withdrawal moves value from Bank to Cash and a cash deposit moves value from Cash to Bank without creating artificial spending, income, or a change in overall balance.
- **R-35** Let each user maintain multiple independently named bank accounts and other financial accounts. Account identity must use a stable owner-only ID so renaming an account never breaks historical entries; archiving hides it from new-entry forms without deleting its history or balance.
- **R-36** Let an existing account start from a dated opening balance without replaying older activity. Distinguish liquid/non-liquid assets from liability accounts such as credit cards: only liquid assets enter Overall, while opening assets/liabilities and later economic activity feed Personal without calling card purchases cash payments.
- **R-37** Replace Home recent activity with an all-time category donut covering personal spending, expense sets, and the user's share of shared expenses.
- **R-38** Define Home **Spent** as the user's economic cost: personal expenses plus the user's allocated share of shared expenses and loan interest. Keep that separate from cash paid so a pending group reimbursement does not hide the user's real spending.
- **R-39** Show **Account out** separately as gross debits from owned asset accounts. It may exceed Spent because it includes transfers, the reimbursable part of shared payments, loan principal, lending, and investment contributions; never force these two valid measures to match.
- **R-40** Give historical Reports an explicit **Cash flow** view alongside **Economic**. Cash flow must show actual external money into/out of liquid accounts and include the full principal-plus-interest loan repayment when it really moved. Economic keeps principal neutral and counts interest as the borrowing cost. Never rewrite net worth or Spent merely to make them equal cash flow.
- **R-41** Show a separate current-cycle cash requirement that answers how much usable money is needed: external cash paid so far, every confirmed outgoing loan/schedule occurrence still due through cycle end, unsettled group payables, expected total outgo, and Overall remaining after unpaid commitments. Full principal plus interest belongs in cash requirement while only interest belongs in Spent. Exclude asset-to-asset transfers, incoming repayments, and already completed occurrences; moving a payment from due to paid must never count it twice.
- **R-42** Keep This cycle visually parallel to Overall: one primary headline total followed by a compact equal-height 2×2 grid of secondary metrics. Purple belongs inside the metric boxes while the enclosing cycle surface remains outlined, preserving hierarchy without making the section oversized.
- **R-43** Show the complete available-cash total immediately by the user's own active accounts below the Home balance, while retaining an archived account when its historical balance is not zero.
- **R-44** Track money borrowed and lent without treating principal as income or expense. Support one-time, custom, stable-monthly, and EMI repayment plans; track outstanding principal, liabilities, receivables, repayment principal, and interest. Also support financed vehicles, property, education, and product EMI purchases with an initial/down payment: financed principal becomes debt but must never appear as borrowed cash. Only interest and an explicitly recorded down payment change expense reports.
- **R-45** Keep every saved loan-payment component internally balanced in minor units. The payment total is authoritative; principal plus interest must equal it exactly, and legacy one-cent component differences must be repaired deterministically instead of leaking raw cents into the UI.
- **R-46** Define Home **Overall balance** as liquid cash currently available to use. Define **Personal** as lifetime earned income minus the user's economic spending share, plus lending receivables and minus borrowing principal/accrued interest; borrowed cash must remain in Overall without becoming earned Personal value. Define **Owed to you** as receivables only, never netted against separate amounts the user owes.
- **R-47** Let each user choose a monthly-cycle start day from 1–31. Home Spent and budget consumption cover the current cycle only through today and reset by moving into the next cycle without deleting history. Home Income remains the all-time total of every earned-income form.
- **R-48** Provide a full date picker for personal/shared entries, transfers, loans and loan repayments instead of limiting input to Today or Yesterday.
- **R-49** For historical monthly/EMI loans, let the user confirm how many instalments were already paid; create those confirmed dated repayments with calculated principal/interest splits so current principal and accrued interest are derived correctly. Never assume an unconfirmed scheduled payment was paid.
- **R-50** Treat an old loan's remaining liability and its present-day cash as independent facts. Default old borrowing to debt-only, optionally add only the borrowed cash still available today, and reconstruct the full disbursement/repayment cash history only when the user explicitly chooses it. Accept an optional current lender balance as the authoritative reconciliation baseline.
- **R-51** Show overdue and upcoming loan/subscription payments immediately below the Home balance. Support one-day or three-day reminders and warn when tomorrow's outgoing payments exceed current Overall balance.
- **R-52** Support owner-only subscriptions and scheduled payments with monthly, quarterly, yearly, daily/weekly/monthly/yearly custom intervals. A schedule is only a reminder until the user confirms payment, at which point it creates one normal dated expense. Mark-paid must offer Undo, and deleting that linked Activity transaction must reopen the exact due occurrence in Upcoming Payments.
- **R-53** Let every Activity record first open a user-facing explanation that says what happened, what changed on Home, and where it appears before exposing exact calculations. Explicitly label the headline as Cash change, Amount moved, or Your share; explain Overall and Personal in everyday language; and show report-cycle, group-share, loan principal/interest, and remaining-balance details only in their relevant context. Expose Edit and Delete from that layer for personal/expense-set entries, shared entries, transfers, settlements, loans, and loan repayments.
- **R-54** Keep the vertical gap between every section title/description and its content card consistent, especially Upcoming Payments directly below the Home balance.
- **R-55** Keep every main destination and Add flow clean and predictable through shared page/detail headers, descriptive icon-led sections, consistent cards and action rows, accessible touch targets, compact rounded navigation, and fixed labelled save actions.
- **R-56** Protect entry subforms against accidental outside-tap, Back, and swipe dismissal. Explicit Close keeps a separate unfinished draft for each form/record/group or expense set during the current app session. Provide a confirmed Clear all action at the top of new forms and Reset to saved values for edits. Saving discards only the submitted draft. Drafts are UI-only, never ledger entries or synchronized data; process termination, sign-out/account changes, and replacing local data clear them.
- **R-57** Keep phone layouts usable: filters and category choices scroll horizontally without wrapping, action buttons remain labelled and visible above the keyboard/system bar, and group creation controls retain a practical touch target.
- **R-58** Treat Android Back consistently: from any primary destination other than Home, return to Home; from Home, allow the system to close the app.
- **R-59** Let the user add, rename, edit, and remove monthly budget categories; custom budget categories must also be available when recording an expense.
- **R-60** Use a legible dark branded glow for the primary balance and a genuinely floating, translucent glass dock. Main-page content must scroll visibly behind the dock rather than stop at a reserved bottom-bar region. The dock must use a thin accent rim and accent-coloured glow instead of a black elevation border; Purple, Emerald, Ocean, and Sunset must each provide the same visual treatment over System, Light, and Dark bases. Icon and label stacks must retain enough vertical room at supported phone display/font scales so destination text is never clipped.
- **R-61** Let users remove their own cloud account either through a recoverable 90-day Trash period or immediate permanent deletion. Require password and exact username confirmation, revoke all sessions, and erase local app data only after server confirmation.
- **R-62** Let the administrator restore Trash accounts or permanently delete an account. Permanent deletion must erase personal data while anonymizing any joint group history that remaining members need for correct balances.
- **R-63** Let a user track both passive investments and actively operated startups/small businesses as private owner-only workspaces.
- **R-64** Keep personal cash and company cash as separate ledgers. A capital contribution reduces the selected personal account and creates investment cost basis; it is never ordinary spending. Company revenue, expenses, assets, and borrowing never enter personal Overall or Income automatically.
- **R-65** Support independently named business bank, cash, wallet, and other accounts; capital contributions, operating income/expenses, dividends, owner salary, capital returns, investment sales/fees, asset purchases/sales, business loans/payments, and internal business transfers.
- **R-66** Track remaining cost basis, current stake value, realised and unrealised return, dividends/salary received, ROI, MOIC, company cash, operating profit, fixed assets, and business liabilities. A manual valuation always means the value of the user's stake, not the full company.
- **R-67** Calculate investment return from all paid-in capital and investment fees: total return is current value plus capital distributions/sale proceeds/dividends minus paid-in capital; ROI divides by paid-in capital and MOIC divides value plus distributions by paid-in capital. Owner salary is compensation shown separately, never an investment distribution. Adjust an older valuation when a later partial/full disposal removes cost basis.
- **R-68** Let a startup ledger explicitly state whether its operating amounts are whole-company values or already the owner's share so ownership is never applied twice.
- **R-69** Provide investment-specific custom-period P&L, cash-flow, expense-category detail, complete ledger, attachments, valuation history, and exact CSV export. Investment entries must appear in Activity with user-facing cash/basis/value explanations and edit/delete controls.
- **R-70** Include only personal-boundary results in personal reports: dividends and owner salary are income; only sale gains/losses are report impact; fees are investment expenses; returned capital and contributions remain report-neutral. Unrealised valuations affect Personal net worth but never cash, Income, or Spent.
- **R-71** Deleting an investment must atomically remove its accounts, entries, valuations, attachments, reports, Activity rows, balance effects, and synchronized server copies.
- **R-72** Encrypt the local Room payload with an Android-Keystore key, remove migrated plaintext preferences, block automatic Android backup of ledger/session material, and lock rather than reset an unreadable database. Portable backups must be password-encrypted files and must never place the full ledger on the clipboard.
- **R-73** Send the last observed server version on edits, coalesce repeated offline edits to one entity, apply each pushed batch atomically, validate parent/account/member references, cap request bodies, and page bootstrap downloads. Group entries and settlements must carry stable user IDs alongside offline display-name caches.
- **R-74** Navigate with one glass dock. Its left button lists the sections Home, Activity, Reports, Invest and Groups; a swipe on the dock changes section; a swipe up opens the assistant. Settings opens from the top-right action on Home and hides the dock.
- **R-75** Keep Settings calm and navigable: open on a concise category index, show only one focused internal section at a time, return to the index with Back, and place all AI assistant, invoice-intelligence, and Nimbus AI controls under Advanced options.
- **R-76** Give every Settings index section an explicit header-to-card gap and a larger section-to-section gap so descriptions never visually collide with their cards.
- **R-77** Let each user simplify Home without deleting data by independently hiding upcoming payments, investments, available accounts, cards/liabilities, loans, subscriptions/schedules, current-cycle budgets, and the category chart. The Overall/Personal/Owed/Income/Spent summary always remains visible.
- **R-78** Scan invoice photographs entirely on the phone. Bundled OCR and deterministic parsing must remain usable without a network, cloud account, home server, or optional language model.
- **R-79** Make invoice categorisation existing-first and user-controlled: supply the optional local model with current built-in, custom-budget, previously used expense and standard income categories. It may propose one new category only when none reasonably fits; never create it until the user explicitly accepts it. Show confidence/reason, require exact total reconciliation, and review the document type before saving.
- **R-80** Save a reviewed invoice atomically as one owner-only parent transaction with item allocations whose integer-minor-unit sum exactly equals the parent. The parent alone changes its account and appears once in Activity; item allocations drive category reports/budgets and appear in the detail calculation without changing money again. Apply the same optional itemization to manual transactions.
- **R-81** Accept invoice images and PDFs, plus an optional user note sent only as bounded local-AI context. Review merchant, transaction date, optional time, payment method, suggested record type, account, total, items, categories, and any new-category proposal. Loans, subscriptions, and transfers must use their dedicated accounting setup rather than being silently posted as an ordinary expense.
- **R-82** Keep LLM libraries and model files out of the Finance APK. Nimbus AI is a complete private on-device AI app with chat, selectable text/vision/audio models up to 4 GB, durable downloads, runtime controls and transparent monitoring, while retaining a protected reusable Android IPC endpoint.
- **R-83** Keep prompt ownership explicit: Nimbus AI has no global endpoint prompt. Nimbus AI Chat and every external inference session own separate immutable system prompts and retained message histories. Finance owns its bounded invoice/assistant prompts, data and tool schemas; the user's Nimbus AI Chat persona must never alter them.
- **R-84** Render common structured model output as readable native chat content, including responsive tables and ordinary mathematical symbols, instead of exposing Markdown pipes, formatting markers or raw LaTeX delimiters.
- **R-85** Give the owner complete, resettable control over every supported Nimbus AI loading/inference/orchestration setting, while stating that native decoding concurrency is safely fixed at one. Give Finance its own editable assistant prompt, style and bounded session profile. Phone users see only token/context telemetry; server model, engine and hardware controls belong to the owner dashboard.
- **R-86** Present Finance chat as a keyboard-safe full-screen destination, not an unstable bottom sheet. Use the complete unified Activity projection for entry queries and a dedicated deterministic current-cycle affordability tool; never surface an internal `done` acknowledgement as an answer.
- **R-87** Keep Nimbus AI chat stable under long streamed responses: never expose model-specific reasoning tags as the ordinary answer, bound and throttle live output, make Stop final, keep the composer usable above the keyboard, and clearly explain media availability for the active model. Present one compact glass composer with a single `+` attachment menu whose image/audio actions are derived from the active model's declared capabilities.
- **R-88** Present the Finance assistant composer as a floating translucent control with a thin accent gradient and colour-theme glow, without a generic black shadow.
- **R-89** Give every Nimbus AI scrolling destination globally unique stable item identities so an installed catalog model can also appear safely in the download library without crashing when scrolled into view.
- **R-90** Avoid device-vendor native crashes in normal chat: Auto must keep text-only models on CPU, reserve automatic GPU preference for multimodal models, and derive monitoring from app-side timing/character counts rather than experimental JNI benchmark calls.
- **R-91** Apply keyboard movement exactly once. The activity owns `adjustResize`; Compose must not add a second full IME inset that collapses Chat on shorter phones.
- **R-92** Keep OCR, finance categories, response validation, review, and saving inside Finance. The runtime receives no ledger access and returns advice only; OCR and deterministic category matching must continue when it is missing, stopped, incompatible, or out of memory.
- **R-93** Never leave invoice scanning as an unexplained spinner. Show preparation, OCR or vision inference, parsing, existing-category matching, total validation, fallback, and review-ready stages. Let the user choose enhanced local OCR or one-image local vision inference in Settings.
- **R-94** Support loan setup when APR is unknown by deriving the nominal annual rate from principal, contractual monthly payment, and term. Also allow a changing-rate loan to store the lender's current rate as an explicitly provisional estimate.
- **R-95** Planned: evolve long-term storage from aggregate JSON to normalized relational current-state tables backed by a balanced double-entry journal. Preserve stable UUIDs, integer minor units, local-first offline writes, deterministic financial meanings, idempotent sync, ordered changes, tombstones, and recoverable encrypted migration.
- **R-96** Planned: store attachment metadata relationally and attachment bytes as encrypted files/objects with inherited authorization. Do not continue copying base64 attachment bodies through finance snapshots and change history as the permanent design.
- **R-97** Let an embedded assistant answer across Home, Activity, Reports, Invest, and Groups, but never Settings. The assistant receives typed read tools and change tools whose results wait for the user's tap; it never receives raw SQL, unrestricted repository access, credentials, attachments, or server-administration capabilities.
- **R-98** Route every assistant utterance through the selected local model for intent understanding, conversational context, clarification, and typed tool selection. Do not maintain a keyword/rule-based intent matcher or a second no-model path that guesses natural-language actions.
- **R-99** Keep model context bounded and structured: fixed tool/policy instructions, current date/timezone/currency and authenticated scope, selected UI context, recent visible conversation plus a summary, compact stable-ID entity references, pending confirmation, and only the minimum returned financial facts. Never send the full ledger merely to answer a narrow question.
- **R-100** Keep UI/domain mutations idempotent through durable command IDs. Planned: action receipts. Posted entries are corrected by edit or delete in place, with Undo for assistant changes; linked reversal entries are not planned (Q-02).
- **R-101** Keep assistant conversations encrypted and local-only by default, separate from financial truth and independently clearable. Never persist hidden model reasoning, and send only the minimum structured financial result needed to phrase an answer.
- **R-102** When the local model/runtime is unavailable, show that the assistant is unavailable and hand off to the relevant normal app screen. Manual Finance workflows and deterministic calculations continue offline, but the assistant must not pretend to understand the request through fallback intent matching.
- **R-103** Keep Nimbus AI reusable outside Finance through one application-neutral protocol: explicit caller-owned sessions, ordered streaming events, retained native conversation across user/tool turns, per-caller isolation, and explicit close. Do not add Finance task enums or application tool execution to Nimbus AI.

### Release boundary

Venusta 1.0.0 includes offline-first finance with optional private multi-phone synchronization.

### Synchronized release

The optional self-hosted backend runs in Docker containers. Each installed app continues to work normally while the computer, private network, Docker, or API is unavailable. A phone writes to its own Room database first and synchronizes authorized changes later.

The synchronized release must provide:

- **S-01** invite-only user accounts with stable server-issued user IDs and independently revocable phone sessions;
- **S-02** owner-only synchronization of the user's financial-account catalogue, categories, transactions, and budgets;
- **S-03** member-only synchronization of shared groups, expenses, exact splits, and settlements;
- **S-04** a durable on-phone outbox, idempotent upload, ordered download cursor, deletion tombstones, and visible conflict handling;
- **S-05** a Kotlin API and PostgreSQL database managed by Docker Compose;
- **S-06** encrypted private phone-to-server transport through the included Tailscale Docker sidecar;
- **S-07** recoverable database backups stored outside the database container.
- **S-08** a responsive Admin Dashboard for simple setup, account enrollment, user overview, and QR-based phone connection.
- **S-09** safe account disable/restore controls that revoke sessions without erasing shared financial history.
- **S-10** explicit disabled, Trash, restored, and permanently-deleted account states, with an automatic hourly/startup purge of Trash after 90 days.
- **S-11** owner-only sync for private expense sets, financial accounts, and account transfers, plus member-only sync for shared income and entry attachments.
- **S-12** owner-only sync for loans and loan repayments; loan data never enters a shared group unless the user separately records an appropriate shared transaction.
- **S-13** owner-only sync for scheduled payments and each user's monthly-cycle start day.
- **S-14** owner-only sync for investments, business accounts, investment ledger entries/attachments, and valuations. Business records must never be visible to group members unless separately recorded as a shared-group entry.

The backend and Android sync client are implemented. Private remote access requires the owner to authorize the included Tailscale container and grant each phone private-network access. Deployment and account setup are maintained in the [self-hosting guide](SELF_HOSTING.md); technical design is maintained in [ARCHITECTURE.md](ARCHITECTURE.md).

This source repository is public. GitHub stores reproducible source, not live server state. Credentials, Docker volumes, backups and signing keys remain private. Planned: tested APKs and checksums as GitHub Release files (Issue #8).

Public version numbers and internal compatibility identifiers are maintained separately.

Finance and Nimbus AI source are public. Until a release is published, users build the APKs from source (README); they use the `server/` folder of Venusta for optional server setup. No Venusta image registry, image-only bundle or publishing token is required. Optional on-device Nimbus AI requires no server or Tailscale. Personal documents stay local; public architecture/setup/security belongs in README with an SVG diagram.
