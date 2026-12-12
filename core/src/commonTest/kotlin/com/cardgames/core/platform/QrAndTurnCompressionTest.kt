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
        assertEquals((1..40).toSet(), seenVersions)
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

    @Test
    fun cameraDecoderCorrectsPerspectiveOnDenseCodes() {
        val text = "MCGT2Q:" + Base45.encode(ByteArray(300) { (it * 37 + 11).toByte() })
        val m = QrCodeEncoder.encode(text)
        assertTrue(m.version >= 10)
        // A phone held below and to one side: the far edge of the code is about a fifth narrower.
        val w = 640
        val corners = doubleArrayOf(49.0, 37.0, 591.0, 49.0, 537.0, 579.0, 116.0, 591.0)
        val inv = solveHomography(corners, doubleArrayOf(0.0, 0.0, 1.0, 0.0, 1.0, 1.0, 0.0, 1.0))
        val quiet = 4
        val total = m.size + 2 * quiet
        val lum = ByteArray(w * w)
        for (y in 0 until w) for (x in 0 until w) {
            val d = inv[6] * x + inv[7] * y + 1
            val u = (inv[0] * x + inv[1] * y + inv[2]) / d
            val v = (inv[3] * x + inv[4] * y + inv[5]) / d
            val mc = kotlin.math.floor(u * total).toInt() - quiet
            val mr = kotlin.math.floor(v * total).toInt() - quiet
            val dark = u in 0.0..1.0 && v in 0.0..1.0 && mr in 0 until m.size && mc in 0 until m.size && m.isDark(mc, mr)
            lum[y * w + x] = if (dark) 20 else 235.toByte()
        }
        assertEquals(text, QrCodeDecoder.decodeGrayscale(lum, w, w))
    }

    private fun solveHomography(src: DoubleArray, dst: DoubleArray): DoubleArray {
        val a = Array(8) { DoubleArray(9) }
        for (i in 0 until 4) {
            val x = src[2 * i]; val y = src[2 * i + 1]; val u = dst[2 * i]; val v = dst[2 * i + 1]
            a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
            a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
        }
        for (c in 0 until 8) {
            var p = c
            for (r in c + 1 until 8) if (kotlin.math.abs(a[r][c]) > kotlin.math.abs(a[p][c])) p = r
            val t = a[c]; a[c] = a[p]; a[p] = t
            for (r in 0 until 8) {
                if (r == c) continue
                val f = a[r][c] / a[c][c]
                for (k in c until 9) a[r][k] -= f * a[c][k]
            }
        }
        return DoubleArray(8) { a[it][8] / a[it][it] }
    }
}
