# Venusta docs

| Page | Holds |
|---|---|
| [Self-hosting guide](SELF_HOSTING.md) | Server setup, phone login, server AI, backups, troubleshooting |
| [Finance features](FINANCE_FEATURES.md) | Features, how to use them, metric definitions |
| [Requirements](REQUIREMENTS.md) | What the product must do, with requirement IDs |
| [Architecture](ARCHITECTURE.md) | Main parts, main journey, runtime, test strategy |
| [API](API.md) | Server HTTP operations and who may call them |
| [Security policy](SECURITY.md) | How to report a vulnerability |
| [Decision records](adr/README.md) | One record for each major decision |
| [High-level architecture](project/HIGH_LEVEL_ARCHITECTURE.md) | Layers and boundaries in detail |
| [Implementation map](project/LOW_LEVEL_ARCHITECTURE.md) | Where each part lives in the code |
| [Architecture model](architecture/index.html) | Every part, line, journey and data item; open `index.html` in a browser ([how to read it](architecture/README.md)) |
| [Detailed architecture](architecture/DETAIL_INDEX.md) | Data, AI, security and flow diagrams |

Nimbus AI and its Binder contract are documented in [Nimbus_Mobile_AI_Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime/blob/main/docs/AI_RUNTIME.md).

The normalized storage design is a future migration target, not the deployed store. Keep compatibility readers, Room schemas, migrations and test fixtures until an approved migration replaces them.
