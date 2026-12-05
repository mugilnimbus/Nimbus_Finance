# Implemented architecture diagrams

Status: **Android 1.0.0 / AI Runtime 1.0.0 / server 1.0.0**

## Entry drafts and protected forms

```mermaid
flowchart LR
  Open[Open entry form] --> Store[ViewModel EntryDraftStore]
  Store --> Form[ProtectedEntrySheet and shared editor chrome]
  Form -->|Explicit Close| Keep[Keep session draft]
  Keep --> Open
  Form -->|Confirmed Clear or Reset| Reset[Discard current draft only]
  Reset --> Open
  Form -->|Save| Validate[Existing validated domain command]
  Validate -->|Success| Clear[Clear submitted draft]
  Validate -->|Failure| Form
```

Drafts are not ledger rows or synchronized data. Account changes, local-data replacement and process termination clear them. Outside taps, Back and downward sheet drags do not dismiss entry subforms.
Format: **Mermaid in Markdown**

## 1. System context

```mermaid
flowchart LR
    Owner["Owner phone\nVenusta app"]
    Friend["Friend phone\nVenusta app"]
    Tailnet["Private Tailscale network\nHTTPS"]
    Host["This Windows computer\nDocker Desktop"]
    Backup[("Encrypted host backups")]

    Owner <-->|"Personal + shared sync"| Tailnet
    Friend <-->|"Own personal + authorized groups"| Tailnet
    Tailnet <-->|"API only"| Host
    Host --> Backup
```

## 2. Deployed containers and boundaries

```mermaid
flowchart LR
    Phone["Android phone\nTailscale app"]

    subgraph Compose["Docker Compose on this computer"]
        TS["tailscale\noptional profile\nHTTPS proxy"]
        API["finance-api\nKtor · non-root\nread-only filesystem"]
        DB[("finance-db\nPostgreSQL 17")]
        Backup["finance-backup\npg_dump + encryption"]
        Volume[("Named DB volume")]
        Files[("data/backups")]

        TS -->|"finance-edge"| API
        API -->|"finance-internal"| DB
        Backup -->|"finance-internal"| DB
        DB --- Volume
        Backup --> Files
    end

    Loopback["127.0.0.1:8080\nhost-only diagnostics"] --> API
    Phone -->|"private HTTPS"| TS
    Blocked["Never exposed:\nPostgreSQL · Docker socket · backups"]
    DB -.-> Blocked
```

## 3. Android component architecture

```mermaid
flowchart TB
    UI["Jetpack Compose screens"] -->|"user intent"| VM["FinanceViewModel"]
    VM --> Repo["FinanceRepository"]
    Repo -->|"one SQLite transaction"| Room[("Room app_snapshot\nAES-GCM FinanceState + LocalSyncState")]
    Room -->|"StateFlow"| UI
    Repo --> Scheduler["Unique WorkManager job"]
    Scheduler --> Sync["SyncManager\npush then pull"]
    Keys["Android Keystore\nAES-GCM ledger + session keys"] --> Repo
    Keys --> Sync
    Portable["Password-encrypted\n.venustabackup recovery"] --> Repo
    Sync --> Client["Versioned JSON API client"]
    Sync -->|"ordered remote merge + cursor"| Repo
```

## 4. Offline write and recovery

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant UI as Android UI
    participant Repo as Local repository
    participant Room as Room database
    participant Worker as Sync worker
    participant API as Home API

    User->>UI: Add shared expense
    UI->>Repo: Validated command
    Repo->>Room: Replace finance state + append operation atomically
    Room-->>UI: Publish updated local state
    Repo->>Worker: Enqueue connected-network work
    Worker-xAPI: Computer is off
    Worker-->>UI: Keep durable pending operation; show Offline
    Note over User,Room: All local features continue normally
    Worker->>API: Retry UUID operation + last baseVersion
    API-->>Worker: Atomic batch: Accepted, Duplicate, Conflict or Rejected
    Worker->>API: Pull after committed server cursor
    API-->>Worker: Paged authorized ordered changes + versions
    Worker->>Room: Merge changes + cursor + versions atomically
    Room-->>UI: Show Up to date
