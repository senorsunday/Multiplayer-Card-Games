@file:OptIn(ExperimentalMultiplatform::class)

package com.cardgames.core.platform

/**
 * Platform seams that let `:core` compile for both the JVM (Android, tests) and WebAssembly
 * (the GitHub Pages build). On the JVM every declaration maps straight onto the JDK class it
 * replaced, so Android behaviour and wire formats are unchanged (see docs/adr/0002).
 */

/** Arbitrary-precision signed integer with the subset of `java.math.BigInteger` used by the crypto code. */
expect class BigInteger : Comparable<BigInteger> {
    constructor(value: String)
    constructor(value: String, radix: Int)
    constructor(signum: Int, magnitude: ByteArray)

    fun add(other: BigInteger): BigInteger
    fun subtract(other: BigInteger): BigInteger
    fun multiply(other: BigInteger): BigInteger
    fun mod(modulus: BigInteger): BigInteger
    fun modPow(exponent: BigInteger, modulus: BigInteger): BigInteger
    fun modInverse(modulus: BigInteger): BigInteger
    fun testBit(n: Int): Boolean
    fun shiftLeft(n: Int): BigInteger
    fun shiftRight(n: Int): BigInteger
    fun and(other: BigInteger): BigInteger
    fun signum(): Int
    fun bitLength(): Int
    fun toByteArray(): ByteArray
    fun toString(radix: Int): String
    override fun compareTo(other: BigInteger): Int
}

expect fun bigIntegerOf(value: Long): BigInteger

/** Uniformly random non-negative integer below 2^[numBits], like `BigInteger(numBits, rng)`. */
expect fun randomBigInteger(numBits: Int, rng: SecureRandom): BigInteger

expect fun BigInteger.toIntValue(): Int

expect fun BigInteger.toLongValue(): Long

/** Cryptographically strong random source (`java.security.SecureRandom` on the JVM). */
expect class SecureRandom() {
    fun nextBytes(bytes: ByteArray)
    fun nextInt(bound: Int): Int
    fun nextLong(): Long
}

/** SHA-2 digests (JDK `MessageDigest` on the JVM, [Sha2] elsewhere). */
expect object Digests {
    fun sha256(input: ByteArray): ByteArray
    fun sha512(input: ByteArray): ByteArray
}

/** Raw (headerless) DEFLATE, byte-compatible with `java.util.zip.Deflater(level, nowrap = true)`. */
expect object RawDeflate {
    fun deflate(input: ByteArray): ByteArray
    fun inflate(input: ByteArray, maxOutputBytes: Int): ByteArray
}

/** Unicode canonical decomposition (NFD), used to fold diacritics for search. */
expect fun normalizeNfd(input: String): String

/**
 * Locale-aware `String.format`. The JVM uses the JDK formatter; other targets use [MiniFormat],
 * which supports the `%s`, `%d`, `%n$s`, `%n$d` and `%%` specifiers that the catalog bundles use.
 */
expect fun formatLocalized(languageTag: String, pattern: String, args: Array<out Any?>): String

/** BCP-47 tag of the device or browser language. */
expect fun systemLanguageTag(): String

expect fun currentTimeMillis(): Long

/** Reads a bundled `:core` resource such as `catalog/i18n/en.json`, or null when missing. */
expect fun readCoreResource(path: String): String?

/** Maps to `kotlin.jvm.Synchronized` on the JVM; single-threaded targets need no lock. */
@OptionalExpectation
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER)
expect annotation class Synchronized()

/** Constant-time comparison, like `MessageDigest.isEqual`. */
fun constantTimeEquals(a: ByteArray?, b: ByteArray?): Boolean {
    if (a === b) return true
    if (a == null || b == null) return false
    if (a.size != b.size) return false
    var diff = 0
    for (i in a.indices) diff = diff or (a[i].toInt() xor b[i].toInt())
    return diff == 0
}

/** Growable byte buffer standing in for `java.io.ByteArrayOutputStream`. */
class ByteArrayOutputStream(initialCapacity: Int = 32) {
    private var buf = ByteArray(initialCapacity.coerceAtLeast(1))
    private var count = 0

    fun size(): Int = count

    private fun ensure(extra: Int) {
        val need = count + extra
        if (need > buf.size) buf = buf.copyOf(maxOf(need, buf.size * 2))
    }

    fun write(b: Int) {
        ensure(1)
        buf[count++] = b.toByte()
    }

    fun write(bytes: ByteArray) = write(bytes, 0, bytes.size)

    fun write(bytes: ByteArray, offset: Int, length: Int) {
        ensure(length)
        bytes.copyInto(buf, count, offset, offset + length)
        count += length
    }

    fun reset() {
        count = 0
    }

    fun toByteArray(): ByteArray = buf.copyOf(count)
}

/** CRC-32 (IEEE 802.3), identical to `java.util.zip.CRC32`. */
class CRC32 {
    private var crc = 0xFFFFFFFF.toInt()

    fun update(bytes: ByteArray) = update(bytes, 0, bytes.size)

    fun update(bytes: ByteArray, offset: Int, length: Int) {
        var c = crc
        for (i in offset until offset + length) {
            c = TABLE[(c xor bytes[i].toInt()) and 0xFF] xor (c ushr 8)
        }
        crc = c
    }

    fun update(b: Int) = update(byteArrayOf(b.toByte()))

    fun reset() {
        crc = 0xFFFFFFFF.toInt()
    }

    val value: Long get() = (crc.inv().toLong() and 0xFFFFFFFFL)

    private companion object {
        val TABLE = IntArray(256) { n ->
            var c = n
            repeat(8) { c = if (c and 1 != 0) 0xEDB88320.toInt() xor (c ushr 1) else c ushr 1 }
            c
        }
    }
}

/** URL-safe Base64 matching `Base64.getUrlEncoder().withoutPadding()` / `getUrlDecoder()`. */
object Base64Url {
    private val encoder = kotlin.io.encoding.Base64.UrlSafe.withPadding(kotlin.io.encoding.Base64.PaddingOption.ABSENT)
    private val decoder = kotlin.io.encoding.Base64.UrlSafe.withPadding(kotlin.io.encoding.Base64.PaddingOption.ABSENT_OPTIONAL)

    fun encode(bytes: ByteArray): String = encoder.encode(bytes)

    fun decode(text: String): ByteArray = decoder.decode(text)
}

/** `System.arraycopy` for the array types `:core` copies within. */
fun platformArrayCopy(src: IntArray, srcPos: Int, dest: IntArray, destPos: Int, length: Int) {
    src.copyInto(dest, destPos, srcPos, srcPos + length)
}

fun platformArrayCopy(src: ByteArray, srcPos: Int, dest: ByteArray, destPos: Int, length: Int) {
    src.copyInto(dest, destPos, srcPos, srcPos + length)
}

/** Copy of this map iterated in ascending key order, replacing the JVM-only `toSortedMap()`. */
fun <K : Comparable<K>, V> Map<K, V>.toSortedLinkedMap(): Map<K, V> {
    val result = LinkedHashMap<K, V>(size)
    for (k in keys.sorted()) result[k] = getValue(k)
    return result
}

/** Fisher–Yates shuffle drawing from [rng] exactly as `java.util.Collections.shuffle(list, rng)` does. */
fun <T> Iterable<T>.shuffledWith(rng: SecureRandom): List<T> {
    val list = toMutableList()
    for (i in list.size downTo 2) {
        val j = rng.nextInt(i)
        val tmp = list[i - 1]
        list[i - 1] = list[j]
        list[j] = tmp
    }
    return list
}
