# Finance assistant and invoice AI architecture

Status: **Selectable retained on-device/private-server transport, Finance read tools and confirmed change tools with Undo implemented**
Reviewed for: **1.0.0**

This is the authoritative design and transparency reference for the Finance assistant, reusable Nimbus AI, private-server inference, and invoice-scanning paths. Gemma 4 E2B interprets language and writes the final conversational response; Finance owns data access, filtering, calculations, authorization, persistence, and sync truth. Ordinary chat receives no write tools, attachments, OCR text, or raw notes.

## Component boundary

The feature is deliberately layered as one directional request pipeline and one grounded return pipeline:

`User → session request → minimal system contract → Gemma → read-tool gateway → deterministic Finance engine → encrypted database`

`encrypted records → canonical facts/totals → bounded tool result → retained Gemma session → natural answer → User`

```mermaid
flowchart LR
    User --> Chat["Full-screen Finance assistant"]
    Chat --> Controller["FinanceAssistantController\nretained session + bounded loop"]
    Controller --> Choice{"Pinned backend\nfor this session"}
    Choice -->|"protocol 3 · signature Binder"| Runtime["Nimbus AI\nLiteRT-LM"]
    Choice -->|"HTTPS + SSE · /v1/responses"| Gateway["Authenticated Finance API\nin-memory session registry"]
    Gateway -->|"OpenAI Responses format\ninternal network only"| ServerModel["Gemma 4 E2B GGUF\nllama.cpp server"]
    Runtime --> Gemma["Gemma 4 E2B on phone"]
    Gemma -->|"tool call, clarification, or final answer"| Controller
    ServerModel -->|"streamed directive"| Gateway
    Gateway -->|"standard Responses events + usage"| Controller
    Controller --> Registry["Small tool registry: read tools + change tools\nstrict schemas + authorization"]
    Registry --> Queries["Canonical deterministic Finance queries"]
    Queries --> Room["Encrypted local Room source of truth"]
    Room --> Sync["Durable sync outbox"]
    Queries -->|"bounded exact result to retained session"| Controller
    Controller -->|"natural grounded response"| Chat
    Runtime -. "no database, settings, SQL, or sync access" .-> Room
    ServerModel -. "no DB network, tools, Settings, credentials, or host port" .-> Room
```

Nimbus AI has one native decoding worker because the LiteRT engine/conversation is shared and not safe for parallel decoding. Requests from Nimbus AI Chat and trusted client apps use isolated retained sessions but enter a configurable bounded queue. Nimbus AI Settings controls queue/session limits, timeouts, component backends, context, output, sampling, MTP, thinking, history rotation, attachment limits, and warm-engine retention. Context supports up to 16K, but the mobile-safe default is 4K: a physical Xiaomi test showed about 3.2 GB PSS at 4K versus an OS kill near 11.3 GB at 16K.

The private server implements the standard OpenAI Responses request/stream shape at `/v1/responses`; it does not call OpenAI cloud. Ktor authenticates the existing Venusta access token, verifies session ownership, injects the immutable caller prompt and bounded history, forces `store=false`, rejects `tools`, and forwards the request to llama.cpp on an isolated Docker network. Full retained input is sent with a stable prefix so llama.cpp can reuse its prompt/KV cache. One generation may run per session, each account is limited to three retained sessions, idle sessions expire after 30 minutes, and inference routes have purpose-specific rate limits. Prompt, turns, and tool results are not written to PostgreSQL; only the phone's existing encrypted visible conversation and numeric lifetime telemetry persist.

Automatic mode probes the authenticated server with a short cached readiness check. It prefers the private server when ready and otherwise opens the on-device Nimbus AI. That decision is pinned until explicit clear, settings change, or session close; there is no mid-answer or mid-conversation failover that could split context across models.

## Finance chat sequence

```mermaid
sequenceDiagram
    participant U as User
    participant F as Finance chat
    participant R as Nimbus AI session
    participant M as Gemma 4 E2B
    participant T as Finance tool registry
    participant D as Encrypted local data
    U->>F: Natural-language request
    F->>R: bounded screen/date/currency context + request
    R->>M: retained session turn
    M-->>R: streamed typed directive
    R-->>F: ordered stream + token/backend/timing usage
    F->>F: validate JSON type, tool name, arguments, scope
    alt Read query
        F->>T: deterministic typed query
        T->>D: bounded local projection
        D-->>T: integer-minor-unit evidence
        T-->>F: structured exact result
        F->>R: tool result in same session
        R->>M: answer naturally or choose another read tool
        M-->>U: grounded final answer
    else Tool name or arguments do not match
        F->>T: validate attempted call
        T-->>F: ERROR + code + exact mistake + correction
        F->>R: result with original call ID
        R->>M: same retained session
        M-->>R: corrected tool call
        R-->>F: retry without reopening the session
    else Clarification or direct non-financial reply
        M-->>U: concise natural response
    else Tool-free final for a potentially financial request
        F->>R: one bounded grounding audit with original request
        R->>M: re-read retained conversation and use a Finance tool if needed
        M-->>R: tool call or confirmed non-financial final
    end
```

Tool calls remain backend-only and appear to the user only as telemetry. A successful result returns through the same retained Nimbus AI session; Gemma then answers naturally. A syntactically valid but unknown tool, unknown argument, invalid enum/date/range, unresolved name, or ambiguous name becomes a structured retryable tool result containing `code`, `mistake`, and `correction`. Gemma receives that result under the original call ID and can correct itself without reopening the session or resending the system prompt. Unexpected Finance failures are marked non-retryable so a valid model call cannot enter a correction loop. Only malformed directive JSON uses the separate bounded protocol-repair turn.