```

## 5. Registration and session refresh

```mermaid
sequenceDiagram
    autonumber
    actor Admin
    participant API
    participant DB as PostgreSQL
    actor Friend
    participant App as Android app
    participant KS as Android Keystore

    Admin->>API: Create registration invite with X-Admin-Key
    API->>DB: Store only code hash + expiry
    API-->>Admin: One-time raw code
    Admin-->>Friend: Share code privately
    Friend->>App: Code + username + display name + password
    App->>API: Register over HTTPS
    API->>DB: Consume invite + store Argon2id hash + session hashes
    API-->>App: Access token + rotating refresh token
    App->>KS: Encrypt session with device-held AES key
    App->>API: Push local data, then pull authorized data
    API-->>App: 401 when access token expires
    App->>API: Exchange refresh token once
    API->>DB: Rotate both stored token hashes
    API-->>App: Replacement token pair
```

## 6. Two-friend expense sharing

```mermaid
sequenceDiagram
    autonumber
    actor Alice
    participant AppA as Alice phone
    participant API
    participant DB as PostgreSQL
    participant AppB as Bob phone
    actor Bob

    Alice->>AppA: Create group
    AppA->>API: Push GROUP operation
    API->>DB: Create group + Alice ADMIN membership
    Alice->>AppA: Create group invite
    AppA->>API: Request one-use invite
    API-->>AppA: Invite code
    Alice-->>Bob: Share code privately
    Bob->>AppB: Join with code
    AppB->>API: Accept invite
    API->>DB: Add Bob MEMBER + append membership change
    Bob->>AppB: Add dinner expense while offline
    AppB-->>Bob: Balance updates locally
    AppB->>API: Later push GROUP_EXPENSE
    API->>DB: Check active membership + append change
    AppA->>API: Pull after cursor
    API-->>AppA: Dinner expense
    AppA-->>Alice: Updated shared balance
```

## 7. Authorization decision

```mermaid
flowchart TD
    Request["Authenticated sync operation"] --> Scope{"Scope type?"}
    Scope -->|"PERSONAL"| Owner["Replace SELF with authenticated user UUID"]
    Owner --> Apply["Validate + idempotency check + transact entity and change log"]
    Scope -->|"GROUP"| Member{"Active member?"}
    Member -->|"No"| Reject["REJECTED: NOT_GROUP_MEMBER"]
    Member -->|"Yes"| Admin{"Invitation request?"}
    Admin -->|"Yes, not admin"| Forbidden["403 Forbidden"]
    Admin -->|"No or admin"| Apply
```

## 8. Admin Dashboard and QR phone enrollment

```mermaid
sequenceDiagram
    autonumber
    actor Owner
    participant Helper as venusta.py dashboard
    participant API as Ktor API
    participant Browser as Admin Dashboard
    actor Friend
    participant App as Venusta Android app

    Owner->>Helper: Open Admin Dashboard
    Helper->>API: Admin key over host loopback
    API-->>Helper: One-use 60-second launch token
    Helper->>Browser: Open local dashboard with token fragment
    Browser->>API: Redeem launch token
    API-->>Browser: 30-minute HttpOnly owner cookie
    Owner->>Browser: Create one-use registration invitation
    Browser->>API: Authenticated invitation request
    API-->>Browser: Invitation + expiry
    Browser->>Browser: Render local SVG enrollment QR
    Friend->>App: Open built-in QR scanner
    App->>App: CameraX + ML Kit decode venusta://connect
    App->>App: Validate and prefill account screen
    Friend->>App: Choose username, display name, and password
    App->>API: Register and synchronize
```

The QR contains no password, authentication session, or administrator credential.

## 9. Venusta QR routing

```mermaid
flowchart TD
    Scan["Built-in Venusta QR scanner"] --> Validate{"Valid Venusta link and HTTPS server?"}
    Validate -->|"No"| Reject["Explain that the QR is not a Venusta invitation"]
    Validate -->|"venusta://connect"| Account{"Registration invite included?"}
    Account -->|"Yes"| Create["Create account with server and invite prefilled"]
    Account -->|"No"| SignIn["Sign in with server prefilled"]
    Validate -->|"venusta://join-group"| Session{"Signed in to same server?"}
    Session -->|"Yes"| Join["Prompt to join exactly that group"]
    Session -->|"No"| SignInFirst["Sign in, then continue the pending group join"]
