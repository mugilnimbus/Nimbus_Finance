# Nimbus Finance docs

| Page | Holds |
|---|---|
| [Self-hosting guide](SELF_HOSTING.md) | Server setup, phone login, server AI, backups, troubleshooting |
| [Security policy](SECURITY.md) | How to report a vulnerability |
| [Product intent](project/USER_INTENT.md) | What the product must do and why |
| [High-level architecture](project/HIGH_LEVEL_ARCHITECTURE.md) | Main parts and boundaries |
| [Implementation map](project/LOW_LEVEL_ARCHITECTURE.md) | Where each part lives in the code |
| [Decision log](project/DECISION_LOG.md) | Decisions, by version |
| [Finance features](FINANCE_FEATURES.md) | Features and metric definitions |
| [Detailed architecture](architecture/README.md) | Data, AI, security and flow diagrams |

The on-device AI runtime and its Binder contract are documented in [Nimbus_Mobile_AI_Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime/blob/main/docs/AI_RUNTIME.md).

The normalized storage design is a future migration target, not the deployed store. Keep compatibility readers, Room schemas, migrations and test fixtures until an approved migration replaces them.
