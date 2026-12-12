@file:OptIn(ExperimentalWasmJsInterop::class)

package com.cardgames.core.platform

import kotlin.js.ExperimentalWasmJsInterop
import kotlin.js.JsAny

// JS BigInt helpers. Values cross the boundary as opaque references; strings carry them in and out.
@JsFun("(s) => BigInt(s)")
private external fun jsBig(s: String): JsAny

@JsFun("(a) => a.toString()")
private external fun jsBigToString(a: JsAny): String

@JsFun("(a, r) => a.toString(r)")
private external fun jsBigToStringRadix(a: JsAny, r: Int): String

@JsFun("(a, b) => a + b")
private external fun jsAdd(a: JsAny, b: JsAny): JsAny

@JsFun("(a, b) => a - b")
private external fun jsSub(a: JsAny, b: JsAny): JsAny

@JsFun("(a, b) => a * b")
private external fun jsMul(a: JsAny, b: JsAny): JsAny

@JsFun("(a, b) => a & b")
private external fun jsAnd(a: JsAny, b: JsAny): JsAny

@JsFun("(a, m) => { const r = a % m; return r < 0n ? r + m : r; }")
private external fun jsMod(a: JsAny, m: JsAny): JsAny

@JsFun("(a, n) => a << BigInt(n)")
private external fun jsShl(a: JsAny, n: Int): JsAny

@JsFun("(a, n) => a >> BigInt(n)")
private external fun jsShr(a: JsAny, n: Int): JsAny

@JsFun("(a, b) => (a < b ? -1 : (a > b ? 1 : 0))")
private external fun jsCmp(a: JsAny, b: JsAny): Int

@JsFun("(a) => (a < 0n ? -1 : (a > 0n ? 1 : 0))")
private external fun jsSign(a: JsAny): Int

@JsFun("(a) => { if (a < 0n) a = -a - 1n; return a === 0n ? 0 : a.toString(2).length; }")
private external fun jsBitLength(a: JsAny): Int

@JsFun("(a, n) => ((a >> BigInt(n)) & 1n) === 1n")
private external fun jsTestBit(a: JsAny, n: Int): Boolean

@JsFun("(a) => Number(BigInt.asIntN(32, a))")
private external fun jsToInt(a: JsAny): Int

@JsFun("(a) => BigInt.asIntN(64, a).toString()")
private external fun jsToLongString(a: JsAny): String

@JsFun(
    """(m, a) => {
        let r0 = m, r1 = ((a % m) + m) % m, t0 = 0n, t1 = 1n;
        while (r1 !== 0n) { const q = r0 / r1; [r0, r1] = [r1, r0 - q * r1]; [t0, t1] = [t1, t0 - q * t1]; }
        if (r0 !== 1n) return null;
        return ((t0 % m) + m) % m;
    }"""
)
private external fun jsModInverse(m: JsAny, a: JsAny): JsAny?

@JsFun(
    """(b, e, m) => {
        if (m === 1n) return 0n;
        let r = 1n; b = ((b % m) + m) % m;
        while (e > 0n) { if (e & 1n) r = (r * b) % m; e >>= 1n; b = (b * b) % m; }
        return r;
    }"""
)
private external fun jsModPow(b: JsAny, e: JsAny, m: JsAny): JsAny

@JsFun("() => crypto.getRandomValues(new Int32Array(1))[0]")
private external fun jsRandomInt(): Int

@JsFun("(s) => s.normalize('NFD')")
private external fun jsNormalizeNfd(s: String): String

@JsFun("() => (typeof navigator !== 'undefined' && navigator.language) ? navigator.language : 'en'")
private external fun jsLanguage(): String

@JsFun("() => Date.now()")
private external fun jsNow(): Double