```

## 10. Group-scoped invitation boundary

```mermaid
sequenceDiagram
    autonumber
    actor Owner
    participant App
    participant Outbox as Room outbox
    participant API
    participant Friend

    Owner->>App: Open Group A and tap Invite
    App->>Outbox: Select pending where scope is GROUP / Group A
    Note over Outbox: Personal, Group B, and Group C remain queued
    App->>API: Push only Group A pending operations
    App->>API: Create one-use Group A invitation
    API-->>App: Group A code and expiry
    App-->>Owner: Render Group A QR
    Owner-->>Friend: Show or send QR
    Friend->>App: Scan and accept Group A
    API-->>Friend: Bootstrap only authorized groups
```

## 11. Unified identity

```mermaid
flowchart LR
    UUID["Server UUID\ninternal ownership key"] --> Membership["Group membership and authorization"]
    Username["Unique username\nsign-in handle"] --> Account["Availability check and login"]
    Name["Name\neditable display label"] --> UI["Profile, group member list, expense labels"]
    Account --> UUID
    UUID --> UI
```

## 12. Cash balance, spending, debt position, and unified activity

```mermaid
flowchart LR
    Personal["Personal transactions"] --> Ledger["Income - expenses\npersonal cash"]
    GroupCash["Group entries paid/received by user\nplus settlements"] --> Overall["Overall available balance"]
    Accounts["User-owned financial accounts\nstable IDs, editable names"] --> Ledger
    LoanCash["Cash-loan proceeds, financed down payment,\nand cash-affecting repayments"] --> Overall
    Ledger --> Overall
    Groups["Every joined group"] --> Position["Receivables and payables\nderived separately"]
    Loans["Outstanding private loans"] --> LoanPosition["Principal plus accrued interest"]
    Personal --> Spent["Your spending\npersonal + shared share + interest + down payment"]
    GroupExpenses["Shared expenses and income"] --> Spent
    Loans --> Spent
    Personal --> Activity["Unified Activity timeline"]
    GroupExpenses --> Activity
    Settlements["Group settlements"] --> Activity
    Transfers["Account transfers"] --> Activity
    Loans --> Activity
```

The Home card never adds receivables into `Overall`: paying 15.00 from an 85.00 balance produces 70.00 available, while an equal two-person split separately shows 7.50 owed to the payer. With 50.00 of personal spending, a separate 30.00 equal two-person shared payment contributes 15.00 to **Spent**, producing 65.00. Borrowing 500.00 cash adds 500.00 to Overall while Personal shows the liability; financing a 4,000.00 product creates debt but adds no cash, and only its actual down payment leaves the selected account.

## 13. Expense sets, scoped reports, attachments, and CSV

```mermaid
flowchart LR
    Add["Unified Add menu"] --> Personal["Personal transaction"]
    Add --> Shared["Shared expense or income"]
    Add --> Set["Private expense-set entry"]
    Add --> Transfer["Named account transfer"]
    Add --> Loan["Cash loan / financed purchase\none-time, custom, monthly, EMI"]
    Personal --> Attachment["0-3 inline attachments\nmax 5 MB each"]
    Shared --> Attachment
    Personal --> Report["Report engine"]
    Shared --> Report
    Set --> Report
    Transfer --> Report
    Loan --> Report
    Filter["Month / Year / Custom dates\nAll / Personal / Group / Set"] --> Report
    Report --> Charts["Income-spending bars\ncategory donut\nentry detail"]
    Report --> CSV["Exact filtered CSV\ncash + income/expense impacts"]
```

## 14. Account deletion lifecycle

```mermaid
stateDiagram-v2
    [*] --> ACTIVE: Account registered
    ACTIVE --> DISABLED: Admin disables
    DISABLED --> ACTIVE: Admin restores
    ACTIVE --> TRASHED: User chooses Trash\nusername + password
    TRASHED --> ACTIVE: Admin restores within 90 days
    ACTIVE --> PURGED: User deletes immediately\nor admin permanently deletes
    DISABLED --> PURGED: Admin permanently deletes
    TRASHED --> PURGED: Admin deletes now\nor 90-day purge expires
    PURGED --> [*]
