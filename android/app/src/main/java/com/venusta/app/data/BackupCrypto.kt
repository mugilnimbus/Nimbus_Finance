package com.venusta.app.data

import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private const val BACKUP_HEADER_V3 = "VENUSTA-BACKUP-V3\n"
// Older app names. Their backups still restore; new backups always use the Venusta header.
private const val NIMBUS_BACKUP_HEADER_V2 = "NIMBUS-BACKUP-V2\n"
private const val NIMBUS_BACKUP_HEADER_V3 = "NIMBUS-BACKUP-V3\n"
private const val LEGACY_BACKUP_HEADER_V2 = "SPACEJUNK-BACKUP-V2\n"
private const val LEGACY_BACKUP_HEADER_V3 = "SPACEJUNK-BACKUP-V3\n"
private const val BACKUP_ITERATIONS_V2 = 210_000
private const val BACKUP_ITERATIONS_V3 = 600_000

private data class BackupFormat(
    val header: String,
    val saltSize: Int,
    val iterations: Int,
    val authenticatesHeader: Boolean
)

private val supportedBackupFormats = listOf(
    BackupFormat(BACKUP_HEADER_V3, saltSize = 32, iterations = BACKUP_ITERATIONS_V3, authenticatesHeader = true),
    BackupFormat(NIMBUS_BACKUP_HEADER_V3, saltSize = 32, iterations = BACKUP_ITERATIONS_V3, authenticatesHeader = true),
    BackupFormat(NIMBUS_BACKUP_HEADER_V2, saltSize = 16, iterations = BACKUP_ITERATIONS_V2, authenticatesHeader = false),
    BackupFormat(LEGACY_BACKUP_HEADER_V3, saltSize = 32, iterations = BACKUP_ITERATIONS_V3, authenticatesHeader = true),
    BackupFormat(LEGACY_BACKUP_HEADER_V2, saltSize = 16, iterations = BACKUP_ITERATIONS_V2, authenticatesHeader = false)
)

private fun backupFormat(raw: String): BackupFormat? = supportedBackupFormats.firstOrNull { raw.startsWith(it.header) }

fun isEncryptedBackup(raw: String): Boolean = backupFormat(raw) != null

fun encryptBackup(rawJson: String, password: String): String {
    require(password.length >= 12) { "Use at least 12 characters for the backup password" }
    val salt = ByteArray(32).also(SecureRandom()::nextBytes)
    val iv = ByteArray(12).also(SecureRandom()::nextBytes)
    val key = deriveBackupKey(password, salt, BACKUP_ITERATIONS_V3)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        updateAAD(BACKUP_HEADER_V3.toByteArray(Charsets.UTF_8))
    }
    return BACKUP_HEADER_V3 + Base64.getEncoder().encodeToString(salt + iv + cipher.doFinal(rawJson.toByteArray(Charsets.UTF_8)))
}

fun decryptBackup(raw: String, password: String): String {
    val format = requireNotNull(backupFormat(raw)) { "This is not a supported encrypted Venusta backup" }
    val packed = Base64.getDecoder().decode(raw.removePrefix(format.header).trim())
    require(packed.size > format.saltSize + 12) { "The backup file is incomplete" }
    val salt = packed.copyOfRange(0, format.saltSize)
    val iv = packed.copyOfRange(format.saltSize, format.saltSize + 12)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(Cipher.DECRYPT_MODE, deriveBackupKey(password, salt, format.iterations), GCMParameterSpec(128, iv))
        if (format.authenticatesHeader) updateAAD(format.header.toByteArray(Charsets.UTF_8))
    }
    return cipher.doFinal(packed.copyOfRange(format.saltSize + 12, packed.size)).toString(Charsets.UTF_8)
}

private fun deriveBackupKey(password: String, salt: ByteArray, iterations: Int) = SecretKeySpec(
    SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded,
    "AES"
)
