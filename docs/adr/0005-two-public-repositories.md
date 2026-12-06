# 0005. Two public repositories

| Field | Value |
|---|---|
| Status | Accepted. Repository names changed by ADR 0009 |
| Version | 1.0.0 |
| Recovered from | 65d5db8:docs/project/DECISION_LOG.md:58 |

**Decision:** Venusta is two public repositories under the Apache-2.0 license.

| Repository | Holds |
|---|---|
| [Venusta](https://github.com/mugilnimbus/Venusta) | Finance Android app (`android/`), personal server (`server/`), docs |
| [Nimbus_Mobile_AI_Runtime](https://github.com/mugilnimbus/Nimbus_Mobile_AI_Runtime) | On-device LLM runtime app and its Binder client contract |

**Reason:** Finance is one product with one release. Nimbus AI is a general on-device LLM server that any app can use, so it has its own design and release cycle.

- This decision supersedes ADR 0004 and ADR 0002.
- Release APKs are GitHub Release files. They are not tracked in git.
- The four earlier repositories are archived with a `-legacy` name or their original name.
