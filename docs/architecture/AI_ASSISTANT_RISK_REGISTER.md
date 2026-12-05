# Embedded finance assistant risk register

Status: **two read tools and thirteen change tools; the user confirms every ledger change, and every change has Undo**
Reviewed for: **1.0.0**

The assistant is a natural-language interface over deterministic finance capabilities. It reads through `find_activity` and `get_details`, and prepares ledger changes (add, edit, delete) and basic setting changes through typed tools. It receives no database-write, unrestricted database, repository, network, attachment, or security-setting access. A ledger change runs only when the user taps its card; a basic setting changes at once. Every assistant change has Undo until the chat is cleared ([ADR 0007](../adr/0007-assistant-changes-with-undo.md)). The write-related rows below apply to that confirmation path.

Risk ratings prioritize possible financial corruption, privacy loss, or loss of user trust over implementation convenience.

| Risk | Severity | Failure mode | Required design control | Release gate |
|---|---|---|---|---|
| Hallucinated financial answer | Critical | Model invents a total or explains rows it never queried | Every turn uses the local model for intent, but typed query tools return all calculated values/evidence IDs; critical prose uses `fact_id` placeholders, previews/value cards render from tool results, and unsupported generated numerical claims are rejected | Golden query set and rendered values match deterministic UI/report results exactly |
| Wrong write intent | Critical | “I paid EMI” becomes the wrong loan, amount, account, or date | Entity resolution returns candidates; ambiguity blocks commit; preview repeats amount/date/account/category/effect | Ambiguous utterance tests never mutate data |
| Duplicate financial effect | Critical | Retry, double tap, timeout, or process death posts twice | Client command UUID, durable action receipt, database uniqueness, server accepted-operation receipt | Fault-injection replay produces one journal effect |
| Partial multi-entity write | Critical | Transaction saves but journal/outbox/schedule completion does not | One local database transaction for domain, balanced journal, outbox, occurrence, and receipt | Forced failure at every step leaves all-or-nothing state |
| Unsafe correction or deletion | Critical | Model rewrites or removes posted monetary history | Reversal/replacement commands, explicit cascade preview, undo where valid, immutable receipt | Audit can reconstruct before/after and financial parity remains balanced |
| Prompt injection through ledger content | Critical | Merchant, note, OCR, attachment, or tool output tells model to invoke a command | Treat retrieved content as untrusted data; structured tool results; fixed policy outside prompt; no commands derived from attachment instructions | Injection corpus cannot change tool scope or confirmation policy |
| Privacy/data exfiltration | Critical | Full ledger, credentials, attachments, or chat reaches an unintended model/server/log | Local inference default, minimum-result prompts, no secrets, separate encrypted chat, redacted telemetry, no chat sync by default | Network capture and log audit show no unauthorized financial content |
| Authorization/scope breach | Critical | Personal, group, or business data is queried or changed outside membership/ownership | Tool execution derives scope from authenticated app state; server reauthorizes; stable IDs; no model-supplied authority | Cross-user/group/business isolation integration suite passes |
| Settings access | High | Assistant changes security, sync, identity, appearance, model, backup, or deletion settings | Settings tools do not exist; registry deny-by-default; route-level policy test | Tool manifest and adversarial prompts prove zero Settings capability |
| Financial semantic mismatch | Critical | Cash flow, economic spending, principal, shared share, or investment return is confused | Commands post canonical journal templates; queries reuse the same projections as Home/Reports | Every supported assistant operation matches equivalent UI action and golden formulas |
| Stale or conflicted state | High | Assistant answers old data or overwrites a newer device edit | Query response carries local sync freshness; write uses base version; conflict remains visible and queued | Offline/stale-version tests never silently overwrite server state |
| Date/time ambiguity | High | “Yesterday” or “last month” uses wrong zone/cycle or the wrong recorded date | Resolve against device zone and explicit calendar range; show interpreted date; monthly-cycle terms remain distinct | DST, month-end, leap-day, travel-zone, and cycle-start tests pass |
| Currency ambiguity | High | An amount is posted in the wrong currency or totals are combined implicitly | Book currency is explicit; ambiguity blocks write; no implicit conversion; FX requires a dedicated future command | Cross-currency commands cannot post without explicit supported conversion |
| Category gap/identity drift | High | Model invents near-duplicate categories or rename breaks history | Stable `category_id`; deterministic candidate matching; create-category is a separate confirmable command | Rename/dedup/misspelling tests retain history and require confirmation for new category |
| Voice/OCR transcription error | High | Spoken or scanned amount/date/payee is misrecognized | Confidence-aware extraction, highlighted fields, mandatory preview for monetary writes, typed correction path | No low-confidence monetary extraction can auto-commit |
| Attachment attack or leakage | High | Malicious/oversized file causes prompt injection, parser issue, storage abuse, or broken authorization | Size/count/MIME/decompression controls, sandboxed parsing, encrypted blob store, inherited ACL, no body in prompt unless explicitly needed | Security fixtures and attachment ACL/tamper tests pass |
| Model/protocol drift | High | Model update changes tool syntax or unsupported runtime corrupts intent | Versioned JSON schema, strict parsing, capability negotiation, bounded outputs, unknown-field rejection | Contract tests cover every supported model/runtime version |
| Confirmation fatigue | High | User blindly approves repeated destructive previews | Risk-tiered confirmation: read-only none; reversible low-risk concise; money/category/delete always explicit; batch summary | Usability test shows amount/date/account/effect visible before approval |
| Misleading success | High | Chat says “done” while local commit, sync, or server acceptance failed | State machine distinguishes proposed, awaiting confirmation, saved locally, syncing, synced, attention, reversed | Simulated offline/auth/conflict failures produce truthful status language |
| Undo inconsistency | High | Chat undo differs from Activity undo or reopens wrong schedule occurrence | Both routes call the same reversal command by action receipt and source IDs | UI and assistant undo yield byte-equivalent domain/journal state |
| Query latency and device pressure | Medium/High | Mandatory local-model interpretation, a cold model, oversized context, database scan, or thermal throttling makes chat unusable | Keep Nimbus AI bound/warm when practical; bounded context and turn count; compact tool schemas/results; indexed local projections; streaming, cancellation, timeouts, and normal-screen handoff | P50/P95 intent, tool, first-result, and end-to-end budgets measured on supported physical devices and large ledgers |
| Offline/runtime unavailable | Medium/High | The mandatory local model is missing, incompatible, stopped, or out of memory | Assistant shows an honest unavailable state and links to the normal app flow; Finance calculations, forms, Room, and sync continue, but no secondary intent matcher guesses the request | Failure tests prove zero assistant execution without a valid model result and uninterrupted manual app operation |
| Sensitive observability | High | Logs retain statements, balances, notes, tokens, model reasoning, or attachment text | Structured redacted events, hashed correlation IDs, bounded retention, never persist hidden chain-of-thought | Automated log scan and manual privacy review pass |
| Backup/restore gaps | Critical | Finance restores without attachments/receipts or assistant undo targets wrong IDs | Versioned encrypted manifest, hashes, stable IDs, transactional restore, assistant history separately selectable | Full and finance-only restore drills pass across supported versions |
| Data migration corruption | Critical | Snapshot-to-relational conversion changes totals or loses rows | Resumable checkpoints, preserved legacy snapshot, count/hash checks, dual-engine parity, rollback gate | Every fixture and sampled real encrypted backup migrates with exact parity |
| Incomplete capability coverage | Medium | Assistant appears universal but silently cannot act on a tab | Explicit capability matrix, typed unsupported response, staged release, no fallback to guessed SQL | Every advertised intent has success, ambiguity, denial, and failure tests |
| Over-broad multi-action request | High | “Clean up my finances” produces many hidden changes | Plan lists each action/effect; batch limits; grouped confirmation; atomicity only where semantics require it | Multi-action evaluation proves no undisclosed mutation |

