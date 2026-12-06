# ADR 0010: Double-entry ledger in any currency, saved one record at a time

| Field | Value |
|---|---|
| Status | Accepted. Not built yet |
| Version | Planned |
| Requirements | R-95, NFR-001, NFR-006, Issue #34, Issue #35, Issue #36 |
| Changes | ADR 0001: the ledger is no longer saved as one encrypted block |
| Design | [Money model](../MONEY_MODEL.md) and the `phone.ledger` part of the [architecture model](../architecture/index.html#in:phone.ledger) |

## Context

| Force | Detail |
|---|---|
| Problem | Every edit rewrites and encrypts the whole ledger as one database row (ADR 0001) |
| Problem | Android reads a row through a 2 MB window, so a large ledger or one large photo may stop loading (Issue #35) |
| Problem | Every balance walks through every entry; a screen does this several times for each change |
| Problem | Accounts, loans, groups and investments each have their own balance rules, and each bug fix was a special case (Issues #12 to #15) |
| Need | Accounts in several currencies and countries, with transfers between them |
| Need | Start tracking existing loans, cards and accounts from today's balance, without their history |
| Need | Opening and closing balances for each month (Issue #34) |
| Constraint | Financial data stays encrypted on the phone (NFR-006); no entry is ever lost (NFR-001) |

## Decision

| Part | Choice |
|---|---|
| Money model | Double-entry bookkeeping, as used worldwide, simplified for personal use: transactions with postings that balance in each currency, five account kinds, opening balances from equity (docs/MONEY_MODEL.md) |
| Currency | Each account has one ISO 4217 currency. Money between currencies passes through currency exchange accounts at the rate used. Totals convert to one home currency following IAS 21 |
| Starting point | Each account has a tracking start date and an opening transaction. History before it is optional and can be added later |
| Corrections | Edit and delete in place; every earlier version is kept. The user can lock a checked month |
| Storage | One encrypted row for each record. An edit writes only the records that changed, in one database transaction. Photos move to their own encrypted files |
| Balances | Monthly totals for each account, updated from the changed postings in the same transaction. A balance reads the totals, not every entry. At start, a full rebuild checks the totals in the background |
| Migration | At first start, the old block is converted into records once. The old block is removed only when every balance matches |

## Alternatives

| Option | Rejected because |
|---|---|
| Keep one block, read it in parts | Fixes the 2 MB read only; every edit still rewrites and encrypts everything |
| Make the read window larger | Moves the limit; needs hidden Android settings below Android 9; memory and save time still grow |
| Keep running balances and add each difference | A missed difference makes the balance wrong without a warning |
| Reversal entries instead of edits | The owner chose edits with kept history for personal use (Q-02) |
| Encrypt the whole database file (SQLCipher) and let the database add up amounts | Needed only for millions of entries; adds a native library. Kept as the next step; the monthly totals carry over to it |

## Consequences

| Effect | Detail |
|---|---|
| ✅ Benefit | An edit to an entry from years ago writes one record and at most four monthly totals |
| ✅ Benefit | One balance rule for every account kind; every save is checked to balance |
| ✅ Benefit | Accounts in any currency and country; existing loans and cards start from today |
| ✅ Benefit | Removes the 2 MB row risk (Issue #35) and gives monthly statements (Issue #34) |
| ⚠️ Cost | Large change: storage, balance calculation and every entry kind; needs a migration tested on a throwaway device |
| ⚠️ Cost | The app still loads every record into memory at start; millions of entries need the next step (SQLCipher queries) |
| ⚠️ Cost | Sync payloads change from record kinds to transactions; the server must accept both during the change |
