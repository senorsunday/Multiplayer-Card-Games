package com.cardgames.core.platform

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.Inflater
import kotlin.random.Random

/**
 * The browser build swaps JDK classes for pure-Kotlin code. These tests pin that code to the JDK
 * output so Android and web players keep exchanging byte-identical codes.
 */
class PortablePrimitivesTest {
    private val samples: List<ByteArray> = buildList {
        add(ByteArray(0))
        add("abc".encodeToByteArray())
        add("MCG-CARD-v1:deal-42:17".encodeToByteArray())
        for (len in listOf(55, 56, 63, 64, 111, 112, 127, 128, 129, 1000, 70_000)) {
            add(Random(len).nextBytes(len))
        }
        add(("Hearts ♥ and Spades ♠ " .repeat(400)).encodeToByteArray())
    }

    @Test
    fun sha2MatchesJdk() {
        for (s in samples) {
            assertArrayEquals(MessageDigest.getInstance("SHA-256").digest(s), Sha2.sha256(s))
            assertArrayEquals(MessageDigest.getInstance("SHA-512").digest(s), Sha2.sha512(s))
        }
    }

    @Test
    fun crc32MatchesJdk() {
        for (s in samples) {
            val jdk = java.util.zip.CRC32().apply { update(s) }.value
            assertEquals(jdk, CRC32().apply { update(s) }.value)
        }
    }

    @Test
    fun base64UrlMatchesJdk() {
        for (s in samples.take(8)) {
            val jdk = Base64.getUrlEncoder().withoutPadding().encodeToString(s)
            assertEquals(jdk, Base64Url.encode(s))
            assertArrayEquals(s, Base64Url.decode(jdk))
            assertArrayEquals(s, Base64Url.decode(Base64.getUrlEncoder().encodeToString(s)))
        }
    }

    @Test
    fun pureDeflateIsReadableByJdkInflater() {
        for (s in samples) {
            val packed = PureDeflate.deflate(s)
            val inflater = Inflater(true)
            inflater.setInput(packed)
            try {
                val out = ByteArray(s.size + 16)
                val n = inflater.inflate(out)
                assertTrue("the JDK inflater must reach the end of the stream", inflater.finished())
                assertArrayEquals(s, out.copyOf(n))
            } finally {
                inflater.end()
            }
        }
    }

    @Test
    fun pureInflateReadsJdkDeflaterOutput() {
        for (level in listOf(Deflater.NO_COMPRESSION, Deflater.BEST_SPEED, Deflater.BEST_COMPRESSION)) {
            for (s in samples) {
                val packed = RawDeflate.deflate(s).takeIf { level == Deflater.BEST_COMPRESSION } ?: run {
                    val d = Deflater(level, true)
                    d.setInput(s); d.finish()
                    val buf = ByteArray(s.size * 2 + 64)
                    val n = d.deflate(buf)
                    d.end()
                    buf.copyOf(n)
                }
                assertArrayEquals(s, PureDeflate.inflate(packed, 1 shl 20))
            }
        }
    }

    @Test
    fun miniFormatMatchesJdkForCatalogSpecifiers() {
        val cases = listOf(
            "%s won %d chips" to arrayOf<Any?>("Ana", 12),
            "%2\$s then %1\$s (%3\$d%%)" to arrayOf<Any?>("first", "second", 50),
            "Line%nbreak" to arrayOf<Any?>()
        )
        for ((pattern, args) in cases) {
            assertEquals(String.format(Locale.ROOT, pattern, *args), MiniFormat.format(pattern, args))
        }
    }

    @Test
    fun miniFormatCopiesAMalformedIndexThroughAndKeepsGoing() {
        assertEquals("%2147483648\$q Ana", MiniFormat.format("%2147483648\$q %s", arrayOf<Any?>("Ana")))
        assertEquals("%9999999999\$s Ana", MiniFormat.format("%9999999999\$s %s", arrayOf<Any?>("Ana")))
    }

    @Test
    fun sortedAndShuffledHelpersMatchJdk() {
        val map = mapOf("b" to 2, "a" to 1, "c" to 3)
        assertEquals(map.toSortedMap().toList(), map.toSortedLinkedMap().toList())
        val seed = 99L
        val jdk = (0 until 52).toMutableList().also { java.util.Collections.shuffle(it, java.security.SecureRandom.getInstance("SHA1PRNG").apply { setSeed(seed) }) }
        val ours = (0 until 52).shuffledWith(java.security.SecureRandom.getInstance("SHA1PRNG").apply { setSeed(seed) })
        assertEquals(jdk, ours)
    }
}