```

```mermaid
flowchart TD
    Delete["Permanent deletion"] --> Personal["Delete identity, sessions, invites,\npersonal entities and personal change log"]
    Delete --> Groups{"Does a shared group have\nremaining members?"}
    Groups -->|"No"| Remove["Delete the whole group"]
    Groups -->|"Yes"| Preserve["Promote another admin and\ntransfer technical ownership"]
    Preserve --> Anonymous["Replace deleted display labels\nwith Deleted member ID prefix"]
    Anonymous --> Changes["Append ordered system changes and\nGROUP_MEMBER deletion"]
```

## 15. App-wide Appearance propagation

```mermaid
flowchart TD
    BaseChoice["Base: System default / Light / Dark"] --> BaseState["FinanceState.baseTheme\nRoom + backup, phone-local"]
    AccentChoice["Accent: Purple / Emerald / Ocean / Sunset"] --> AccentState["FinanceState.colorTheme\nRoom + backup, phone-local"]
    Phone["Phone light/dark setting"] --> Resolve["Resolve base"]
    BaseState --> Resolve
    Resolve --> Root["VenustaTheme"]
    AccentState --> Root
    Root --> Material["Neutral light/dark Material surfaces\naccent-driven controls"]
    Root --> Accent["Base-aware VenustaAccentPalette\ncontrast-tested branded surfaces"]
    Material --> Controls["Backgrounds, cards, buttons, fields, chips"]
    Accent --> Home["Home gradient + glow + foreground"]
    Accent --> Nav["Glass navigation + border + indicator"]
    Accent --> Reports["Leading chart colours"]
    Accent --> Shared["Group Activity markers"]
    Accent --> QR["Scanner guidance + QR foreground"]
```

Income green, expense red, camera black/white controls, and secondary categorical colours stay semantic. They do not change meaning when the base or selected accent changes.

## 16. Monthly cycle and payment reminders

```mermaid
flowchart TD
    Settings["Settings\ncycle day + notification permission"] --> Cycle["monthlyCycle\nstart day 1-31"]
    Cycle --> HomeTotals["Home Spent and budgets\ncycle start through today"]
    LoanPlan["Loan due dates\none-time/custom/monthly/EMI"] --> Upcoming["Upcoming Payments"]
    Schedule["Subscription / scheduled payment\ncustom repeat interval"] --> Upcoming
    Room[("Room local state")] --> Worker["PaymentReminderWorker\ndaily + after schedule changes"]
    Worker --> Upcoming
    Upcoming --> Warning["Tomorrow total > Overall\nlow-balance warning"]
    Upcoming --> Notify["1-day / 3-day / overdue\nAndroid notification"]
    Upcoming --> Confirm{"User confirms paid?"}
    Confirm -->|"No"| NoCash["Reminder only\nno financial change"]
    Confirm -->|"Yes"| Expense["Dated linked expense\ncomplete exact due date"]
    Expense --> Undo{"Undo or delete\nlinked Activity?"}
    Undo -->|"Yes"| Reopen["Delete transaction\nreopen exact occurrence"]
    Reopen --> Upcoming
```

## 17. Historical loan reconciliation and current cash

```mermaid
flowchart TD
    Old["Add historical loan"] --> Due["Calculate instalments due by today"]
    Due --> Confirm["User confirms which were actually paid"]
    Confirm --> Mode{"How should it affect today's cash?"}
    Mode -->|"Debt only"| Zero["Initial cash impact = 0"]
    Mode -->|"Cash still available"| Current["Initial cash impact = entered current remainder"]
    Mode -->|"Full history"| Full["Original disbursement and past repayments affect cash"]
    Confirm --> Historical["Historical LoanPayment rows\nprincipal + interest split"]
    Zero --> NoCash["Historical rows: affectsCashBalance=false"]
    Current --> NoCash
    Full --> Cash["Historical rows: affectsCashBalance=true"]
    Statement["Optional current lender balance"] --> Baseline["Reconciled balance and date"]
    Baseline --> Future["Future principal reduces baseline\nfuture interest accrues"]
    NoCash --> Liability["Remaining liability"]
    Cash --> Liability
    Future --> Liability
    Liability --> Personal["Personal position"]
    Zero --> Overall["Overall usable cash"]
    Current --> Overall
    Full --> Overall