actual class BigInteger private constructor(internal val js: JsAny) : Comparable<BigInteger> {
    actual constructor(value: String) : this(parse(value, 10))
    actual constructor(value: String, radix: Int) : this(parse(value, radix))
    actual constructor(signum: Int, magnitude: ByteArray) : this(fromMagnitude(signum, magnitude))

    actual fun add(other: BigInteger): BigInteger = BigInteger(jsAdd(js, other.js))
    actual fun subtract(other: BigInteger): BigInteger = BigInteger(jsSub(js, other.js))
    actual fun multiply(other: BigInteger): BigInteger = BigInteger(jsMul(js, other.js))

    actual fun mod(modulus: BigInteger): BigInteger {
        if (modulus.signum() <= 0) throw ArithmeticException("BigInteger: modulus not positive")
        return BigInteger(jsMod(js, modulus.js))
    }

    actual fun modPow(exponent: BigInteger, modulus: BigInteger): BigInteger {
        if (modulus.signum() <= 0) throw ArithmeticException("BigInteger: modulus not positive")
        return if (exponent.signum() < 0) {
            BigInteger(jsModPow(modInverse(modulus).js, jsSub(jsBig("0"), exponent.js), modulus.js))
        } else {
            BigInteger(jsModPow(js, exponent.js, modulus.js))
        }
    }

    actual fun modInverse(modulus: BigInteger): BigInteger {
        if (modulus.signum() <= 0) throw ArithmeticException("BigInteger: modulus not positive")
        val r = jsModInverse(modulus.js, js) ?: throw ArithmeticException("BigInteger not invertible.")
        return BigInteger(r)
    }

    actual fun testBit(n: Int): Boolean {
        if (n < 0) throw ArithmeticException("Negative bit address")
        return jsTestBit(js, n)
    }

    actual fun shiftLeft(n: Int): BigInteger = if (n >= 0) BigInteger(jsShl(js, n)) else shiftRight(-n)
    actual fun shiftRight(n: Int): BigInteger = if (n >= 0) BigInteger(jsShr(js, n)) else shiftLeft(-n)
    actual fun and(other: BigInteger): BigInteger = BigInteger(jsAnd(js, other.js))
    actual fun signum(): Int = jsSign(js)
    actual fun bitLength(): Int = jsBitLength(js)

    /** Minimal big-endian two's-complement bytes, exactly like `java.math.BigInteger.toByteArray()`. */
    actual fun toByteArray(): ByteArray {
        val len = bitLength() / 8 + 1
        val v = if (signum() < 0) add(BigInteger(jsShl(jsBig("1"), len * 8))) else this
        var hex = jsBigToStringRadix(v.js, 16)
        if (hex.length < len * 2) hex = "0".repeat(len * 2 - hex.length) + hex
        hex = hex.substring(hex.length - len * 2)
        return ByteArray(len) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
    }

    actual fun toString(radix: Int): String = jsBigToStringRadix(js, radix)
    actual override fun compareTo(other: BigInteger): Int = jsCmp(js, other.js)

    override fun toString(): String = jsBigToString(js)
    override fun equals(other: Any?): Boolean = other is BigInteger && jsCmp(js, other.js) == 0
    override fun hashCode(): Int = jsBigToString(js).hashCode()

    internal fun toIntBits(): Int = jsToInt(js)
    internal fun toLongBits(): Long = jsToLongString(js).toLong()

    private companion object {
        fun parse(value: String, radix: Int): JsAny {
            val negative = value.startsWith("-")
            val digits = value.removePrefix("-").removePrefix("+")
            if (digits.isEmpty()) throw NumberFormatException("Zero length BigInteger")
            val prefix = when (radix) {
                10 -> ""
                16 -> "0x"
                2 -> "0b"
                8 -> "0o"
                else -> null
            }
            val magnitude = if (prefix != null) {
                if (!digits.all { it.digitToIntOrNull(radix) != null }) throw NumberFormatException("For input string: \"$value\"")
                jsBig(prefix + digits)
            } else {
                var acc = jsBig("0")
                val r = jsBig(radix.toString())
                for (c in digits) {
                    val d = c.digitToIntOrNull(radix) ?: throw NumberFormatException("For input string: \"$value\"")
                    acc = jsAdd(jsMul(acc, r), jsBig(d.toString()))
                }
                acc
            }
            return if (negative) jsSub(jsBig("0"), magnitude) else magnitude
        }

        fun fromMagnitude(signum: Int, magnitude: ByteArray): JsAny {
            require(signum in -1..1) { "Invalid signum value" }
            if (magnitude.isEmpty()) return jsBig("0")
            val sb = StringBuilder("0x")
            val digits = "0123456789abcdef"
            for (b in magnitude) {
                val v = b.toInt() and 0xFF
                sb.append(digits[v ushr 4]).append(digits[v and 0x0F])
            }
            val m = jsBig(sb.toString())
            if (signum == 0 && jsSign(m) != 0) throw NumberFormatException("signum-magnitude mismatch")
            return if (signum < 0) jsSub(jsBig("0"), m) else m
        }
    }
}