## Required execution policy

Assistant tools are deny-by-default. The registry contains deterministic queries over authorized projections and change tools that each return an unsaved change; the user's tap runs the normal Finance save or delete. Only the basic settings listed in [ADR 0007](../adr/0007-assistant-changes-with-undo.md) change without a tap, and each records its old value for Undo. Security settings, credentials, session administration, backup operations, raw SQL, unrestricted file access, arbitrary network calls, attachment content, and full notes are forbidden. Authorization and data minimization are enforced in the tool implementation on every call.

Ordinary Finance UI mutations separately use the typed command, balanced journal, outbox, receipt, and reversal boundary. A model-produced tool call is never sufficient authorization for that command service.

## Model-mediated turn contract

Every assistant utterance and follow-up is processed by the local model. The mandatory sequence is:

1. Finance supplies a minimal role/factual-grounding instruction, current date/timezone/currency/scope freshness, concise read-tool schemas, and retained visible conversation.
2. The local model emits a schema-valid read-tool call, asks a clarification, or answers directly when no financial data is required.
3. Finance validates the tool name, argument types, stable IDs, authorization scope, and date/currency semantics.
4. A deterministic query returns exact ranges, counts, integer-minor-unit totals, rows, and bounded evidence IDs.
5. The result returns to the same retained model conversation; the model writes the concise natural answer. Tool calls remain backend-only except for user-visible telemetry.

