package com.cardgames.core.model

import com.cardgames.core.platform.platformArrayCopy

/**
 * Pure-Kotlin, zero-dependency ISO/IEC 18004 QR Code encoder (Byte mode, EC Level L, Versions 1..6)
 * for offline Room Code, Deep-Link, and House-Rule (`MCG1:...`) QR generation (Issue #16).
 */
data class QrCodeMatrix(
    val version: Int,
    val size: Int,
    private val modules: BooleanArray
) {
    fun isDark(row: Int, col: Int): Boolean = modules[row * size + col]

    override fun equals(other: Any?): Boolean =
        other is QrCodeMatrix && version == other.version && size == other.size && modules.contentEquals(other.modules)

    override fun hashCode(): Int = 31 * (31 * version + size) + modules.contentHashCode()

    companion object {
        const val MAX_BYTE_CAPACITY = 134

        // Version 1..6 EC Level L capacities: (totalCodewords, ecCodewordsPerBlock, dataCodewords, alignCenter)
        private data class VerSpec(val ver: Int, val size: Int, val dataBytes: Int, val ecBytes: Int, val align: Int?)

        private val SPECS = listOf(
            VerSpec(1, 21, 19, 7, null),
            VerSpec(2, 25, 34, 10, 18),
            VerSpec(3, 29, 55, 15, 22),
            VerSpec(4, 33, 80, 20, 26),
            VerSpec(5, 37, 108, 26, 30),
            VerSpec(6, 41, 136, 36, 34) // 2 blocks of 68 data + 18 EC
        )

        private val GF_EXP = IntArray(512)
        private val GF_LOG = IntArray(256)

        init {
            var x = 1
            for (i in 0 until 255) {
                GF_EXP[i] = x
                GF_LOG[x] = i
                x = x shl 1
                if ((x and 0x100) != 0) x = x xor 0x11D
            }
            for (i in 255 until 512) GF_EXP[i] = GF_EXP[i - 255]
        }

        private fun gfMul(a: Int, b: Int): Int =
            if (a == 0 || b == 0) 0 else GF_EXP[GF_LOG[a] + GF_LOG[b]]

        private fun rsRemainder(data: ByteArray, ecCount: Int): ByteArray {
            var poly = IntArray(1) { 1 }
            for (i in 0 until ecCount) {
                val next = IntArray(poly.size + 1)
                val factor = GF_EXP[i]
                for (j in poly.indices) {
                    next[j] = next[j] xor poly[j]
                    next[j + 1] = next[j + 1] xor gfMul(poly[j], factor)
                }
                poly = next
            }
            val rem = IntArray(ecCount)
            for (b in data) {
                val factor = (b.toInt() and 0xFF) xor rem[0]
                platformArrayCopy(rem, 1, rem, 0, ecCount - 1)
                rem[ecCount - 1] = 0
                for (j in 0 until ecCount) {
                    rem[j] = rem[j] xor gfMul(poly[j + 1], factor)
                }
            }
            return ByteArray(ecCount) { rem[it].toByte() }
        }

        fun encode(text: String): QrCodeMatrix {
            val payload = text.encodeToByteArray()
            // Reject rather than truncate: a truncated invite would scan as valid but lose fields.
            val spec = requireNotNull(SPECS.firstOrNull { payload.size <= it.dataBytes - 2 }) {
                "QR payload of ${payload.size} bytes exceeds the ${SPECS.last().dataBytes - 2}-byte capacity"
            }

            // Build bit stream: Byte mode (0100) + 8-bit length + bytes + terminator + padding
            val bits = ArrayList<Boolean>(spec.dataBytes * 8)
            fun appendBits(value: Int, count: Int) {
                for (i in count - 1 downTo 0) bits += ((value ushr i) and 1) != 0
            }
            appendBits(0b0100, 4)
            appendBits(payload.size, 8)
            for (b in payload) appendBits(b.toInt() and 0xFF, 8)
            val capacityBits = spec.dataBytes * 8
            appendBits(0, minOf(4, capacityBits - bits.size))
            while (bits.size % 8 != 0) bits += false
            val padBytes = intArrayOf(0xEC, 0x11)
            var padIdx = 0
            while (bits.size < capacityBits) {
                appendBits(padBytes[padIdx % 2], 8)
                padIdx++
            }
            val dataBytes = ByteArray(spec.dataBytes) { i ->
                var acc = 0
                for (b in 0 until 8) if (bits[i * 8 + b]) acc = acc or (1 shl (7 - b))
                acc.toByte()
            }

            // Reed-Solomon error correction (Version 6 splits into 2 equal blocks of 68 data + 18 EC)
            val allCodewords = if (spec.ver == 6) {
                val b1 = dataBytes.copyOfRange(0, 68)
                val b2 = dataBytes.copyOfRange(68, 136)
                val e1 = rsRemainder(b1, 18)
                val e2 = rsRemainder(b2, 18)
                ByteArray(136 + 36).apply {
                    var idx = 0
                    for (i in 0 until 68) { this[idx++] = b1[i]; this[idx++] = b2[i] }
                    for (i in 0 until 18) { this[idx++] = e1[i]; this[idx++] = e2[i] }
                }
            } else {
                val ec = rsRemainder(dataBytes, spec.ecBytes)
                dataBytes + ec
            }

            val size = spec.size
            val modules = BooleanArray(size * size)
            val isFunction = BooleanArray(size * size)
            fun setFn(r: Int, c: Int, dark: Boolean) {
                if (r in 0 until size && c in 0 until size) {
                    modules[r * size + c] = dark
                    isFunction[r * size + c] = true
                }
            }

            // 1. Finder patterns + separators
            fun drawFinder(tr: Int, tc: Int) {
                for (dr in -1..7) {
                    for (dc in -1..7) {
                        val r = tr + dr
                        val c = tc + dc
                        if (r !in 0 until size || c !in 0 until size) continue
                        val dist = maxOf(kotlin.math.abs(dr - 3), kotlin.math.abs(dc - 3))
                        val dark = dist != 2 && dist != 4
                        setFn(r, c, dark)
                    }
                }
            }
            drawFinder(0, 0)
            drawFinder(0, size - 7)
            drawFinder(size - 7, 0)

            // 2. Timing patterns
            for (i in 8 until size - 8) {
                setFn(6, i, i % 2 == 0)
                setFn(i, 6, i % 2 == 0)
            }

            // 3. Alignment pattern (Versions 2..6)
            spec.align?.let { center ->
                for (dr in -2..2) {
                    for (dc in -2..2) {
                        val dist = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                        setFn(center + dr, center + dc, dist != 1)
                    }
                }
            }

            // 4. Reserve format information + dark module
            for (i in 0..8) {
                if (!isFunction[8 * size + i]) setFn(8, i, false)
                if (!isFunction[i * size + 8]) setFn(i, 8, false)
            }
            for (i in 0..7) {
                setFn(8, size - 1 - i, false)
                setFn(size - 1 - i, 8, false)
            }
            setFn(size - 8, 8, true) // Mandatory dark module

            // 5. Place data + EC bits in standard upward/downward zigzag + apply mask 0 ((r + c) % 2 == 0)
            var bitIndex = 0
            val totalBits = allCodewords.size * 8
            var upward = true
            var col = size - 1
            while (col >= 1) {
                if (col == 6) col-- // Skip vertical timing column
                for (step in 0 until size) {
                    val row = if (upward) size - 1 - step else step
                    for (dc in 0..1) {
                        val c = col - dc
                        if (!isFunction[row * size + c]) {
                            val rawDark = if (bitIndex < totalBits) {
                                ((allCodewords[bitIndex / 8].toInt() ushr (7 - (bitIndex % 8))) and 1) != 0
                            } else false
                            bitIndex++
                            val mask = (row + c) % 2 == 0
                            modules[row * size + c] = rawDark xor mask
                        }
                    }
                }
                upward = !upward
                col -= 2
            }

            // 6. Write BCH format info for EC Level L (01) + Mask 0 (000) -> 0b111011111000100 (0x77C4)
            val formatBits = 0x77C4
            for (i in 0..5) setFn(i, 8, ((formatBits ushr i) and 1) != 0)
            setFn(7, 8, ((formatBits ushr 6) and 1) != 0)
            setFn(8, 8, ((formatBits ushr 7) and 1) != 0)
            setFn(8, 7, ((formatBits ushr 8) and 1) != 0)
            for (i in 9..14) setFn(8, 14 - i, ((formatBits ushr i) and 1) != 0)
            for (i in 0..7) setFn(8, size - 1 - i, ((formatBits ushr i) and 1) != 0)
            for (i in 8..14) setFn(size - 15 + i, 8, ((formatBits ushr i) and 1) != 0)

            return QrCodeMatrix(version = spec.ver, size = size, modules = modules)
        }
    }
}
