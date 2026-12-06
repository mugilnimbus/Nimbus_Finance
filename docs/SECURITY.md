# Security policy

Venusta is an open-source, self-hosted Android finance application. Do not open a public issue containing financial data, usernames, invitation codes, access or refresh tokens, administrator keys, backup passphrases, Tailscale credentials, screenshots, APK signing material, or database/backup files.

Report a suspected vulnerability privately through GitHub's **Security → Report a vulnerability** flow for this repository. Include the affected version, component, reproduction steps, impact, and a redacted proof. Rotate any credential that may have been exposed before sharing diagnostic output.

Supported security fixes target the current source release and current server schema. Direct-install APK users should upgrade both Finance and Nimbus AI together when a release pair is published. Server owners should retain a verified encrypted backup and complete a restore drill before deploying a security update.

Review proposed source changes and release attachments manually before sharing. CI starts only by hand and no publishing workflow is configured (requirement R-17 in [REQUIREMENTS.md](REQUIREMENTS.md)). The security requirements and their status are in [REQUIREMENTS.md](REQUIREMENTS.md); the network and session design is in [ADR 0013](adr/0013-private-network-and-token-sessions.md).
