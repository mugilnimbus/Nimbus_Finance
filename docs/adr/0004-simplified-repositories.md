# 0004. Simplified repositories and focused source files

| Field | Value |
|---|---|
| Status | Superseded by ADR 0005 for the repositories; the source-file split stays |
| Version | 1.0.0 |
| Recovered from | 65d5db8:docs/project/DECISION_LOG.md |

The current distribution is two private Android source repositories, a public server source repository and a public APK hub with tracked dist downloads. This supersedes earlier private-server and image-only publishing plans. No CI, publisher credentials, SBOM plugin or scripted container audit is configured. Local tests, dependency verification, build tools and server backup/recovery remain.

Finance assistant settings moved into AssistantSettingsCard.kt; Nimbus AI chat/composer/rendering moved into RuntimeChatScreen.kt; server configuration and wire models moved into ServerConfig.kt and Protocol.kt. Financial semantics, persistent schemas and app signing identities are unchanged. Environment loading rejects invalid numeric bounds and empty secret files. Obsolete model/thread environment settings and the duplicate download CLI are removed; model controls stay in the dashboard.

Duplicate setup/GitHub guides were removed in favor of public READMEs. Build helpers no longer copy APKs into a personal OneDrive folder. Verification does not replace existing 1.0.0 APKs, restart services or test against a data-bearing phone.
