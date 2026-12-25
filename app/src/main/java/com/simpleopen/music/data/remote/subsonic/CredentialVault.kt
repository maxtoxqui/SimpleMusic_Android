package com.simpleopen.music.data.remote.subsonic

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pure Android Keystore AES/GCM/NoPadding credential vault for Subsonic server passwords.
 *
 * Uses zero third-party crypto or Google Play Services dependencies.
 * Stores AES-256-GCM encrypted ciphertexts in app-private storage keyed by server ID,
 * keeping secrets completely out of the unencrypted Room database.
 */
@Singleton
class CredentialVault private constructor(
    private val keyProvider: SecretKeyProvider,
    private val store: EncryptedCredentialStore,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        keyProvider = AndroidKeystoreKeyProvider(),
        store = SharedPrefsCredentialStore(
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
        ),
    )

    /**
     * Encrypts [plaintext] using AES-256-GCM with a freshly generated IV.
     * Format: `v1:<base64-iv>:<base64-ciphertext-with-tag>`
     */
    fun encrypt(plaintext: String): String {
        val secretKey = keyProvider.getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val encoder = Base64.getEncoder()
        return "$PAYLOAD_VERSION:${encoder.encodeToString(iv)}:${encoder.encodeToString(ciphertext)}"
    }

    /**
     * Decrypts a payload previously produced by [encrypt].
     */
    fun decrypt(encryptedPayload: String): String {
        val parts = encryptedPayload.split(":")
        require(parts.size == 3 && parts[0] == PAYLOAD_VERSION) {
            "Unsupported or corrupted encrypted credential payload"
        }
        val decoder = Base64.getDecoder()
        val iv = decoder.decode(parts[1])
        val ciphertext = decoder.decode(parts[2])

        val secretKey = keyProvider.getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        val plaintextBytes = cipher.doFinal(ciphertext)
        return String(plaintextBytes, Charsets.UTF_8)
    }

    /**
     * Decrypts [encryptedPayload] or returns null if decryption fails or key is unavailable.
     */
    fun decryptOrNull(encryptedPayload: String): String? =
        runCatching { decrypt(encryptedPayload) }.getOrNull()

    /**
     * Encrypts and stores the password for [serverId].
     */
    fun savePassword(serverId: Long, password: String) {
        val encrypted = encrypt(password)
        store.put(serverKey(serverId), encrypted)
    }

    /**
     * Retrieves and decrypts the stored password for [serverId], or null if absent/undecryptable.
     */
    fun getPassword(serverId: Long): String? {
        val encrypted = store.get(serverKey(serverId)) ?: return null
        return decryptOrNull(encrypted)
    }

    /**
     * Removes the stored encrypted password for [serverId].
     */
    fun deletePassword(serverId: Long) {
        store.remove(serverKey(serverId))
    }

    fun hasPassword(serverId: Long): Boolean = store.get(serverKey(serverId)) != null

    /**
     * Encrypts and stores the optional user-supplied Last.fm API key.
     */
    fun saveLastFmApiKey(apiKey: String) {
        val trimmed = apiKey.trim()
        if (trimmed.isEmpty()) {
            store.remove(KEY_LASTFM_API_KEY)
        } else {
            store.put(KEY_LASTFM_API_KEY, encrypt(trimmed))
        }
    }

    /**
     * Retrieves and decrypts the optional Last.fm API key, or null if absent/undecryptable.
     */
    fun getLastFmApiKey(): String? {
        val encrypted = store.get(KEY_LASTFM_API_KEY) ?: return null
        return decryptOrNull(encrypted)?.trim()?.takeIf { it.isNotEmpty() }
    }

    fun deleteLastFmApiKey() {
        store.remove(KEY_LASTFM_API_KEY)
    }

    fun hasLastFmApiKey(): Boolean = store.get(KEY_LASTFM_API_KEY) != null

    private fun serverKey(serverId: Long): String = "server_pw_$serverId"

    fun interface SecretKeyProvider {
        fun getOrCreateKey(): SecretKey
    }

    interface EncryptedCredentialStore {
        fun get(key: String): String?
        fun put(key: String, value: String)
        fun remove(key: String)
    }

    private class SharedPrefsCredentialStore(
        private val prefs: SharedPreferences,
    ) : EncryptedCredentialStore {
        override fun get(key: String): String? = prefs.getString(key, null)

        override fun put(key: String, value: String) {
            prefs.edit().putString(key, value).apply()
        }

        override fun remove(key: String) {
            prefs.edit().remove(key).apply()
        }
    }

    private class InMemoryCredentialStore : EncryptedCredentialStore {
        private val map = ConcurrentHashMap<String, String>()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String) {
            map[key] = value
        }
        override fun remove(key: String) {
            map.remove(key)
        }
    }

    private class AndroidKeystoreKeyProvider : SecretKeyProvider {
        private val lock = Any()

        override fun getOrCreateKey(): SecretKey = synchronized(lock) {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) {
                return existing
            }
            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE,
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_SIZE_BITS)
                .setRandomizedEncryptionRequired(true)
                .build()
            keyGenerator.init(spec)
            keyGenerator.generateKey()
        }
    }

    companion object {
        private const val PREFS_NAME = "simple_music_credential_vault"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "simple_music_subsonic_vault_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PAYLOAD_VERSION = "v1"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val KEY_SIZE_BITS = 256
        private const val KEY_LASTFM_API_KEY = "lastfm_api_key"

        /** Creates a vault backed by an explicit [SecretKeyProvider] and in-memory store (for JVM tests). */
        fun createForTesting(
            keyProvider: SecretKeyProvider,
            store: EncryptedCredentialStore = InMemoryCredentialStore(),
        ): CredentialVault = CredentialVault(keyProvider, store)

        /** Creates an in-memory AES-256-GCM vault for JVM unit tests without Android Keystore. */
        fun createInMemoryForTesting(): CredentialVault {
            val keyGen = KeyGenerator.getInstance("AES").apply { init(KEY_SIZE_BITS) }
            val secretKey = keyGen.generateKey()
            return CredentialVault(SecretKeyProvider { secretKey }, InMemoryCredentialStore())
        }
    }
}
