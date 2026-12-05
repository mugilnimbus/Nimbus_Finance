package com.venusta.app

import com.venusta.app.data.decryptBackup
import com.venusta.app.data.encryptBackup
import com.venusta.app.data.isEncryptedBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class BackupCryptoTest {
    @Test fun encryptedBackupRoundTripsWithoutExposingJson() {
        val raw = "{\"ownerName\":\"You\",\"secret\":\"ledger\"}"
        val encrypted = encryptBackup(raw, "correct horse battery staple")
        assertTrue(isEncryptedBackup(encrypted))
        assertTrue(encrypted.startsWith("VENUSTA-BACKUP-V3"))
        assertTrue(!encrypted.contains("ownerName") && !encrypted.contains("ledger"))
        assertEquals(raw, decryptBackup(encrypted, "correct horse battery staple"))
    }

    @Test(expected = Exception::class)
    fun wrongBackupPasswordCannotDecrypt() {
        val encrypted = encryptBackup("{}", "correct horse battery staple")
        decryptBackup(encrypted, "wrong password")
    }

    @Test(expected = IllegalArgumentException::class)
    fun newBackupRejectsShortPassword() {
        encryptBackup("{}", "short-pass")
    }

    @Test fun legacyVersion3BackupRestoresWithItsAuthenticatedHeader() {
        val raw = "{\"schemaVersion\":3,\"ownerName\":\"Legacy owner\"}"
        val encrypted = legacyBackup(raw, PASSWORD, version = 3)

        assertTrue(isEncryptedBackup(encrypted))
        assertEquals(raw, decryptBackup(encrypted, PASSWORD))
    }

    @Test fun legacyVersion2BackupRemainsRestorable() {
        val raw = "{\"schemaVersion\":2,\"ownerName\":\"Legacy owner\"}"
        val encrypted = legacyBackup(raw, PASSWORD, version = 2)

        assertTrue(isEncryptedBackup(encrypted))
        assertEquals(raw, decryptBackup(encrypted, PASSWORD))
    }

    @Test fun nimbusBackupsFromBeforeTheRenameStillRestore() {
        listOf(3, 2).forEach { version ->
            val raw = "{\"schemaVersion\":$version,\"ownerName\":\"Nimbus owner\"}"
            val encrypted = legacyBackup(raw, PASSWORD, version, name = "NIMBUS")

            assertTrue(isEncryptedBackup(encrypted))
            assertEquals(raw, decryptBackup(encrypted, PASSWORD))
        }
    }

    private fun legacyBackup(raw: String, password: String, version: Int, name: String = "SPACEJUNK"): String {
        val version3 = version == 3
        val header = "$name-BACKUP-V$version\n"
        val salt = ByteArray(if (version3) 32 else 16).also(SecureRandom()::nextBytes)
        val iv = ByteArray(12).also(SecureRandom()::nextBytes)
        val iterations = if (version3) 600_000 else 210_000
        val key = SecretKeySpec(
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec(password.toCharArray(), salt, iterations, 256)).encoded,
            "AES"
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            if (version3) updateAAD(header.toByteArray(Charsets.UTF_8))
        }
        return header + Base64.getEncoder().encodeToString(salt + iv + cipher.doFinal(raw.toByteArray(Charsets.UTF_8)))
    }

    private companion object {
        const val PASSWORD = "correct horse battery staple"
    }
}