```

## 18. Activity calculation transparency and shared UI

```mermaid
flowchart LR
    Source["Transaction / transfer / group / settlement / loan"] --> Projection["FinanceActivity projection"]
    Projection --> Tap["Tap Activity row"]
    Tap --> Explain["explainActivity"]
    Explain --> Meaning["What this means\nplain-language outcome"]
    Meaning --> Headline["Label the number\nCash change / Amount moved / Your share"]
    Explain --> Cash["What changed on Home\naccount + Overall"]
    Explain --> Personal["Personal + where it appears"]
    Explain --> Group["Full cash + your share + group balance"]
    Explain --> Loan["Principal + interest + amount still owed"]
    Headline --> Sheet["ActivityDetailSheet"]
    Cash --> Sheet
    Personal --> Sheet
    Group --> Sheet
    Loan --> Sheet
    Sheet --> Edit["Edit authoritative source"]
    Sheet --> Delete["Confirm delete"]

    Shared["Shared Compose components"] --> Pages["Home / Activity / Reports / Groups / Settings"]
    Pages --> SettingsIndex["Settings category index"]
    SettingsIndex --> SettingsPages["Appearance + accounts + cycle\nsync + privacy + Advanced + About"]
    SettingsPages --> Advanced["Advanced only\nFinance AI + invoice intelligence"]
    Shared --> Add["Categorized Add sheet and editors"]
    Shared --> Nav["Floating glass navigation overlay\n76 dp icon/label row + 5 destinations"]
    Pages -->|"scroll behind + 124 dp end clearance"| Nav
```

## 19. Financial-account and expense-set lifecycle

```mermaid
flowchart TD
    Account["FinancialAccount UUID\nname + type + active"] --> Entries["Transactions, transfers, loans,\npayments and schedules"]
    Rename["Rename"] --> Account
    Archive["Archive"] --> Hidden["Hidden from new-entry selectors"]
    Account --> History["History and balances preserved"]
    Set["Delete expense set"] --> Choice{"What should happen\nto contained entries?"}
    Choice -->|"Delete set & entries"| Cascade["Transaction tombstones +\nset tombstone, one local update"]
    Choice -->|"Keep entries"| Detach["Upsert entries with no set +\nset tombstone"]
    Cascade --> Removed["Removed from Activity, reports,\nbudgets and balances"]
    Detach --> Personal["Remain ordinary personal entries"]
```

## 20. Investment and startup accounting boundary

```mermaid
flowchart LR
    Personal["Personal account"] -->|"Contribution: cash out, cost basis up"| Investment["Investment workspace"]
    Investment --> BizAccounts["Business bank / cash / wallet"]
    BizAccounts --> Operations["Revenue, expenses, assets, business loans"]
    Operations --> PL["Custom-period P&L and cash flow"]
    Investment --> Value["Stake valuation"]
    Value --> Unrealised["Unrealised gain/loss\nPersonal only, no cash or income"]
    Investment -->|"Dividend"| PersonalIncome["Personal cash + earned income"]
    Investment -->|"Owner salary"| OwnerPay["Personal cash + compensation\nexcluded from ROI/MOIC distributions"]
    Investment -->|"Sale proceeds"| Personal
    SaleBasis["Disposed cost basis"] --> Gain["Realised gain/loss only"]
    Personal --> Overall["Home Overall"]
    Gain --> Reports["Personal reports"]
    PersonalIncome --> Reports
    OwnerPay --> Reports
    Investment --> Return["Total return = current value + distributions − paid-in capital"]
    Operations -. "never copied automatically" .-> Overall
    Investment --> Sync["Owner-only Room outbox + private sync"]
