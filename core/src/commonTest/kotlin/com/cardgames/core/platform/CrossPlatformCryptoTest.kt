package com.cardgames.core.platform

import com.cardgames.core.crypto.CardCryptoGroup
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.crypto.hexToBytes
import com.cardgames.core.crypto.toHex
import com.cardgames.core.protocol.CompactCompression
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Runs on the JVM and in WebAssembly so both builds stay wire-compatible. */
class CrossPlatformCryptoTest {
    @Test
    fun ed25519MatchesRfc8032TestVector1() {
        val seed = "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60".hexToBytes()
        val publicKey = Ed25519.derivePublicKey(seed)
        assertEquals("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a", publicKey.toHex())
        val signature = Ed25519.sign(ByteArray(0), seed)
        assertEquals(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b",
            signature.toHex()
        )
        assertTrue(Ed25519.verify(ByteArray(0), signature, publicKey))
    }

    @Test
    fun privateShufflingRoundTrips() {
        val card = CardCryptoGroup.mapCardIdToGroupElement("deal-1", 7)
        val e = CardCryptoGroup.randomExponent()
        val locked = CardCryptoGroup.encrypt(card, e)
        assertEquals(card, CardCryptoGroup.encrypt(locked, CardCryptoGroup.invertExponent(e)))
    }

    @Test
    fun bigIntegerByteEncodingMatchesJavaSemantics() {
        assertContentEquals(byteArrayOf(0), bigIntegerOf(0).toByteArray())
        assertContentEquals(byteArrayOf(0, -128), bigIntegerOf(128).toByteArray())
        assertContentEquals(byteArrayOf(-1), bigIntegerOf(-1).toByteArray())
        assertContentEquals(byteArrayOf(-128), bigIntegerOf(-128).toByteArray())
        assertContentEquals(byteArrayOf(-1, 127), bigIntegerOf(-129).toByteArray())
        assertEquals("ff", BigInteger(1, byteArrayOf(-1)).toString(16))
        assertEquals(bigIntegerOf(3), bigIntegerOf(10).mod(bigIntegerOf(7)))
        assertEquals(bigIntegerOf(4), bigIntegerOf(-3).mod(bigIntegerOf(7)))
        assertEquals(bigIntegerOf(5), bigIntegerOf(3).modInverse(bigIntegerOf(7)))
        assertEquals(255, BigInteger("ff", 16).toIntValue())
    }

    @Test
    fun compactCompressionRoundTrips() {
        val text = "MCGT1 turn sync payload ".repeat(30).encodeToByteArray()
        assertContentEquals(text, CompactCompression.decompress(CompactCompression.compressSmallest(text)))
    }
}
