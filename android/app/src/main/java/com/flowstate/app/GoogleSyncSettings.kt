package com.flowstate.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class GoogleSyncConfig(
    val endpoint: String = "",
    val token: String = "",
    val calendar: String = "FlowState",
    val enabled: Boolean = false,
    val lastSyncAt: Long = 0L
) {
    val configured: Boolean get() = endpoint.startsWith("https://") && token.isNotBlank()
}

/** App-private preferences with endpoint/token encrypted by an Android Keystore AES-GCM key. */
object GoogleSyncSettings {
    // Existing FlowState Apps Script deployment used by the legacy app.
    // The sync token is intentionally never embedded in the APK.
    const val DEFAULT_ENDPOINT = "https://script.google.com/macros/s/AKfycbxF-v0PypnUbO-h9mPWKc5E8LIjJUe2WosWHY2C-Le2j4lpYwtdY1EBE06u0Dh64vP4Yw/exec"
    private const val PREFS = "flowstate-google-sync"
    private const val KEY_ALIAS = "flowstate.google.sync.v1"
    private const val ENDPOINT = "endpoint"
    private const val TOKEN = "token"
    private const val CALENDAR = "calendar"
    private const val ENABLED = "enabled"
    private const val LAST_SYNC = "last_sync"

    fun read(context: Context): GoogleSyncConfig {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return GoogleSyncConfig(
            endpoint = decrypt(prefs.getString(ENDPOINT, null)).ifBlank { DEFAULT_ENDPOINT },
            token = decrypt(prefs.getString(TOKEN, null)),
            calendar = prefs.getString(CALENDAR, "FlowState") ?: "FlowState",
            enabled = prefs.getBoolean(ENABLED, false),
            lastSyncAt = prefs.getLong(LAST_SYNC, 0L)
        )
    }

    fun save(context: Context, endpoint: String, token: String, calendar: String, enabled: Boolean) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(ENDPOINT, encrypt(endpoint.trim()))
            .putString(TOKEN, encrypt(token.trim()))
            .putString(CALENDAR, calendar.trim().ifBlank { "FlowState" })
            .putBoolean(ENABLED, enabled)
            .apply()
    }

    fun setLastSync(context: Context, value: Long) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(LAST_SYNC, value).apply()
    }

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(value: String): String {
        if (value.isEmpty()) return ""
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val payload = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    private fun decrypt(value: String?): String {
        if (value.isNullOrBlank()) return ""
        return runCatching {
            val payload = Base64.decode(value, Base64.NO_WRAP)
            require(payload.size > 12)
            val iv = payload.copyOfRange(0, 12)
            val encrypted = payload.copyOfRange(12, payload.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrDefault("")
    }
}