```

## 21. Private on-device invoice scanning

```mermaid
flowchart TD
    Image["Camera or gallery invoice"] --> Mode{"Reading method\nfrom Settings"}
    Mode --> OCR["Original + high-contrast\nML Kit OCR passes"]
    OCR --> Rows["Rebuild rows from bounding boxes\nleft-to-right within vertical overlap"]
    Rows --> Score["Receipt-quality score\nselect stronger text"]
    Mode --> Vision["One-time image URI grant\nto Runtime 4.0"]
    Vision -->|"vision unavailable"| OCR
    Vision --> Transcript["Temporary local vision\ntranscription"]
    Score --> Parser["Deterministic parser\nmerchant, date, total, items"]
    Transcript --> Parser
    State["FinanceState"] --> Catalogue["Existing-first category catalogue\nbuilt-in + custom + prior use"]
    State --> History["Bounded previous choices"]
    Parser --> Rules["Safe category matcher"]
    Catalogue --> Rules
    Runtime{"Separate AI Runtime\ninstalled + model ready?"}
    Rules --> Runtime
    Catalogue --> Prompt["Bounded document + category + user-context prompt"]
    History --> Prompt
    Prompt -->|"signature-protected Binder IPC"| Runtime
    Runtime -->|"No / failure"| Review["Editable review"]
    Runtime -->|"advisory JSON only"| Validate["Canonical existing choice\nor separate new-category proposal"]
    Validate --> Review
    Review --> Balance{"Positive items equal\nprinted total exactly?"}
    Balance -->|"No"| Review
    Balance -->|"Yes + user confirms"| Group["One parent transaction\n+ exact item allocations"]
    Group --> Atomic["Atomic Room update\none transaction + outbox"]
    Atomic --> Activity["Home, Activity, budgets, reports"]
    Atomic --> Sync["Normal owner-only sync when online"]
    Timeline["Visible preparation → read → parse → category → validate timeline"] -.-> Image
    Model -. "model bytes never sync or back up" .-> Local["AI Runtime private storage"]
```

## 22. Nimbus AI Runtime 1.0.0

```mermaid
flowchart TB
    Chat["Private chat\ncompact glass composer"] --> Media["Capability-aware + menu\nimage or audio picker"]
    Media --> Coordinator
    Chat --> Coordinator
    RuntimeNav["Floating 4-destination overlay\ncircular selected icon + safe labels"] --> Chat
    Finance["Trusted client + per-session prompt"] -->|"signature-protected AIDL\nprotocol 3 session + streamed events"| Session["Caller-isolated retained conversation"]
    Session --> Coordinator["Serialized RuntimeCoordinator"]
    Settings["Backend + sampler + context\nMTP + Chat-only instruction"] --> Coordinator
    Coordinator --> Worker["Background model load + generation"]
    Worker --> Engine["One LiteRT-LM engine\ntext Auto: CPU\nmultimodal Auto: GPU → CPU"]
    Engine --> Monitor["Phase + safe app-side timings\nestimated tokens + errors + log"]
    Catalog["Curated model catalog"] --> Download["Android DownloadManager\nbackground progress + cancel"]
    Import["Trusted .litertlm import"] --> Verify["10 MB–4 GB + SHA-256"]
    Download --> Verify
    Verify --> Library["Private multi-model library\nstable active model ID"]
    Library --> Coordinator
    Coordinator --> Render["Native headings, lists, code, math\nand responsive tables"]
    Coordinator -. "no Finance database access" .-> Finance
```

## 23. Standardized payment and money measures

```mermaid
flowchart LR
    Input["Manual entry or reviewed invoice"] --> Parent["Transaction parent\none amount/account/type"]
    Input --> Items["0..200 item allocations\ndescription/category/minor units"]
    Items --> Sum{"Every item positive\nand sum = parent?"}
    Sum -->|"No"| Reject["Keep Save disabled / reject sync"]
    Sum -->|"Yes"| Parent
    Parent --> Account["Account balance changes once"]
    Parent --> Activity["One Activity row"]
    Items --> Reports["Category budgets, charts and CSV"]
    Parent --> Spent["Spent: economic consumption/share/interest"]
    Parent --> Out["Account out: gross asset-account debits"]
    Out -. "may also include transfers, principal, lending, investment" .-> Spent
