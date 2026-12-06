# 0006. Assistant prepares ledger entries; the user saves them

| Field | Value |
|---|---|
| Status | Accepted. Its limits are superseded by ADR 0007 |
| Version | Unreleased |
| Recovered from | 65d5db8:docs/project/DECISION_LOG.md:23 · commit e76d55d |

**Decision:** The assistant may prepare one expense or income entry, from chat text or from an invoice photo. The entry is saved only when the user taps Save on its card, or saves it from the full review screen.

**Reason:** The owner asked for entries from chat and from invoice photos. A prepared entry that the user confirms keeps the earlier rule: the model never writes to storage.

| Rule | How it is enforced |
|---|---|
| The model never saves | `propose_entry` returns an unsaved draft; Save calls the normal Finance save path |
| Finance builds every value | Type, amount, category, account and date are checked against the ledger; future dates and unknown categories are refused |
| One tap saves only a clean entry | No warnings; items equal the total; a photo needs two separate reads (vision model and OCR) that found the same total |
| Anything uncertain goes to review | Duplicate, default account, ambiguous date, unbalanced items, other currency, model suggests income |
| The chat never claims a save | The reply after a prepared entry is fixed text from Finance, not model text |

- This decision supersedes the read-only assistant boundary in ADR 0001. The seven read tools are unchanged.
- Settings, deletes, edits of existing records, transfers, loans and schedules stay outside the assistant.
