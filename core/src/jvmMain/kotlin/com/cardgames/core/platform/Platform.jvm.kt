package com.cardgames.core.platform

import java.io.ByteArrayOutputStream as JdkByteArrayOutputStream
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.Inflater

actual typealias BigInteger = java.math.BigInteger

actual fun bigIntegerOf(value: Long): BigInteger = java.math.BigInteger.valueOf(value)

actual fun randomBigInteger(numBits: Int, rng: SecureRandom): BigInteger = java.math.BigInteger(numBits, rng)

actual fun BigInteger.toIntValue(): Int = toInt()

actual fun BigInteger.toLongValue(): Long = toLong()

actual typealias SecureRandom = java.security.SecureRandom

actual object Digests {
    actual fun sha256(input: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(input)

    actual fun sha512(input: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(input)
}

actual object RawDeflate {
    actual fun deflate(input: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.BEST_COMPRESSION, true)
        return try {
            deflater.setInput(input)
            deflater.finish()
            val out = JdkByteArrayOutputStream(input.size)
            val buf = ByteArray(1024)
            while (!deflater.finished()) {
                val n = deflater.deflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
            }
            out.toByteArray()
        } finally {
            deflater.end()
        }
    }

    actual fun inflate(input: ByteArray, maxOutputBytes: Int): ByteArray {
        require(maxOutputBytes > 0) { "maxOutputBytes must be positive" }
        val inflater = Inflater(true)
        return try {
            inflater.setInput(input)
            val initialCapacity = minOf(input.size.toLong() * 3L, maxOutputBytes.toLong()).toInt().coerceAtLeast(16)
            val out = JdkByteArrayOutputStream(initialCapacity)
            val buf = ByteArray(1024)
            var total = 0
            while (!inflater.finished()) {
                val n = inflater.inflate(buf)
                if (n <= 0) {
                    if (inflater.needsInput() || inflater.needsDictionary()) break
                    continue
                }
                total += n
                require(total <= maxOutputBytes) { "Inflated payload exceeds $maxOutputBytes bytes" }
                out.write(buf, 0, n)
            }
            require(inflater.finished()) { "Truncated or malformed deflate stream" }
            out.toByteArray()
        } finally {
            inflater.end()
        }
    }
}

actual fun normalizeNfd(input: String): String = Normalizer.normalize(input, Normalizer.Form.NFD)

actual fun formatLocalized(languageTag: String, pattern: String, args: Array<out Any?>): String =
    String.format(Locale.forLanguageTag(languageTag), pattern, *args)

actual fun systemLanguageTag(): String = Locale.getDefault().toLanguageTag()

actual fun currentTimeMillis(): Long = System.currentTimeMillis()

private object ResourceAnchor

actual fun readCoreResource(path: String): String? {
    val stream = ResourceAnchor::class.java.classLoader?.getResourceAsStream(path)
        ?: Thread.currentThread().contextClassLoader?.getResourceAsStream(path)
        ?: return null
    return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
}

actual typealias Synchronized = kotlin.jvm.Synchronized