```

## 24. Current-cycle cash requirement

```mermaid
flowchart TD
    Cycle["Custom monthly cycle\nstart day → cycle end"] --> Paid["Paid so far\nexternal asset-account cash through today"]
    Transfers["Asset → asset transfers"] -->|"exclude"| Paid
    Loans["Unmatched outgoing loan occurrences\nfull principal + interest"] --> Due["Still due"]
    Schedules["Unmatched active schedule occurrences\nincluding arrears through cycle end"] --> Due
    Groups["Current unsettled group payable"] --> Due
    Incoming["Expected incoming repayments"] -->|"do not assume"| Due
    Completed["Completed occurrence"] -->|"remove from due"| Paid
    Deleted["Undo / delete linked payment"] -->|"reopen exact occurrence"| Due
    Paid --> Expected["Expected total outgo"]
    Due --> Expected
    Overall["Overall available cash"] --> Reserve["Available after commitments"]
    Due -->|"subtract once"| Reserve
    Paid --> Note["Cash requirement"]
    Interest["Interest only"] --> Spent["Economic Spent"]
    Principal["Principal"] --> Note
    Principal -. "never ordinary Spent" .-> Spent
```

## 25. Cash-flow versus economic reporting

```mermaid
flowchart LR
    Ledger["Canonical transactions, groups, loans and investments"] --> Lines["ReportLine\nminor-unit amount + economic impacts + cash impacts"]
    Filter["Date + scope + category + measure"] --> Lines
    Lines --> Cash["Cash flow\nexternal liquid-account cash in/out"]
    Lines --> Economic["Economic\nearned income and economic expense"]
    Repayment["Loan repayment\nprincipal + interest"] --> Lines
    Repayment -->|"full payment"| Cash
    Repayment -->|"interest only"| Economic
    Internal["Transfer between own liquid accounts"] -->|"excluded"| Cash
    Principal["Principal changes cash and debt equally"] -->|"cash movement"| Cash
    Principal -->|"net-worth neutral"| Economic
    Cash --> Output["Metrics + bars + donut + drill-down + CSV"]
    Economic --> Output
```

## 26. Finance assistant and invoice AI

The detailed component, sequence, data-exposure, token-transparency, and invoice diagrams are maintained in [Finance assistant and invoice AI flows](AI_ASSISTANT_AND_INVOICE_FLOWS.md). That document is authoritative for protocol 3, Gemma 4 E2B session ownership, deterministic tool execution, and confirmation boundaries.

### Selectable inference path

```mermaid
flowchart LR
    Phone["Venusta phone"] --> Mode{"Automatic / On device / Private server"}
    Mode -->|"On device"| Binder["Signature Binder protocol 3"]
    Binder --> Runtime["Nimbus AI Runtime\nGemma 4 E2B .litertlm"]
    Mode -->|"Private server"| Tail["Tailscale private HTTPS"]
    Tail --> API["Authenticated Ktor\n/v1/responses SSE"]
    API --> Registry["Owner-isolated retained session\nbounded memory + usage"]
    Registry --> Model["CUDA llama.cpp router\nactive GGUF model"]
    Owner["Owner-only dashboard"] -->|"download / activate / tune"| API
    API -->|"atomic preset + lifecycle"| Model
    Model -. "isolated internal network\nno database or host port" .-> API
    Mode -->|"Automatic"| Ready{"Server ready?"}
    Ready -->|"yes; pin session"| Tail
    Ready -->|"no; pin session"| Binder
    Phone --> Tools["Read-only Finance tools\ndeterministic local engine"]
    Tools --> Room["Encrypted Room"]
    Runtime -. "directives only" .-> Tools
    API -. "directives only" .-> Tools
    API -. "phone response: tokens + context only" .-> Phone