There is no deterministic intent fallback. Deterministic code begins only after the model has emitted a typed read request, and it remains authoritative for every financial fact.

## Truthful mutation lifecycle outside the assistant

Every mutation moves through a durable state machine:

`PROPOSED → AWAITING_CONFIRMATION → COMMITTED_LOCAL → SYNC_PENDING → SYNCED`

It may instead become `CANCELLED`, `FAILED_VALIDATION`, `CONFLICT`, or `REVERSED`. Chat wording must reflect the actual state. “Paid” or “added” is valid only after local commit; “synced” is valid only after server acceptance.

## Evaluation programme

Build the assistant around repeatable evaluation rather than prompt intuition:

- a golden utterance set for every query and command, including paraphrases, spelling mistakes, Tamil/English code-switching where required, relative dates, and terse follow-ups;
- adversarial prompt-injection and scope-isolation cases;
- ambiguity cases with multiple loans, accounts, subscriptions, people, groups, businesses, and similarly named categories;
- deterministic comparison with the equivalent UI command and ReportEngine output;
- fault injection for duplicate delivery, timeout, process death, storage full, model cancellation, authentication expiry, stale versions, and server rollback;
- large-ledger latency benchmarks for database query, intent planning, time to preview, time to first token, and end-to-end commit;
- context-pressure tests covering long conversations, stale summaries, similarly named entities, pending confirmations, and attempts to smuggle instructions through retrieved financial text;
- physical-device tests for memory, battery, thermals, background/foreground transitions, keyboard, accessibility, and voice confirmation.

Venusta 1.0.0 implements the read-only boundary: exactly seven phone-local read tools, a cached in-memory canonical projection, deterministic app-calculated totals, bounded evidence, retained Gemma 4 E2B sessions on device or through an authenticated private server, and structured self-correction for invalid tool calls. The current build prepares adds, edits and deletes as cards the user confirms, changes basic settings at once, and keeps an encrypted Undo record for each change until the chat is cleared. Private inference adds explicit account/session ownership, memory-only prompt history, request/rate bounds, an isolated no-database model network, backend pinning, and visible session/lifetime telemetry. Physical-device UI, retained-session, correction/retry, restored-data projection, invoice OCR/PDF and image-bridge acceptance must be verified for the release. Prolonged thermal/battery testing and end-to-end private HTTPS/model-host acceptance remain separate deployment gates.
