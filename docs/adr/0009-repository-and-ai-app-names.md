# 0009. GitHub repository Venusta and the Nimbus AI app

| Field | Value |
|---|---|
| Status | Accepted |
| Version | Unreleased |
| Recovered from | Owner instruction for the repository and app rename · commit b3ec09d, and commit 0706d7c in Nimbus_Mobile_AI_Runtime |

**Decision:** The GitHub repository is `mugilnimbus/Venusta`. The on-device AI app is named Nimbus AI.

**Reason:** The owner asked for one product name in the repository, and a shorter name for the AI app.

| Item | Name |
|---|---|
| Repository with the app, server and docs | [mugilnimbus/Venusta](https://github.com/mugilnimbus/Venusta) |
| On-device AI app | Nimbus AI |
| Nimbus AI repository | [mugilnimbus/Nimbus_Mobile_AI_Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime), unchanged |
| Names that do not change | Android IDs `com.venusta.app` and `com.nimbus.ai.runtime`, the contract package `com.nimbus.mobile:nimbus-ai-contract`, Kotlin packages, the Binder permission |

- GitHub sends old `Nimbus_Finance` links and clone addresses to `Venusta`.
- Android IDs stay, so installed apps update in place and keep their data.

This rename keeps every Android ID, so installed apps update in place. The earlier rename to Venusta (ADR 0008) changed the app ID and needed a fresh install; the two records describe different renames.