```

## 27. Canonical finance data and query model

```mermaid
flowchart TB
    Currency["CurrencyUnit\nISO code + minor-unit digits"] --> Money["Money\nsigned Long minor units"]
    Money --> Bag["MoneyBag\none independent bucket per currency"]

    Scope["Personal / group / business scope"] --> Book["Ledger book"]
    Book --> Accounts["Chart of accounts\nasset liability equity income expense"]
    Accounts --> Postings["Journal postings\ndebit positive credit negative"]
    Postings --> Balance{"Sum = 0\nper entry and currency?"}
    Balance -->|No| Reject["Reject transaction"]
    Balance -->|Yes| Journal["Immutable posted journal"]
    Journal --> Reversal["Linked reversal + replacement"]

    Domain["Normalized workflow records\ntransactions loans schedules cards\ninvestments groups attachments"] --> Journal
    Domain --> Validator["CanonicalFinanceSnapshot\nidentity + reference + scope + currency validation"]
    Journal --> Validator

    Journal --> Projection["FinanceFact projection\nexact economic cash and account effects"]
    Domain --> Projection
    Projection --> Query["FinanceQueryEngine\ncomposable filters grouping sorting pagination"]
    Query --> Totals["Full-match totals\nseparate by currency"]
    Query --> Evidence["Journal or domain-record evidence IDs"]
    Query --> UI["Home Activity Reports exports"]
    Query --> AI["Read-only assistant tools"]
```

## 28. Defence-in-depth trust boundaries

```mermaid
flowchart LR
    User["User"] --> Unlock{"Optional biometric or\ndevice credential"}
    Unlock --> UI["Finance UI\nrecents/screenshot policy"]
    UI --> Repo["Validated domain commands"]
    Repo --> Room[("Keystore-encrypted\nRoom snapshot + outbox")]
    Room --> Sync["HTTPS-only release client\nrotating tokens"]
    Sync --> Rate["Rate limit + authentication\nowner/group authorization"]
    Rate --> API["Ktor API\nnon-root + read-only"]
    API --> DB[("Private PostgreSQL 17.11\nno published port")]
    API --> Audit["Redacted health/log identity"]
    Runtime["Signature-protected AI Runtime"] -. "no DB, Settings, credentials, or writes" .-> Repo
    Temp["Allowlisted temporary caches\n15-minute cleanup"] --> UI
```

## 29. Verified server backup and recovery

```mermaid
sequenceDiagram
    autonumber
    participant Job as Backup container
    participant DB as PostgreSQL
    participant Tmp as Private tmpfs
    participant Store as data/backups
    participant Drill as Restore drill
    participant Copy as Off-device copy

    Job->>DB: pg_dump custom format
    DB-->>Tmp: Dump file
    Job->>Tmp: pg_restore --list
    Job->>Tmp: GPG AES-256 AEAD OCB encrypt
    Job->>Tmp: Decrypt and list again
    Job->>Store: Atomic .dump.gpg + SHA-256 + .verified
    Job->>Store: Last-success timestamp
    Drill->>Store: Select newest verified checksum match
    Drill->>Drill: Restore into isolated random-password PostgreSQL
    Drill->>Drill: Validate tables and row counts
    Copy->>Store: Recheck verification and SHA-256
    Copy->>Copy: Copy encrypted artifact + sidecars only
    Note over Store,Copy: Passphrase is kept separately
```

## 30. Local build and manual release

```mermaid
flowchart LR
    Source["Source change"] --> Tests["Unit + protocol tests"]
    Tests --> Lint["Android lint"]
    Lint --> Verify["Strict dependency checksums\n+ dependency locks"]
    Verify --> Version["Finance + Runtime APKs\nversion and checksums"]
    Version --> Share["Public hub tracked dist directory"]
    Share --> Owner["Owner tests and selects files"]
    Owner --> Upload["Owner commits APKs and checksums to hub"]
```

## 31. Current storage truth and gated cutover

```mermaid
flowchart TB
    Current["Production truth today"] --> RoomNow["Encrypted Room aggregate\n+ atomic outbox"]
    Current --> ServerNow["PostgreSQL scoped JSON entities\n+ ordered change log"]
    Contract["Implemented target contract"] --> Tables["38 normalized domain tables"]
    Contract --> Journal["Balanced immutable journal"]
    Contract --> Objects["Encrypted attachment objects\n+ relational metadata"]
    RoomNow --> Projection["In-memory canonical facts"]
    Projection --> Query["Deterministic query engine"]
    Query --> Assistant["Read tools + confirmed change tools"]
    Tables --> Gates{"Count/hash parity\ncalculation parity\nrollback + restore\noffline replay\nphysical phone"}
    Journal --> Gates
    Objects --> Gates
    Gates -->|"all pass"| Cutover["Transactional read/write cutover"]
    Gates -->|"any fail"| Current
```
