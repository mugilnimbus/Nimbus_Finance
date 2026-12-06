# ADR 0005: Backups are encrypted with a secret kept apart from the data

| Field | Value |
|---|---|
| Status | Accepted |
| Version | 1.0.0 |
| Requirements | US-012, US-017, US-018, NFR-004 |
| Recovered from | `android/app/src/main/java/com/venusta/app/data/BackupCrypto.kt`, `server/infrastructure/backup/backup.sh`, `server/scripts/venusta.py` (`ensure_secrets`, `restore`) |

## Context

| Force | Detail |
|---|---|
| Problem | A backup file leaves the device: a cloud drive, another computer, a shared folder |
| Constraint | Anyone who gets the file must not be able to read the finances |
| Constraint | A backup is useful only if it is known to restore |
| Constraint | Older backup files must still restore after a format change |

## Decision

| Backup | Encryption | Check before it counts |
|---|---|---|
| Phone (`VENUSTA-BACKUP-V3`) | AES-256-GCM. The key comes from the user's password through PBKDF2-HMAC-SHA256, 600,000 iterations, 32-byte random salt. The header is authenticated. The password has 12 characters or more and is never stored | A wrong password fails to decrypt (`BackupCryptoTest`) |
| Server (`venusta-*.dump.gpg`) | `pg_dump`, then GnuPG symmetric AES-256 with OCB authenticated encryption. The passphrase is a random 32-byte file in `.secrets/`, made by setup | Decrypted and listed by `pg_restore`, then a `.sha256` and a `.verified` file are written. Kept 30 days |

Older formats still restore: phone V2 (PBKDF2 210,000 iterations) and the Nimbus-named headers; server `.dump.gz.enc` (OpenSSL) in the restore drill. A live restore saves a safety backup first and replaces the database in one transaction (US-018).

## Alternatives

| Option | Rejected because |
|---|---|
| Unencrypted backups on a private drive | A copied or synced file would expose every record |
| Phone backup key in the Android Keystore | The key cannot leave the phone, so a new phone could not restore |
| Not recorded | No source names another server backup tool |

## Consequences

| Effect | Detail |
|---|---|
| ✅ Benefit | A backup file alone reveals nothing; a bad backup is never marked verified |
| ⚠️ Cost | A lost phone backup password or server passphrase makes those backups unusable. Nobody can recover them |
| ⚠️ Cost | Server backups sit on the same disk as the database until the owner runs `copy-backup` |
| ⚠️ Cost | Server backups do not hold phone-only records, local chat, models or the Tailscale identity |
