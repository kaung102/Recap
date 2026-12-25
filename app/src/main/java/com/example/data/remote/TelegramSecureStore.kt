package com.example.data.remote

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class TelegramCredentials(
    val apiId: Int,
    val apiHash: String,
    val dbEncryptionKey: ByteArray,
)

/**
 * Stores user-provided Telegram API credentials and TDLib database encryption key
 * encrypted with an Android Keystore AES-256-GCM key. Never stores plaintext secrets on disk.
 */
object TelegramSecureStore {
    private const val PREFS_NAME = "tg_secure_prefs"
    private const val KEY_API_ID = "api_id"
    private const val KEY_API_HASH_ENC = "api_hash_enc"
    private const val KEY_DB_KEY_ENC = "db_key_enc"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "recap_studio_tg_aes_key"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plain)
        val combined = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ct, 0, combined, iv.size, ct.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): ByteArray? {
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size <= IV_BYTES) return@runCatching null
            val iv = combined.copyOfRange(0, IV_BYTES)
            val ct = combined.copyOfRange(IV_BYTES, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ct)
        }.getOrNull()
    }

    fun saveCredentials(context: Context, apiId: Int, apiHash: String): TelegramCredentials {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val existingDbKey = prefs.getString(KEY_DB_KEY_ENC, null)?.let { decrypt(it) }
            ?.takeIf { it.size == 32 }
        val dbKey = existingDbKey ?: ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit()
            .putInt(KEY_API_ID, apiId)
            .putString(KEY_API_HASH_ENC, encrypt(apiHash.toByteArray(Charsets.UTF_8)))
            .putString(KEY_DB_KEY_ENC, encrypt(dbKey))
            .apply()
        return TelegramCredentials(apiId = apiId, apiHash = apiHash, dbEncryptionKey = dbKey)
    }

    fun loadCredentials(context: Context): TelegramCredentials? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val apiId = prefs.getInt(KEY_API_ID, 0)
        val hashEnc = prefs.getString(KEY_API_HASH_ENC, null) ?: return null
        val dbKeyEnc = prefs.getString(KEY_DB_KEY_ENC, null) ?: return null
        if (apiId <= 0) return null
        val apiHash = decrypt(hashEnc)?.toString(Charsets.UTF_8)?.takeIf { it.isNotBlank() } ?: return null
        val dbKey = decrypt(dbKeyEnc)?.takeIf { it.size == 32 } ?: return null
        return TelegramCredentials(apiId = apiId, apiHash = apiHash, dbEncryptionKey = dbKey)
    }

    fun hasCredentials(context: Context): Boolean = loadCredentials(context) != null

    fun clearCredentials(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
