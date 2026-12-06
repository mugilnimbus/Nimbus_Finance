# ADR 0008: Assistant changes the ledger and basic settings, with Undo

| Field | Value |
|---|---|
| Status | Accepted |
| Version | Unreleased |
| Recovered from | 65d5db8:docs/project/DECISION_LOG.md:43 · commit 802560c |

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

- This decision supersedes the last rule of ADR 0007.
- Tools: `add_expense`, `add_income`, `add_transfer`, `add_loan`, `add_loan_payment`, `add_investment`, `add_shared_expense`, `add_settlement`, `add_schedule`, `set_budget`, `edit_entry`, `delete_entry`, `change_setting`, `find_activity`, `get_details`.
