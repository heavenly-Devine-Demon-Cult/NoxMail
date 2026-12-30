package com.noxmail.data.preferences

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Minimal string store abstraction so [SecurePreferences] can be unit-tested off-device. */
interface KeyValueStore {
    fun getString(key: String): String?
    fun putString(key: String, value: String)
    fun remove(key: String)
}

class SharedPreferencesKeyValueStore(private val prefs: SharedPreferences) : KeyValueStore {
    override fun getString(key: String): String? = prefs.getString(key, null)
    override fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }
}

/** Symmetric encryption facade. The production implementation is backed by the Android Keystore. */
interface SecretCipher {
    fun encrypt(plainText: String): String

    /** Returns `null` when the value cannot be decrypted (corrupted data, rotated keystore key, ...). */
    fun decrypt(cipherText: String): String?
}

/**
 * AES-256-GCM cipher whose key never leaves the Android Keystore.
 *
 * The stored value is `base64(iv):base64(ciphertext)`. GCM authenticates the ciphertext, so any
 * tampering with the preferences file is detected and treated as "no key".
 *
 * Note: Keystore-backed encryption protects the API key at rest against offline extraction from
 * backups or a rooted file copy. It does not make the key unreachable to malware running with this
 * app's privileges on a compromised device.
 */
class KeystoreSecretCipher(
    private val alias: String = DEFAULT_ALIAS,
) : SecretCipher {

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return generator.generateKey()
    }

    override fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(iv, Base64.NO_WRAP) + SEPARATOR + Base64.encodeToString(cipherText, Base64.NO_WRAP)
    }

    override fun decrypt(cipherText: String): String? {
        return try {
            val parts = cipherText.split(SEPARATOR)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        } catch (e: GeneralSecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: IOException) {
            null
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_ALIAS = "noxmail.api_key.v1"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_SIZE_BITS = 256
        const val GCM_TAG_BITS = 128
        const val SEPARATOR = ":"
    }
}

/**
 * Stores the NoxFake API key encrypted at rest.
 *
 * The plain key is cached in memory only after being decrypted once, and is never written anywhere
 * else, logged, or included in backups (`android:allowBackup="false"`).
 */
class SecurePreferences(
    private val store: KeyValueStore,
    private val cipher: SecretCipher,
) {
    private var cachedKey: String? = null
    private var loaded: Boolean = false

    @Synchronized
    fun saveApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        val encrypted = cipher.encrypt(trimmed)
        store.putString(KEY_API_KEY, encrypted)
        cachedKey = trimmed
        loaded = true
    }

    @Synchronized
    fun getApiKey(): String? {
        if (loaded) return cachedKey
        val stored = store.getString(KEY_API_KEY)
        val decrypted = stored?.let { runCatching { cipher.decrypt(it) }.getOrNull() }
            ?.takeIf { it.isNotBlank() }
        if (stored != null && decrypted == null) {
            // Undecryptable value (e.g. Keystore key was invalidated): drop it rather than fail forever.
            store.remove(KEY_API_KEY)
        }
        cachedKey = decrypted
        loaded = true
        return decrypted
    }

    @Synchronized
    fun hasApiKey(): Boolean = getApiKey() != null

    @Synchronized
    fun clearApiKey() {
        store.remove(KEY_API_KEY)
        cachedKey = null
        loaded = true
    }

    companion object {
        const val PREFS_NAME = "noxmail_secure"
        private const val KEY_API_KEY = "api_key_encrypted"

        fun create(context: Context): SecurePreferences {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            return SecurePreferences(
                store = SharedPreferencesKeyValueStore(prefs),
                cipher = KeystoreSecretCipher(),
            )
        }
    }
}
