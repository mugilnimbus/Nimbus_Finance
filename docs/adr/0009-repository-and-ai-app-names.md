# 0009. GitHub repository Venusta and the Nimbus AI app

| Field | Value |
|---|---|
| Status | Accepted |
| Version | Unreleased |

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
