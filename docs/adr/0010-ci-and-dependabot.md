# ADR 0010: Checks run on GitHub, and Dependabot raises updates

| Field | Value |
|---|---|
| Status | Accepted |
| Version | Unreleased |
| Requirements | BASE-08, R-17 |
| Recovered from | Owner instruction to close the workflow gaps, which named CI and Dependabot |

## Context

| Force | Detail |
|---|---|
| Problem | Checks ran only on the owner's computer, and never on Windows. No dependency alerts existed |
| Constraint | ADR 0003 allowed no GitHub automation without the owner's explicit approval. The owner gave it |
| Constraint | The Android build needs the Nimbus AI contract from the second repository |

## Decision

A GitHub Actions workflow runs `scripts/setup.py` and `scripts/check.py` on Linux and Windows when the owner starts it; a push never starts it. Dependabot opens pull requests for Gradle, GitHub Actions and Docker updates. Nothing publishes, signs or deploys. Supersedes ADR 0003.

## Alternatives

| Option | Rejected because |
|---|---|
| Keep checks local only (ADR 0003) | The owner asked to close this gap |
| A release workflow that publishes APKs | Publishing still needs a release key and the owner's approval (Issue #2) |

## Consequences

| Effect | Detail |
|---|---|
| ✅ Benefit | One click runs the same checks as `uv run scripts/check.py` on clean Linux and Windows machines |
| ✅ Benefit | Dependency and image updates arrive as reviewable pull requests |
| ⚠️ Cost | The workflow checks out Nimbus_Mobile_AI_Runtime to build the contract; a broken contract there fails Venusta's CI |
| ⚠️ Cost | A run is not automatic: the owner starts it before each release |
| ⚠️ Cost | Dependabot updates must still pass dependency verification (`gradle/verification-metadata.xml`) before they merge |
