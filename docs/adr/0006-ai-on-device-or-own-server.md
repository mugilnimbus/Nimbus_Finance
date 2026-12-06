# ADR 0006: AI runs on the phone or on the owner's server only

| Field | Value |
|---|---|
| Status | Accepted |
| Version | 1.0.0 |
| Requirements | US-010, US-019, NFR-008 |
| Recovered from | `OnDeviceAi.kt:22,219`, `AndroidManifest.xml:8`, `RemoteResponsesAi.kt`, `docker-compose.yml:86-125`, `InferenceRoutes.kt` |

## Context

| Force | Detail |
|---|---|
| Problem | The assistant needs a language model, and the questions are about private finances |
| Constraint | No cloud AI provider may see the ledger |
| Constraint | Model files are several gigabytes and must stay out of the Venusta APK |

## Decision

On the phone, Venusta calls the separate Nimbus AI app through a Binder service protected by a signature permission. On the server, a llama.cpp container on an NVIDIA GPU serves one model at a time, reached only through the API's relay. The app calculates every amount; the model only chooses tools and words the answer.

## Alternatives

| Option | Rejected because |
|---|---|
| A cloud AI provider | Sends finances to someone else's cloud (README goal) |
| Models inside the Venusta APK | Keeps LLM libraries and model files out of Finance (R-82) |

## Consequences

| Effect | Detail |
|---|---|
| ✅ Benefit | No prompt or answer leaves devices the user trusts |
| ⚠️ Cost | Both apps must be signed with the same key, so both are built on one computer |
| ✅ Benefit | The server model unloads after 5 idle minutes (dashboard setting) and frees GPU memory; the next request loads it again (2 s to 16 s, by model size) |
