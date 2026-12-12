package com.cardgames.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.Security
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts device-bound secrets (Ed25519 private key & optional TURN credentials) at rest using
 * an Android Keystore AES-256-GCM key (`AndroidKeyStore`, non-exportable, API 26+).
 *
 * When running in pure-JVM host unit tests where `AndroidKeyStore` is absent (non-Android JVM
 * without the `AndroidKeyStore` JCA provider), uses a clearly prefixed test envelope so unit tests
 * remain deterministic without Robolectric. On Android runtimes, Keystore errors always fail closed.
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
        if (isHostJvmWithoutAndroidKeyStore()) {
            return PREFIX_JVM_FALLBACK + Base64.getEncoder().encodeToString(plaintext.toByteArray(Charsets.UTF_8))
        }
        // Fail closed on Android: never downgrade to plaintext/Base64 and never delete an existing
        // alias on a transient Keystore failure while saved ciphertext still depends on it.
        return encryptWithKeystoreKey(getOrCreateKeystoreKey(), plaintext)
    }

    fun decrypt(encoded: String): String? {
        val trimmed = encoded.trim()
        return when {
            trimmed.startsWith(PREFIX_KEYSTORE) -> {
                if (isHostJvmWithoutAndroidKeyStore()) return null
                runCatching {
                    val key = getExistingKeystoreKey() ?: return null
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
                if (!isHostJvmWithoutAndroidKeyStore()) return null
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

    /** Deletes the secrets key; throws when the Keystore can't, so callers don't report a reset that didn't happen. */
    fun deleteKeystoreKey() {
        if (isHostJvmWithoutAndroidKeyStore()) return
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
        ks.load(null)
        if (ks.containsAlias(KEY_ALIAS)) {
            ks.deleteEntry(KEY_ALIAS)
        }
    }

    private fun isAndroidRuntime(): Boolean {
        val vmName = System.getProperty("java.vm.name").orEmpty()
        val vendor = System.getProperty("java.vendor").orEmpty()
        val runtimeName = System.getProperty("java.runtime.name").orEmpty()
        return vmName.contains("Dalvik", ignoreCase = true) ||
            vmName.contains("ART", ignoreCase = true) ||
            vendor.contains("Android", ignoreCase = true) ||
            runtimeName.contains("Android", ignoreCase = true)
    }

    private fun isHostJvmWithoutAndroidKeyStore(): Boolean =
        !isAndroidRuntime() && Security.getProvider(KEYSTORE_PROVIDER) == null

    private fun getExistingKeystoreKey(): SecretKey? {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
        ks.load(null)
        if (!ks.containsAlias(KEY_ALIAS)) return null
        return ks.getKey(KEY_ALIAS, null) as? SecretKey
    }

    private fun getOrCreateKeystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER)
        ks.load(null)
        if (ks.containsAlias(KEY_ALIAS)) {
            return (ks.getKey(KEY_ALIAS, null) as? SecretKey)
                ?: throw IllegalStateException("AndroidKeyStore alias '$KEY_ALIAS' exists but is temporarily unreadable")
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
