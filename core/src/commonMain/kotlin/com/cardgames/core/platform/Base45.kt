package com.cardgames.core.platform

/**
 * Base45 (RFC 9285): binary to the 45-character QR alphanumeric alphabet. QR codes store that
 * alphabet at 5.5 bits per character, so Base45 text packs bytes into a QR code about 23% more
 * densely than Base64 text, which QR has to store in 8-bit byte mode.
 */
object Base45 {
    const val ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"
    private val INDEX = IntArray(128) { -1 }.also { t -> ALPHABET.forEachIndexed { i, c -> t[c.code] = i } }

    fun encode(bytes: ByteArray): String = buildString((bytes.size + 1) / 2 * 3) {
        var i = 0
        while (i + 1 < bytes.size) {
            var n = ((bytes[i].toInt() and 0xFF) shl 8) or (bytes[i + 1].toInt() and 0xFF)
            append(ALPHABET[n % 45]); n /= 45
            append(ALPHABET[n % 45]); n /= 45
            append(ALPHABET[n])
            i += 2
        }
        if (i < bytes.size) {
            val n = bytes[i].toInt() and 0xFF
            append(ALPHABET[n % 45])
            append(ALPHABET[n / 45])
        }
    }

    fun decode(text: String): ByteArray {
        require(text.length % 3 != 1) { "Invalid Base45 length" }
        val out = ByteArrayOutputStream(text.length / 3 * 2 + 1)
        fun v(c: Char): Int {
            val x = if (c.code < 128) INDEX[c.code] else -1
            require(x >= 0) { "Invalid Base45 character" }
            return x
        }
        var i = 0
        while (i + 2 < text.length) {
            val n = v(text[i]) + v(text[i + 1]) * 45 + v(text[i + 2]) * 45 * 45
            require(n <= 0xFFFF) { "Invalid Base45 group" }
            out.write(n ushr 8)
            out.write(n and 0xFF)
            i += 3
        }
        if (i < text.length) {
            val n = v(text[i]) + v(text[i + 1]) * 45
            require(n <= 0xFF) { "Invalid Base45 group" }
            out.write(n)
        }
        return out.toByteArray()
    }
}