Nimbus AI really does retain earlier user and model turns; this is covered by a physical-device memory probe. Because a small model can nevertheless ignore available context, Finance does not immediately trust a tool-free `final`. It sends one compact same-session grounding audit containing the original user request and asks Gemma to re-read the retained conversation. A financial claim must then use an allowlisted Finance read tool. The audit is bounded to one attempt and is model-mediated, not a keyword intent router. Direct greetings and ordinary conversation still need no fake tool.

Finance never trusts model-calculated totals. Canonical storage and calculations continue to use exact integer minor units, but tool results expose user-ready money strings such as `EUR 636.34` and omit raw `*Minor` amounts from the model-visible payload. Gemma is instructed to copy those strings exactly and never rescale them. This prevents the model from turning 63634 minor units into EUR 63,634.00 while preserving exact arithmetic inside Finance.

## Tool and data contract

| Tool | Finance returns to the model or native UI | Not exposed |
|---|---|---|
| `query_activity` | Composable exact date/scope/type/direction/account/category/entity/text/amount/currency filters; full-match totals, groups, entries, evidence | Raw SQL, settings, attachment bodies, write access |
| `current_financial_status` | Home status: balances, receivables/payables, cycle income/spending/account-out, paid/due/expected, available after commitments, upcoming items | Model estimates or unrelated history |
| `query_loans` | Authorized loan contracts, balances, reconciled principal/interest payments, next dues | Credentials or mutation authority |
| `query_credit_cards` | Card balance owed and relevant purchases/payments. The current aggregate has no limit/statement terms, so those fields are explicitly unavailable rather than invented | Bank credentials or payment authority |
| `query_schedules` | Subscriptions and other schedules, exact occurrences, paid links, arrears, next dues | Automatic completion or deletion |
| `query_groups` / `query_investments` | Narrow authorized status and evidence when the question explicitly targets those domains | Other scopes, attachments, unrestricted ledgers |

The model never receives Settings, raw Room/SQL access, sync tokens, backup material, attachment contents, OCR text, full notes, or an unrestricted repository object. Data minimization and authorization are enforced by each tool implementation, keeping those concerns out of the small system prompt. Until the normalized encrypted physical-store cutover, `CanonicalFinanceProjection` converts the decrypted immutable Room aggregate into cached in-memory `FinanceFact` rows. Nothing from that projection is written to a second plaintext database.

## Session telemetry

On-device Nimbus AI returns safe app-side token estimates; private-server Responses events return input, cached-input, output and total usage. Finance accumulates both per retained session and in resettable phone-local lifetime counters, and shows:

- input, cached-input, output and total tokens;
- current retained context versus the configured limit;
- the same token totals over the phone-local lifetime of the assistant.

On-device counts remain estimates (approximately four characters per token). Private-server counts come from the self-hosted engine and are operational usage, not OpenAI billing. Hidden chain-of-thought is never collected or displayed. The authenticated status/stream contracts expose readiness and only the calling account's token/context data; model, backend, engine, hardware, request internals, timings and server fingerprints remain owner/operator information.

## Invoice scanning flow

```mermaid
flowchart TD
    Source["Camera/gallery image or PDF"] --> Mode{"Finance scan mode"}
    Mode --> OCR["Bundled ML Kit OCR\noriginal + contrast passes"]
    Mode --> Vision["Temporary image + one-time URI grant"]
    Vision -->|"protocol 3 vision session"| Runtime["Nimbus AI · Gemma 4 E2B vision"]
    Runtime --> Transcript["Visible-text transcription only"]
    Vision -->|"unavailable/failure"| OCR
    OCR --> Rows["Geometry-based row reconstruction"]
    Rows --> Parser["Deterministic merchant/date/time/total/items parser"]
    Transcript --> Parser
    Parser --> Category["Existing-first local category matching"]
    Category -->|"optional bounded text session"| Runtime
    Runtime --> Advice["Advisory document type/category JSON"]
    Advice --> Validate["Canonicalize existing category\nor separate new-category proposal"]
    Category --> Validate
    Validate --> Review["Editable review · nothing saved yet"]
    Review --> Reconcile{"Positive item minor units\nexactly equal parent total?"}
    Reconcile -->|"No"| Review
    Reconcile -->|"Yes + explicit save"| Commit["One parent transaction + item allocations\natomic local/outbox commit"]
    Commit --> Activity["One cash entry in Activity\nitem categories in reports/budgets"]
```

Invoice sessions are short-lived and use Finance-owned prompts separate from Nimbus AI Chat and Finance chat. Nimbus AI deletes imported request attachments after inference. Finance still owns OCR fallback, deterministic parsing, exact reconciliation, category validation, review, and saving.

## Settings ownership

- **Nimbus AI Settings:** model-loading and inference-engine controls for Nimbus AI Chat and defaults/limits for connected apps, plus Restore all Nimbus AI defaults.
- **Finance Settings → Advanced options → Finance AI assistant:** Automatic/On device/Private server choice, readiness test, editable per-session prompt, response style, context/output/sampling/seed/MTP/tool-loop profile, token/context telemetry toggle, lifetime token counters/reset, and Restore Finance AI defaults.
- **Server owner dashboard:** model selection/download/lifecycle and the CUDA server's loading, context, output, sampling, concurrency, thread/batch, GPU split/offload, fit, Flash Attention and KV-cache controls. These are deliberately absent from the phone UI.
- **Finance Settings → Advanced options → Invoice scanning:** OCR versus local vision mode. Invoice safety prompts and exact reconciliation remain app-owned policy rather than chat persona settings.

Changing a Finance assistant setting explicitly closes its current inference session because a session system prompt/profile/backend is immutable. The next request reopens the same Finance conversation identity with the new profile; persisted display history remains local to Finance.