actual fun bigIntegerOf(value: Long): BigInteger = BigInteger(value.toString())

actual fun randomBigInteger(numBits: Int, rng: SecureRandom): BigInteger {
    require(numBits >= 0) { "numBits must be non-negative" }
    if (numBits == 0) return bigIntegerOf(0)
    val bytes = ByteArray((numBits + 7) / 8)
    rng.nextBytes(bytes)
    val excess = bytes.size * 8 - numBits
    bytes[0] = (bytes[0].toInt() and (0xFF ushr excess)).toByte()
    return BigInteger(1, bytes)
}

actual fun BigInteger.toIntValue(): Int = toIntBits()

actual fun BigInteger.toLongValue(): Long = toLongBits()

/** Browser `crypto.getRandomValues`, the same CSPRNG WebCrypto uses. */
actual class SecureRandom actual constructor() {
    actual fun nextBytes(bytes: ByteArray) {
        var i = 0
        while (i < bytes.size) {
            var r = jsRandomInt()
            var k = 0
            while (k < 4 && i < bytes.size) {
                bytes[i++] = r.toByte()
                r = r ushr 8
                k++
            }
        }
    }

    actual fun nextInt(bound: Int): Int {
        require(bound > 0) { "bound must be positive" }
        val limit = Int.MAX_VALUE - (Int.MAX_VALUE % bound)
        while (true) {
            val r = jsRandomInt() ushr 1
            if (r < limit) return r % bound
        }
    }

    actual fun nextLong(): Long = (jsRandomInt().toLong() shl 32) or (jsRandomInt().toLong() and 0xFFFFFFFFL)
}

actual object Digests {
    actual fun sha256(input: ByteArray): ByteArray = Sha2.sha256(input)

    actual fun sha512(input: ByteArray): ByteArray = Sha2.sha512(input)
}

actual object RawDeflate {
    actual fun deflate(input: ByteArray): ByteArray = PureDeflate.deflate(input)

    actual fun inflate(input: ByteArray, maxOutputBytes: Int): ByteArray = PureDeflate.inflate(input, maxOutputBytes)
}

actual fun normalizeNfd(input: String): String = jsNormalizeNfd(input)

actual fun formatLocalized(languageTag: String, pattern: String, args: Array<out Any?>): String =
    MiniFormat.format(pattern, args)

actual fun systemLanguageTag(): String = jsLanguage()

actual fun currentTimeMillis(): Long = jsNow().toLong()

/**
 * Bundled resources for the browser. The web app fetches the JSON files it needs at start-up and
 * registers them here before anything in `:core` asks for them.
 */
object CoreResources {
    private val texts = HashMap<String, String>()

    fun register(path: String, text: String) {
        texts[path] = text
    }

    fun has(path: String): Boolean = path in texts

    internal fun get(path: String): String? = texts[path]
}

actual fun readCoreResource(path: String): String? = CoreResources.get(path)
