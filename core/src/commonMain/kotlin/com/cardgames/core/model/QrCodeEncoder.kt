package com.cardgames.core.model

import com.cardgames.core.platform.platformArrayCopy


/**
 * Pure-Kotlin, zero-dependency ISO/IEC 18004 QR Code encoder, versions 1–40.
 *
 * Text made only of QR's 45-character alphanumeric set (such as Base45 turn codes, `MCGT2Q:`) is
 * stored in alphanumeric mode; anything else as UTF-8 bytes. The encoder picks the smallest
 * version that fits, using error-correction level M and dropping to L only when that gives a
 * smaller symbol. Capacity tops out at 2,953 bytes or 4,296 alphanumeric characters (version 40-L).
 */
object QrCodeEncoder {

    data class QrMatrix(
        val version: Int,
        val size: Int,
        val mask: Int,
        val modules: BooleanArray // row-major: modules[y * size + x] == true means dark module
    ) {
        fun isDark(x: Int, y: Int): Boolean = modules[y * size + x]

        override fun equals(other: Any?): Boolean =
            other is QrMatrix &&
                version == other.version &&
                size == other.size &&
                mask == other.mask &&
                modules.contentEquals(other.modules)

        override fun hashCode(): Int {
            var r = version
            r = 31 * r + size
            r = 31 * r + mask
            r = 31 * r + modules.contentHashCode()
            return r
        }
    }

    /** Largest UTF-8 payload any version holds (version 40, level L, byte mode). */
    const val MAX_BYTE_CAPACITY: Int = 2953

    /** Largest alphanumeric payload any version holds (version 40, level L). */
    const val MAX_ALPHANUMERIC_CAPACITY: Int = 4296

    private val GF_EXP = IntArray(512)
    private val GF_LOG = IntArray(256)

    init {
        var v = 1
        for (i in 0 until 255) {
            GF_EXP[i] = v
            GF_LOG[v] = i
            v = v shl 1
            if (v >= 256) v = v xor 0x11D
        }
        for (i in 255 until 512) {
            GF_EXP[i] = GF_EXP[i - 255]
        }
    }

    private fun gfMul(a: Int, b: Int): Int =
        if (a == 0 || b == 0) 0 else GF_EXP[GF_LOG[a] + GF_LOG[b]]

    private fun reedSolomonRemainder(data: IntArray, ecLen: Int): IntArray {
        var gen = intArrayOf(1)
        for (i in 0 until ecLen) {
            val next = IntArray(gen.size + 1)
            val root = GF_EXP[i]
            for (j in gen.indices) {
                next[j] = next[j] xor gen[j]
                next[j + 1] = next[j + 1] xor gfMul(gen[j], root)
            }
            gen = next
        }
        val rem = IntArray(ecLen)
        for (b in data) {
            val factor = b xor rem[0]
            platformArrayCopy(rem, 1, rem, 0, ecLen - 1)
            rem[ecLen - 1] = 0
            if (factor != 0) {
                for (j in 0 until ecLen) {
                    rem[j] = rem[j] xor gfMul(gen[j + 1], factor)
                }
            }
        }
        return rem
    }

    fun encode(text: String): QrMatrix {
        val alphanumeric = text.isNotEmpty() && QrTables.isAlphanumeric(text)
        var spec: QrTables.Spec? = null
        for (v in QrTables.MIN_VERSION..QrTables.MAX_VERSION) {
            val bits = QrTables.segmentBits(text, alphanumeric, v) ?: continue
            spec = listOf(QrTables.Ecc.M, QrTables.Ecc.L)
                .map { QrTables.spec(v, it) }
                .firstOrNull { bits <= it.dataCodewords * 8 }
            if (spec != null) break
        }
        requireNotNull(spec) { "Payload too long for a single QR code: ${text.encodeToByteArray().size} bytes" }

        val codewords = buildFinalCodewords(text, alphanumeric, spec)
        val size = spec.size
        val isFunction = BooleanArray(size * size)
        val baseModules = BooleanArray(size * size)

        drawFunctionPatterns(spec, baseModules, isFunction)
        placeCodewords(spec, codewords, baseModules, isFunction)

        var bestMask = 0
        var bestPenalty = Int.MAX_VALUE
        var bestModules = BooleanArray(size * size)

        for (mask in 0..7) {
            val candidate = baseModules.copyOf()
            applyMask(size, mask, candidate, isFunction)
            drawFormatBits(size, spec.ecc, mask, candidate)
            val penalty = computePenaltyScore(size, candidate)
            if (penalty < bestPenalty) {
                bestPenalty = penalty
                bestMask = mask
                bestModules = candidate
            }
        }
        return QrMatrix(spec.version, size, bestMask, bestModules)
    }

