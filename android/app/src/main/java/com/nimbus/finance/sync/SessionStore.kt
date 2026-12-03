package com.nimbus.finance.sync

import android.annotation.SuppressLint
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.nimbus.finance.data.TokenResponse
import com.nimbus.finance.data.UserResponse
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class StoredSession(
    val accessToken: String,
    val refreshToken: String,
    val user: UserResponse
)

@SuppressLint("ApplySharedPref") // Token rotation must be durable before the replacement token is used.
class SessionStore(context: Context) {
    private val preferences = context.getSharedPreferences("nimbus_secure_session", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    var serverUrl: String
        get() = preferences.getString(KEY_SERVER_URL, "") ?: ""
        set(value) { preferences.edit().putString(KEY_SERVER_URL, normalizeUrl(value)).apply() }

    fun load(): StoredSession? {
        val encoded = preferences.getString(KEY_SESSION, null) ?: return null
        return runCatching {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            val ivLength = bytes.first().toInt()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(1, 1 + ivLength)))
            json.decodeFromString<StoredSession>(cipher.doFinal(bytes.copyOfRange(1 + ivLength, bytes.size)).decodeToString())
        }.getOrNull()
    }

    fun save(response: TokenResponse) = save(StoredSession(response.accessToken, response.refreshToken, response.user))

    fun save(session: StoredSession) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(json.encodeToString(session).encodeToByteArray())
        val packed = byteArrayOf(cipher.iv.size.toByte()) + cipher.iv + encrypted
        preferences.edit().putString(KEY_SESSION, Base64.encodeToString(packed, Base64.NO_WRAP)).commit()
    }

    fun clearSession() { preferences.edit().remove(KEY_SESSION).commit() }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
            generateKey()
        }
    }

    private fun normalizeUrl(value: String) = value.trim().trimEnd('/')

    private companion object {
        const val KEY_SERVER_URL = "server_url"
        const val KEY_SESSION = "encrypted_session"
        const val KEY_ALIAS = "nimbus_finance_session_v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
