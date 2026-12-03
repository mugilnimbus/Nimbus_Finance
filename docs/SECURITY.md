# Security policy

Nimbus Finance is an open-source, self-hosted Android finance application. Do not open a public issue containing financial data, usernames, invitation codes, access or refresh tokens, administrator keys, backup passphrases, Tailscale credentials, screenshots, APK signing material, or database/backup files.

Report a suspected vulnerability privately through GitHub's **Security → Report a vulnerability** flow for this repository. Include the affected version, component, reproduction steps, impact, and a redacted proof. Rotate any credential that may have been exposed before sharing diagnostic output.

Supported security fixes target the current source release and current server schema. Direct-install APK users should upgrade both Finance and AI Runtime together when a release pair is published. Server owners should retain a verified encrypted backup and complete a restore drill before deploying a security update.

Review proposed source changes and release attachments manually before sharing. GitHub audits and publishing automation are not configured. Current implemented controls, scan results, accepted upstream residuals, and uncompleted physical-device/storage-migration gates are recorded in [Security, privacy, recovery, and supply-chain baseline](architecture/SECURITY_PRIVACY_AND_RECOVERY.md).
