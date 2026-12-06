# 0002. Private sources, single public install hub

| Field | Value |
|---|---|
| Status | Superseded by ADR 0005 |
| Version | 1.0.0 |
| Recovered from | 65d5db8:docs/project/DECISION_LOG.md |

The owner selected mugilnimbus/Venusta as the only public repository. All three source repositories remain private. Public artifacts are APKs and an image-only server installation bundle, with user instructions in README and SVG architecture diagrams. Personal project references remain private and must never cross the release boundary. Publishing is a deliberate workflow with signing/digest checks and draft approval, not copying source or pushing automatically.