    private fun buildFinalCodewords(text: String, alphanumeric: Boolean, spec: QrTables.Spec): IntArray {
        val totalDataBits = spec.dataCodewords * 8
        val bits = ArrayList<Int>(totalDataBits)

        fun appendBits(value: Int, bitCount: Int) {
            for (i in bitCount - 1 downTo 0) {
                bits.add((value ushr i) and 1)
            }
        }

        if (alphanumeric) {
            appendBits(0b0010, 4)
            appendBits(text.length, QrTables.alphanumericCountBits(spec.version))
            var i = 0
            while (i + 1 < text.length) {
                appendBits(QrTables.ALPHANUMERIC.indexOf(text[i]) * 45 + QrTables.ALPHANUMERIC.indexOf(text[i + 1]), 11)
                i += 2
            }
            if (i < text.length) appendBits(QrTables.ALPHANUMERIC.indexOf(text[i]), 6)
        } else {
            val bytes = text.encodeToByteArray()
            appendBits(0b0100, 4)
            appendBits(bytes.size, QrTables.byteCountBits(spec.version))
            for (b in bytes) {
                appendBits(b.toInt() and 0xFF, 8)
            }
        }
        repeat(minOf(4, totalDataBits - bits.size)) { bits.add(0) }
        while (bits.size % 8 != 0) bits.add(0)

        val dataBytes = IntArray(spec.dataCodewords)
        val filledBytes = bits.size / 8
        for (i in 0 until filledBytes) {
            var v = 0
            for (b in 0 until 8) v = (v shl 1) or bits[i * 8 + b]
            dataBytes[i] = v
        }
        var padIdx = 0
        for (i in filledBytes until spec.dataCodewords) {
            dataBytes[i] = if (padIdx % 2 == 0) 0xEC else 0x11
            padIdx++
        }

        val totalBlocks = spec.g1Blocks + spec.g2Blocks
        val dataBlocks = ArrayList<IntArray>(totalBlocks)
        var offset = 0
        repeat(spec.g1Blocks) {
            dataBlocks.add(dataBytes.copyOfRange(offset, offset + spec.g1Data))
            offset += spec.g1Data
        }
        repeat(spec.g2Blocks) {
            dataBlocks.add(dataBytes.copyOfRange(offset, offset + spec.g2Data))
            offset += spec.g2Data
        }
        val ecBlocks = dataBlocks.map { blk -> reedSolomonRemainder(blk, spec.ecPerBlock) }

        val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
        val totalCodewords = spec.dataCodewords + totalBlocks * spec.ecPerBlock
        val result = IntArray(totalCodewords)
        var outIdx = 0
        for (i in 0 until maxDataLen) {
            for (blk in dataBlocks) {
                if (i < blk.size) result[outIdx++] = blk[i]
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (ec in ecBlocks) {
                result[outIdx++] = ec[i]
            }
        }
        return result
    }

    private fun drawFunctionPatterns(spec: QrTables.Spec, modules: BooleanArray, isFunction: BooleanArray) {
        val size = spec.size
        fun setFn(x: Int, y: Int, dark: Boolean) {
            if (x in 0 until size && y in 0 until size) {
                modules[y * size + x] = dark
                isFunction[y * size + x] = true
            }
        }

        for (i in 0 until size) {
            setFn(6, i, i % 2 == 0)
            setFn(i, 6, i % 2 == 0)
        }

        fun drawFinder(cx: Int, cy: Int) {
            for (dy in -4..4) {
                for (dx in -4..4) {
                    val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                    val dark = dist != 2 && dist != 4
                    setFn(cx + dx, cy + dy, dark)
                }
            }
        }
        drawFinder(3, 3)
        drawFinder(size - 4, 3)
        drawFinder(3, size - 4)

        val centers = spec.alignment
        for (cy in centers) {
            for (cx in centers) {
                if ((cx == 6 && cy == 6) || (cx == 6 && cy == size - 7) || (cx == size - 7 && cy == 6)) continue
                for (dy in -2..2) {
                    for (dx in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dx), kotlin.math.abs(dy))
                        setFn(cx + dx, cy + dy, dist != 1)
                    }
                }
            }
        }

        for (i in 0..8) {
            if (i != 6) {
                setFn(8, i, false)
                setFn(i, 8, false)
            }
        }
        for (i in 0 until 8) {
            setFn(size - 1 - i, 8, false)
            setFn(8, size - 1 - i, false)
        }
        setFn(8, size - 8, true)

