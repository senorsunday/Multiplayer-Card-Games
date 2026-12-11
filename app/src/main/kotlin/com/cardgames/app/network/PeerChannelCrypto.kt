package com.cardgames.app.network

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Pure-JVM / Android API 26+ end-to-end encryption helper for peer transport channels.
 * Uses ephemeral ECDH (secp256r1 / P-256) key agreement + AES-256-GCM authenticated encryption
 * so neither a WebSocket relay server nor passive network observers can read or tamper with
 * TableMessage frames.
 */
internal object PeerChannelCrypto {
    private const val CURVE_NAME = "secp256r1"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128

    private val secureRandom = SecureRandom()

    fun generateEphemeralKeyPair(): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(CURVE_NAME), secureRandom)
        return generator.generateKeyPair()
    }

    fun encodePublicKey(keyPair: KeyPair): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(keyPair.public.encoded)

    fun decodePublicKeyBytes(encoded: String): ByteArray =
        Base64.getUrlDecoder().decode(encoded.trim())

    /**
     * Derives a symmetric 256-bit AES key from ECDH shared secret and sorted peer IDs.
     * Both endpoints independently derive the exact same key regardless of who initiated.
     */
    fun deriveSharedAesKey(
        localPrivateKey: PrivateKey,
        remotePublicKeyEncoded: String,
        peerIdA: String,
        peerIdB: String
    ): SecretKey {
        val remotePubBytes = decodePublicKeyBytes(remotePublicKeyEncoded)
        require(remotePubBytes.size in 32..256) { "Invalid ECDH public key length" }
        val remotePubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(remotePubBytes))
        require(remotePubKey is java.security.interfaces.ECPublicKey) { "Expected EC public key" }

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(localPrivateKey)
        agreement.doPhase(remotePubKey, true)
        val rawSecret = agreement.generateSecret()
        var keyBytes: ByteArray? = null
        return try {
            require(rawSecret.isNotEmpty() && rawSecret.any { it != 0.toByte() }) { "Degenerate ECDH shared secret" }

            val (first, second) = if (peerIdA <= peerIdB) peerIdA to peerIdB else peerIdB to peerIdA
            val digest = MessageDigest.getInstance("SHA-256")
            digest.update("MCG-PEER-E2E-V1:".toByteArray(Charsets.UTF_8))
            digest.update(first.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(second.toByteArray(Charsets.UTF_8))
            digest.update(0)
            digest.update(rawSecret)
            keyBytes = digest.digest()
            SecretKeySpec(keyBytes, "AES")
        } finally {
            rawSecret.fill(0)
            keyBytes?.fill(0)
        }
    }

    fun encrypt(key: SecretKey, plaintext: ByteArray, aad: ByteArray): ByteArray {
        val iv = ByteArray(GCM_IV_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return ByteArray(iv.size + ciphertext.size).apply {
            System.arraycopy(iv, 0, this, 0, iv.size)
            System.arraycopy(ciphertext, 0, this, iv.size, ciphertext.size)
        }
    }

    fun decrypt(key: SecretKey, packet: ByteArray, aad: ByteArray): ByteArray {
        // An empty message is just the IV and tag; the cipher still checks the tag.
        require(packet.size >= GCM_IV_BYTES + (GCM_TAG_BITS / 8)) { "Encrypted packet too short" }
        val iv = packet.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = packet.copyOfRange(GCM_IV_BYTES, packet.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
    }

    fun randomNonceHex(bytes: Int = 8): String {
        val buf = ByteArray(bytes)
        secureRandom.nextBytes(buf)
        return buf.joinToString("") { "%02x".format(it) }
    }

    fun isValidEd25519Hex(hex: String): Boolean =
        hex.length == 64 && hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }

    private fun kxTranscriptBytes(
        roomCode: String,
        senderPeerId: String,
        targetPeerId: String,
        senderEphemeralPubEncoded: String
    ): ByteArray =
        "MCG-KX-V1|$roomCode|$senderPeerId|$targetPeerId|$senderEphemeralPubEncoded".toByteArray(Charsets.UTF_8)

    /**
     * Signs an ephemeral ECDH P-256 public key with the sender's persistent Ed25519 identity key,
     * preventing a malicious or compromised relay server from performing a MITM key swap.
     */
    fun signKeyExchange(
        roomCode: String,
        senderPeerId: String,
        targetPeerId: String,
        senderEphemeralPubEncoded: String,
        senderPrivateKeyHex: String
    ): String? {
        if (!isValidEd25519Hex(senderPrivateKeyHex)) return null
        return runCatching {
            val transcript = kxTranscriptBytes(roomCode, senderPeerId, targetPeerId, senderEphemeralPubEncoded)
            val seed = hexToBytes(senderPrivateKeyHex)
            try {
                bytesToHex(com.cardgames.core.crypto.Ed25519.sign(transcript, seed))
            } finally {
                seed.fill(0)
            }
        }.getOrNull()
    }

    /**
     * Verifies a peer's Ed25519 signature over their ephemeral ECDH P-256 public key.
     */
    fun verifyKeyExchange(
        roomCode: String,
        senderPeerId: String,
        targetPeerId: String,
        senderEphemeralPubEncoded: String,
        signatureHex: String
    ): Boolean {
        if (!isValidEd25519Hex(senderPeerId) || signatureHex.length != 128) return false
        return runCatching {
            val transcript = kxTranscriptBytes(roomCode, senderPeerId, targetPeerId, senderEphemeralPubEncoded)
            com.cardgames.core.crypto.Ed25519.verify(
                transcript,
                hexToBytes(signatureHex),
                hexToBytes(senderPeerId)
            )
        }.getOrDefault(false)
    }

    /**
     * Computes a deterministic 6-digit Short Authentication String (`XXX-XXX`) that both peers
     * derive independently from both peer IDs and ephemeral public keys for optional voice/visual verification.
     */
    fun computeSafetyCode(
        peerIdA: String,
        pubKeyA: String,
        peerIdB: String,
        pubKeyB: String
    ): String {
        val (firstId, firstPub, secondId, secondPub) = if (peerIdA <= peerIdB) {
            listOf(peerIdA, pubKeyA, peerIdB, pubKeyB)
        } else {
            listOf(peerIdB, pubKeyB, peerIdA, pubKeyA)
        }
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update("MCG-SAS-V1:".toByteArray(Charsets.UTF_8))
        digest.update(firstId.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(firstPub.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(secondId.toByteArray(Charsets.UTF_8))
        digest.update(0)
        digest.update(secondPub.toByteArray(Charsets.UTF_8))
        val hash = digest.digest()
        val num = (((hash[0].toInt() and 0x7F) shl 24) or
            ((hash[1].toInt() and 0xFF) shl 16) or
            ((hash[2].toInt() and 0xFF) shl 8) or
            (hash[3].toInt() and 0xFF)) % 1_000_000
        // Locale-independent ASCII digits: both peers must compare byte-identical strings.
        val padded = num.toString().padStart(6, '0')
        return "${padded.substring(0, 3)}-${padded.substring(3, 6)}"
    }

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02x".format(it) }
}

