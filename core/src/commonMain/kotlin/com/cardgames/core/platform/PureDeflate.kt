package com.cardgames.core.platform

/**
 * Pure-Kotlin raw DEFLATE (RFC 1951) for targets without `java.util.zip`.
 * [deflate] emits a single fixed-Huffman block with greedy LZ77 matching; any standard inflater
 * (including the JDK's) reads it. [inflate] accepts stored, fixed and dynamic blocks.
 */
object PureDeflate {
    private val LENGTH_BASE = intArrayOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258)
    private val LENGTH_EXTRA = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0)
    private val DIST_BASE = intArrayOf(1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577)
    private val DIST_EXTRA = intArrayOf(0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13)
    private val CL_ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)

    // ---------------------------------------------------------------- deflate

    private class BitWriter {
        val out = ByteArrayOutputStream(256)
        private var acc = 0
        private var n = 0

        fun bits(value: Int, count: Int) {
            acc = acc or (value shl n)
            n += count
            while (n >= 8) {
                out.write(acc and 0xFF)
                acc = acc ushr 8
                n -= 8
            }
        }

        /** Writes a Huffman code most-significant bit first, as RFC 1951 requires. */
        fun code(code: Int, len: Int) {
            var rev = 0
            for (i in 0 until len) rev = rev or (((code ushr i) and 1) shl (len - 1 - i))
            bits(rev, len)
        }

        fun finish(): ByteArray {
            if (n > 0) out.write(acc and 0xFF)
            acc = 0; n = 0
            return out.toByteArray()
        }
    }

    private fun writeLiteral(w: BitWriter, sym: Int) = when {
        sym < 144 -> w.code(0x30 + sym, 8)
        sym < 256 -> w.code(0x190 + (sym - 144), 9)
        sym < 280 -> w.code(sym - 256, 7)
        else -> w.code(0xC0 + (sym - 280), 8)
    }

    fun deflate(input: ByteArray): ByteArray {
        val w = BitWriter()
        w.bits(1, 1) // BFINAL
        w.bits(1, 2) // BTYPE = fixed Huffman
        val windowSize = 32768
        val hashSize = 1 shl 15
        val head = IntArray(hashSize) { -1 }
        val prev = IntArray(windowSize)
        fun hash(i: Int): Int =
            (((input[i].toInt() and 0xFF) shl 10) xor ((input[i + 1].toInt() and 0xFF) shl 5) xor (input[i + 2].toInt() and 0xFF)) and (hashSize - 1)
        fun insert(i: Int) {
            if (i + 2 >= input.size) return
            val h = hash(i)
            prev[i and (windowSize - 1)] = head[h]
            head[h] = i
        }
        var i = 0
        while (i < input.size) {
            var bestLen = 0
            var bestDist = 0
            if (i + 2 < input.size) {
                var cand = head[hash(i)]
                var chain = 128
                while (cand >= 0 && i - cand <= windowSize && chain-- > 0) {
                    var len = 0
                    val max = minOf(258, input.size - i)
                    while (len < max && input[cand + len] == input[i + len]) len++
                    if (len > bestLen) {
                        bestLen = len; bestDist = i - cand
                        if (len == max) break
                    }
                    val p = prev[cand and (windowSize - 1)]
                    if (p >= cand) break
                    cand = p
                }
            }
            if (bestLen >= 3) {
                var li = LENGTH_BASE.size - 1
                while (LENGTH_BASE[li] > bestLen) li--
                writeLiteral(w, 257 + li)
                if (LENGTH_EXTRA[li] > 0) w.bits(bestLen - LENGTH_BASE[li], LENGTH_EXTRA[li])
                var di = DIST_BASE.size - 1
                while (DIST_BASE[di] > bestDist) di--
                w.code(di, 5)
                if (DIST_EXTRA[di] > 0) w.bits(bestDist - DIST_BASE[di], DIST_EXTRA[di])
                for (k in 0 until bestLen) insert(i + k)
                i += bestLen
            } else {
                writeLiteral(w, input[i].toInt() and 0xFF)
                insert(i)
                i++
            }
        }
        writeLiteral(w, 256)
        return w.finish()
    }

    // ---------------------------------------------------------------- inflate

    private class BitReader(val data: ByteArray) {
        var pos = 0
        private var acc = 0
        private var n = 0

        fun bits(count: Int): Int {
            while (n < count) {
                if (pos >= data.size) throw IllegalArgumentException("Truncated or malformed deflate stream")
                acc = acc or ((data[pos++].toInt() and 0xFF) shl n)
                n += 8
            }
            val v = acc and ((1 shl count) - 1)
            acc = acc ushr count
            n -= count
            return v
        }

        fun alignToByte() {
            acc = 0; n = 0
        }
    }

    /** Canonical Huffman decoding table: counts per length and symbols sorted by code. */
    private class Huffman(lengths: IntArray) {
        val counts = IntArray(16)
        val symbols: IntArray

        init {
            for (l in lengths) counts[l]++
            counts[0] = 0
            val offs = IntArray(16)
            for (i in 1 until 16) offs[i] = offs[i - 1] + counts[i - 1]
            symbols = IntArray(lengths.size)
            for (s in lengths.indices) if (lengths[s] != 0) symbols[offs[lengths[s]]++] = s
        }

        fun decode(r: BitReader): Int {
            var code = 0
            var first = 0
            var index = 0
            for (len in 1 until 16) {
                code = code or r.bits(1)
                val count = counts[len]
                if (code - count < first) return symbols[index + (code - first)]
                index += count
                first += count
                first = first shl 1
                code = code shl 1
            }
            throw IllegalArgumentException("Invalid Huffman code")
        }
    }

    private val FIXED_LIT = Huffman(IntArray(288) { when { it < 144 -> 8; it < 256 -> 9; it < 280 -> 7; else -> 8 } })
    private val FIXED_DIST = Huffman(IntArray(30) { 5 })

    private class Output(initial: Int, val max: Int) {
        var buf = ByteArray(minOf(initial, max))
        var size = 0

        fun put(b: Int) {
            require(size < max) { "Inflated payload exceeds $max bytes" }
            if (size == buf.size) buf = buf.copyOf(minOf(buf.size * 2, max))
            buf[size++] = b.toByte()
        }
    }

    fun inflate(input: ByteArray, maxOutputBytes: Int): ByteArray {
        require(maxOutputBytes > 0) { "maxOutputBytes must be positive" }
        val r = BitReader(input)
        val out = Output(maxOf(input.size * 3, 16), maxOutputBytes)
        var last: Int
        do {
            last = r.bits(1)
            when (r.bits(2)) {
                0 -> {
                    r.alignToByte()
                    require(r.pos + 4 <= input.size) { "Truncated or malformed deflate stream" }
                    val len = (input[r.pos].toInt() and 0xFF) or ((input[r.pos + 1].toInt() and 0xFF) shl 8)
                    val nlen = (input[r.pos + 2].toInt() and 0xFF) or ((input[r.pos + 3].toInt() and 0xFF) shl 8)
                    require(len == (nlen.inv() and 0xFFFF)) { "Corrupt stored block" }
                    r.pos += 4
                    require(r.pos + len <= input.size) { "Truncated or malformed deflate stream" }
                    for (k in 0 until len) out.put(input[r.pos + k].toInt())
                    r.pos += len
                }
                1 -> inflateBlock(r, FIXED_LIT, FIXED_DIST, out)
                2 -> {
                    val hlit = r.bits(5) + 257
                    val hdist = r.bits(5) + 1
                    val hclen = r.bits(4) + 4
                    val clLens = IntArray(19)
                    for (k in 0 until hclen) clLens[CL_ORDER[k]] = r.bits(3)
                    val clHuff = Huffman(clLens)
                    val lens = IntArray(hlit + hdist)
                    var k = 0
                    while (k < lens.size) {
                        val sym = clHuff.decode(r)
                        val (rep, value) = when {
                            sym < 16 -> 1 to sym
                            sym == 16 -> {
                                require(k > 0) { "Invalid repeat" }
                                (3 + r.bits(2)) to lens[k - 1]
                            }
                            sym == 17 -> (3 + r.bits(3)) to 0
                            else -> (11 + r.bits(7)) to 0
                        }
                        require(k + rep <= lens.size) { "Invalid repeat" }
                        repeat(rep) { lens[k++] = value }
                    }
                    inflateBlock(r, Huffman(lens.copyOfRange(0, hlit)), Huffman(lens.copyOfRange(hlit, lens.size)), out)
                }
                else -> throw IllegalArgumentException("Invalid deflate block type")
            }
        } while (last == 0)
        return out.buf.copyOf(out.size)
    }

    private fun inflateBlock(r: BitReader, lit: Huffman, dist: Huffman, out: Output) {
        while (true) {
            val sym = lit.decode(r)
            when {
                sym < 256 -> out.put(sym)
                sym == 256 -> return
                else -> {
                    val li = sym - 257
                    require(li < 29) { "Invalid length symbol" }
                    val len = LENGTH_BASE[li] + r.bits(LENGTH_EXTRA[li])
                    val di = dist.decode(r)
                    require(di < 30) { "Invalid distance symbol" }
                    val d = DIST_BASE[di] + r.bits(DIST_EXTRA[di])
                    require(d <= out.size) { "Distance too far back" }
                    for (k in 0 until len) out.put(out.buf[out.size - d].toInt())
                }
            }
        }
    }
}
