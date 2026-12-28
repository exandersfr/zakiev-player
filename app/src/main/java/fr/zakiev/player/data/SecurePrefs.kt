package fr.zakiev.player.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM wrapper for sensitive SharedPreferences values
 * (Zakiev Bridge PIN, session token, user TMDB API key).
 * Caches decrypted values & Keystore key handle in memory to avoid repeated Binder/TEE IPC on the UI thread.
 */
class SecurePrefs(context: Context, prefsName: String) {

    private val prefs = context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    private val valueCache = ConcurrentHashMap<String, String>()

    fun hasKey(key: String): Boolean {
        val raw = prefs.getString(key, null)
        return !raw.isNullOrEmpty() && raw.startsWith(PREFIX_ENC)
    }

    fun getString(key: String): String {
        valueCache[key]?.let { return it }
        val raw = prefs.getString(key, null)
        if (raw.isNullOrEmpty() || !raw.startsWith(PREFIX_ENC)) {
            valueCache[key] = ""
            return ""
        }
        // Do NOT cache "" if Keystore decryption fails transiently so later calls can retry cleanly
        val decrypted = decrypt(raw.removePrefix(PREFIX_ENC)) ?: return ""
        valueCache[key] = decrypted
        return decrypted
    }

    fun putString(key: String, value: String) {
        if (value.isEmpty()) {
            valueCache[key] = ""
            prefs.edit().remove(key).apply()
            return
        }
        val encrypted = when (val res = encryptChecked(value)) {
            is EncryptResult.Ok -> res.encoded
            is EncryptResult.PermanentlyInvalidated -> {
                // Reset shared Keystore alias ONLY on permanent key invalidation (`SEC-01`),
                // never on transient Binder/TEE failures, and purge orphaned entries in this prefs file.
                resetCorruptedKey()
                prefs.edit().clear().apply()
                valueCache.clear()
                (encryptChecked(value) as? EncryptResult.Ok)?.encoded ?: return
            }
            is EncryptResult.TransientFailure -> return
        }
        valueCache[key] = value
        prefs.edit().putString(key, PREFIX_ENC + encrypted).apply()
    }

    fun remove(key: String) {
        valueCache.remove(key)
        prefs.edit().remove(key).apply()
    }

    fun clear() {
        valueCache.clear()
        prefs.edit().clear().apply()
    }

    private fun getOrCreateKey(): SecretKey? {
        cachedSecretKey?.let { return it }
        return synchronized(keyLock) {
            cachedSecretKey?.let { return@synchronized it }
            runCatching {
                val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
                (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let {
                    cachedSecretKey = it
                    return@runCatching it
                }

                val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
                val spec = KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
                keyGen.init(spec)
                keyGen.generateKey().also { cachedSecretKey = it }
            }.getOrNull()
        }
    }

    private sealed class EncryptResult {
        data class Ok(val encoded: String) : EncryptResult()
        data object PermanentlyInvalidated : EncryptResult()
        data object TransientFailure : EncryptResult()
    }

    private fun isPermanentKeyInvalidation(t: Throwable?): Boolean {
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 6) {
            if (cur is KeyPermanentlyInvalidatedException || cur is UnrecoverableKeyException) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun encryptChecked(plainText: String): EncryptResult {
        return try {
            val key = getOrCreateKey() ?: return EncryptResult.TransientFailure
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            val iv = cipher.iv
            val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + cipherBytes.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
            EncryptResult.Ok(Base64.encodeToString(combined, Base64.NO_WRAP))
        } catch (t: Throwable) {
            if (isPermanentKeyInvalidation(t)) {
                EncryptResult.PermanentlyInvalidated
            } else {
                EncryptResult.TransientFailure
            }
        }
    }

    private fun decrypt(encoded: String): String? = runCatching {
        val key = getOrCreateKey() ?: return@runCatching null
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size < 14) return@runCatching null
        val ivLen = combined[0].toInt() and 0xFF
        if (ivLen != 12 || combined.size <= 1 + ivLen) return@runCatching null
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
        String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }.getOrNull()

    private fun resetCorruptedKey() {
        synchronized(keyLock) {
            cachedSecretKey = null
            runCatching {
                val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
                if (ks.containsAlias(KEY_ALIAS)) {
                    ks.deleteEntry(KEY_ALIAS)
                }
            }
        }
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "zakiev_player_prefs_aes256_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFIX_ENC = "enc_v1:"
        private val keyLock = Any()
        @Volatile
        private var cachedSecretKey: SecretKey? = null
    }
}
