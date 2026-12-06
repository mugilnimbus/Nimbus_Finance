# 0003. Owner-directed removal of GitHub automation

| Field | Value |
|---|---|
| Status | Superseded by ADR 0010 |
| Version | 1.0.0 |
| Recovered from | 65d5db8:docs/project/DECISION_LOG.md:81 · the archived maintenance notes |

Removed GitHub publishing/verification/security workflows, dependency-update automation, repository audits and their supporting publishing/test scripts. This supersedes earlier automated-release decisions. Builds and uploads are owner-operated; existing local APK builds, contract sharing, server setup, backup and restore helpers remain. No new automation may be introduced without asking the owner and receiving explicit approval. No recovery copies of the removed automation are retained.
