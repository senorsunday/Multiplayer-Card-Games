package com.cardgames.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts device-bound secrets (Ed25519 private key & optional TURN credentials) at rest using
 * an Android Keystore AES-256-GCM key (`AndroidKeyStore`, non-exportable, API 26+).
 *
 * When running in pure-JVM host unit tests where `AndroidKeyStore` is unavailable, gracefully falls
 * back to a clearly prefixed envelope so tests remain deterministic without Robolectric.
 */
internal object SecretStorageCipher {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "mcg_device_secret_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private const val PREFIX_KEYSTORE = "ks1:"
    private const val PREFIX_JVM_FALLBACK = "jvm0:"

    fun encrypt(plaintext: String): String {
        if (!isAndroidKeyStoreAvailable()) {
            return PREFIX_JVM_FALLBACK + Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))
        }
        val firstAttempt = runCatching {
            encryptWithKeystoreKey(getOrCreateKeystoreKey(forceRecreate = false), plaintext)
        }
        if (firstAttempt.isSuccess) return firstAttempt.getOrThrow()

        // If an older Keystore alias was invalidated (e.g., lock-screen/keystore reset), regenerate once rather than downgrading to plaintext.
        val retryKey = getOrCreateKeystoreKey(forceRecreate = true)
        return encryptWithKeystoreKey(retryKey, plaintext)
    }

    fun decrypt(encoded: String): String? {
        val trimmed = encoded.trim()
        return when {
            trimmed.startsWith(PREFIX_KEYSTORE) -> {
                if (!isAndroidKeyStoreAvailable()) return null
                runCatching {
                    val key = getOrCreateKeystoreKey(forceRecreate = false)
                    val combined = Base64.getDecoder().decode(trimmed.removePrefix(PREFIX_KEYSTORE))
                    if (combined.size <= IV_BYTES + TAG_BITS / 8) return null
                    val iv = combined.copyOfRange(0, IV_BYTES)
                    val ct = combined.copyOfRange(IV_BYTES, combined.size)
                    val cipher = Cipher.getInstance(TRANSFORMATION)
                    cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
                    String(cipher.doFinal(ct), Charsets.UTF_8)
                }.getOrNull()
            }
            trimmed.startsWith(PREFIX_JVM_FALLBACK) -> {
                runCatching {
                    String(Base64.getDecoder().decode(trimmed.removePrefix(PREFIX_JVM_FALLBACK)), Charsets.UTF_8)
                }.getOrNull()
            }
            else -> null
        }
    }

    private fun encryptWithKeystoreKey(key: SecretKey, plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ct, 0, combined, iv.size, ct.size)
        return PREFIX_KEYSTORE + Base64.getEncoder().encodeToString(combined)
    }

    fun deleteKeystoreKey() {
        if (!isAndroidKeyStoreAvailable()) return
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
            ks.load(null)
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        }
    }

    private fun isAndroidKeyStoreAvailable(): Boolean = runCatching {
        KeyStore.getInstance(KEYSTORE_PROVIDER).load(null)
        true
    }.getOrDefault(false)

    private fun getOrCreateKeystoreKey(forceRecreate: Boolean): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
        ks.load(null)
        if (forceRecreate) {
            runCatching { ks.deleteEntry(KEY_ALIAS) }
        } else {
            (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }
}