        if (spec.version >= 7) {
            var rem = spec.version shl 12
            for (i in 17 downTo 12) {
                if (((rem ushr i) and 1) != 0) {
                    rem = rem xor (0x1F25 shl (i - 12))
                }
            }
            val bits = (spec.version shl 12) or rem
            for (i in 0 until 18) {
                val dark = ((bits ushr i) and 1) != 0
                val a = size - 11 + (i % 3)
                val b = i / 3
                setFn(a, b, dark)
                setFn(b, a, dark)
            }
        }
    }

    private fun placeCodewords(spec: QrTables.Spec, codewords: IntArray, modules: BooleanArray, isFunction: BooleanArray) {
        val size = spec.size
        var bitIdx = 0
        val totalBits = codewords.size * 8
        var right = size - 1
        var upward = true
        while (right >= 1) {
            if (right == 6) right = 5
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (j in 0..1) {
                    val x = right - j
                    val idx = y * size + x
                    if (!isFunction[idx]) {
                        val dark = if (bitIdx < totalBits) {
                            ((codewords[bitIdx ushr 3] ushr (7 - (bitIdx and 7))) and 1) != 0
                        } else {
                            false
                        }
                        modules[idx] = dark
                        bitIdx++
                    }
                }
            }
            upward = !upward
            right -= 2
        }
    }

    private fun applyMask(size: Int, mask: Int, modules: BooleanArray, isFunction: BooleanArray) {
        for (r in 0 until size) {
            for (c in 0 until size) {
                val idx = r * size + c
                if (isFunction[idx]) continue
                val invert = when (mask) {
                    0 -> (r + c) % 2 == 0
                    1 -> r % 2 == 0
                    2 -> c % 3 == 0
                    3 -> (r + c) % 3 == 0
                    4 -> ((r / 2) + (c / 3)) % 2 == 0
                    5 -> ((r * c) % 2) + ((r * c) % 3) == 0
                    6 -> (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
                    7 -> (((r + c) % 2) + ((r * c) % 3)) % 2 == 0
                    else -> false
                }
                if (invert) modules[idx] = !modules[idx]
            }
        }
    }

    private fun drawFormatBits(size: Int, ecc: QrTables.Ecc, mask: Int, modules: BooleanArray) {
        val data5 = (ecc.formatBits shl 3) or (mask and 0x7)
        var rem = data5 shl 10
        for (i in 14 downTo 10) {
            if (((rem ushr i) and 1) != 0) {
                rem = rem xor (0x537 shl (i - 10))
            }
        }
        val bits = ((data5 shl 10) or rem) xor 0x5412

        fun bit(pos: Int): Boolean = ((bits ushr pos) and 1) != 0

        for (i in 0..5) modules[8 * size + i] = bit(14 - i)
        modules[8 * size + 7] = bit(8)
        modules[8 * size + 8] = bit(7)
        modules[7 * size + 8] = bit(6)
        for (i in 0..5) modules[(5 - i) * size + 8] = bit(5 - i)

        for (i in 0..6) modules[(size - 1 - i) * size + 8] = bit(14 - i)
        for (i in 0..7) modules[8 * size + (size - 8 + i)] = bit(7 - i)
    }

    private fun computePenaltyScore(size: Int, modules: BooleanArray): Int {
        var penalty = 0

        for (y in 0 until size) {
            var runColor = modules[y * size]
            var runLen = 1
            for (x in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) runLen++ else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }
        for (x in 0 until size) {
            var runColor = modules[x]
            var runLen = 1
            for (y in 1 until size) {
                val c = modules[y * size + x]
                if (c == runColor) runLen++ else {
                    if (runLen >= 5) penalty += 3 + (runLen - 5)
                    runColor = c
                    runLen = 1
                }
            }
            if (runLen >= 5) penalty += 3 + (runLen - 5)
        }

        for (y in 0 until size - 1) {
            for (x in 0 until size - 1) {
                val c = modules[y * size + x]
                if (c == modules[y * size + x + 1] &&
                    c == modules[(y + 1) * size + x] &&
                    c == modules[(y + 1) * size + x + 1]
                ) {
                    penalty += 3
                }
            }
        }

        // Built once per penalty pass rather than for every one of the hundreds of thousands of windows.
        val p1 = booleanArrayOf(true, false, true, true, true, false, true, false, false, false, false)
        val p2 = booleanArrayOf(false, false, false, false, true, false, true, true, true, false, true)
        fun matchesFinderLike(arr: BooleanArray, start: Int, step: Int): Boolean {
            var m1 = true
            var m2 = true
            for (i in 0 until 11) {
                val v = arr[start + i * step]
                if (v != p1[i]) m1 = false
                if (v != p2[i]) m2 = false
                if (!m1 && !m2) return false
            }
            return true
        }
        for (y in 0 until size) {
            for (x in 0..size - 11) {
                if (matchesFinderLike(modules, y * size + x, 1)) penalty += 40
            }
        }
        for (x in 0 until size) {
            for (y in 0..size - 11) {
                if (matchesFinderLike(modules, y * size + x, size)) penalty += 40
            }
        }

        var darkCount = 0
        for (m in modules) if (m) darkCount++
        val total = size * size
        val k = kotlin.math.abs(darkCount * 20 - total * 10) / total
        penalty += k * 10

        return penalty
    }
}
