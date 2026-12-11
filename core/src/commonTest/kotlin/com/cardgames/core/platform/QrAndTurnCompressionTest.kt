package com.cardgames.core.platform

import com.cardgames.core.model.QrCodeDecoder
import com.cardgames.core.model.QrCodeEncoder
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Runs on the JVM and in WebAssembly: Base45, DEFLATE with dictionaries, and QR versions 1–40. */
class QrAndTurnCompressionTest {
    @Test
    fun base45MatchesRfc9285Vectors() {
        assertEquals("BB8", Base45.encode("AB".encodeToByteArray()))
        assertEquals("%69 VD92EX0", Base45.encode("Hello!!".encodeToByteArray()))
        assertEquals("UJCLQE7W581", Base45.encode("base-45".encodeToByteArray()))
        assertEquals("ietf!", Base45.decode("QED8WEX0").decodeToString())
        val rnd = Random(7)
        repeat(50) {
            val bytes = ByteArray(rnd.nextInt(0, 300)) { rnd.nextInt().toByte() }
            assertContentEquals(bytes, Base45.decode(Base45.encode(bytes)))
        }
        assertFailsWith<IllegalArgumentException> { Base45.decode("GGW") } // 65535 + 1 overflows
        assertFailsWith<IllegalArgumentException> { Base45.decode("a") }
    }

    @Test
    fun deflateRoundTripsWithAndWithoutDictionary() {
        val rnd = Random(11)
        val samples = listOf(
            ByteArray(0),
            "a".encodeToByteArray(),
            "PLAY:0:H7,PLAY:1:H9,PLAY:2:HQ,".repeat(80).encodeToByteArray(),
            ByteArray(70_000) { (it % 251).toByte() },
            ByteArray(5_000) { rnd.nextInt().toByte() }
        )
        val dict = "trickTaking=true\npassCards=3\nPLAY:0:PLAY:1:".repeat(20).encodeToByteArray()
        for (input in samples) {
            assertContentEquals(input, PureDeflate.inflate(PureDeflate.deflate(input), 1 shl 20))
            val withDict = PureDeflate.deflate(input, dict)
            assertContentEquals(input, PureDeflate.inflate(withDict, 1 shl 20, dict))
        }
        val text = "trickTaking=true\npassCards=3\n".encodeToByteArray()
        assertTrue(PureDeflate.deflate(text, dict).size < PureDeflate.deflate(text).size)
        assertTrue(PureDeflate.deflate(samples[2]).size < samples[2].size / 10)
    }

    @Test
    fun qrEncoderRoundTripsEveryVersionInByteAndAlphanumericModes() {
        val seenVersions = HashSet<Int>()
        fun check(text: String) {
            val m = QrCodeEncoder.encode(text)
            assertEquals(17 + 4 * m.version, m.size)
            assertEquals(text, QrCodeDecoder.decodeMatrix(m), "v${m.version}, ${text.length} chars")
            seenVersions += m.version
        }
        val bytes = "abcdefghijklmnopqrstuvwxyz0123456789-_~!"
        var n = 1
        while (n <= QrCodeEncoder.MAX_BYTE_CAPACITY) {
            check(CharArray(n) { bytes[(it * 7) % bytes.length] }.concatToString())
            n += 1 + n / 40
        }
        check(CharArray(QrCodeEncoder.MAX_BYTE_CAPACITY) { bytes[it % bytes.length] }.concatToString())
        assertEquals((1..40).toSet(), seenVersions)

        seenVersions.clear()
        val alnum = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"
        n = 1
        while (n <= QrCodeEncoder.MAX_ALPHANUMERIC_CAPACITY) {
            check(CharArray(n) { alnum[(it * 11) % alnum.length] }.concatToString())
            n += 1 + n / 40
        }
        check(CharArray(QrCodeEncoder.MAX_ALPHANUMERIC_CAPACITY) { alnum[it % alnum.length] }.concatToString())
        assertTrue(40 in seenVersions)
        assertFailsWith<IllegalArgumentException> {
            QrCodeEncoder.encode(CharArray(QrCodeEncoder.MAX_BYTE_CAPACITY + 1) { 'a' }.concatToString())
        }
    }

    @Test
    fun alphanumericModeIsDenserThanByteMode() {
        val alnum = "MCGT2Q:" + Base45.encode(ByteArray(600) { (it * 31).toByte() })
        val asBytes = alnum.lowercase()
        assertTrue(QrCodeEncoder.encode(alnum).version < QrCodeEncoder.encode(asBytes).version)
    }
}
