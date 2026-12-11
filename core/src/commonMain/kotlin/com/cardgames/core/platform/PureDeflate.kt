package com.cardgames.core.platform

/**
 * Pure-Kotlin raw DEFLATE (RFC 1951), identical on every target.
 *
 * [deflate] does LZ77 with hash chains and lazy matching, then writes whichever of a stored,
 * fixed-Huffman or dynamic-Huffman block is smallest, so its ratio is on par with zlib level 9
 * for the small payloads this app sends. Both directions accept an optional preset dictionary
 * (the same idea as zlib's `setDictionary`): text both sides already know, which back-references
 * may point into but which is never transmitted.
 */
object PureDeflate {
    private val LENGTH_BASE = intArrayOf(3, 4, 5, 6, 7, 8, 9, 10, 11, 13, 15, 17, 19, 23, 27, 31, 35, 43, 51, 59, 67, 83, 99, 115, 131, 163, 195, 227, 258)
    private val LENGTH_EXTRA = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 0)
    private val DIST_BASE = intArrayOf(1, 2, 3, 4, 5, 7, 9, 13, 17, 25, 33, 49, 65, 97, 129, 193, 257, 385, 513, 769, 1025, 1537, 2049, 3073, 4097, 6145, 8193, 12289, 16385, 24577)
    private val DIST_EXTRA = intArrayOf(0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 6, 7, 7, 8, 8, 9, 9, 10, 10, 11, 11, 12, 12, 13, 13)
    private val CL_ORDER = intArrayOf(16, 17, 18, 0, 8, 7, 9, 6, 10, 5, 11, 4, 12, 3, 13, 2, 14, 1, 15)

    private const val WINDOW = 32768
    private const val MAX_MATCH = 258
    private const val MIN_MATCH = 3
    private const val MAX_CHAIN = 4096
    private const val NICE_MATCH = 258

    /** Largest preset dictionary either side will use (DEFLATE can only reach back 32 KiB). */
    const val MAX_DICTIONARY_BYTES = WINDOW

    // ---------------------------------------------------------------- deflate

    private class BitWriter {
        val out = ByteArrayOutputStream(256)
        private var acc = 0L
        private var n = 0

        fun bits(value: Int, count: Int) {
            if (count == 0) return
            acc = acc or ((value.toLong() and ((1L shl count) - 1)) shl n)
            n += count
            while (n >= 8) {
                out.write((acc and 0xFF).toInt())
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

        fun alignToByte() {
            if (n > 0) bits(0, 8 - n)
        }

        fun finish(): ByteArray {
            if (n > 0) out.write((acc and 0xFF).toInt())
            acc = 0; n = 0
            return out.toByteArray()
        }
    }

    /** One LZ77 token: a literal byte (dist == 0) or a back-reference. */
    private class Tokens(capacity: Int) {
        var lit = IntArray(capacity) // literal value, or match length
        var dist = IntArray(capacity) // 0 for literals
        var size = 0

        fun add(l: Int, d: Int) {
            if (size == lit.size) {
                lit = lit.copyOf(size * 2 + 16)
                dist = dist.copyOf(size * 2 + 16)
            }
            lit[size] = l
            dist[size] = d
            size++
        }
    }

    private fun lengthIndex(len: Int): Int {
        var li = LENGTH_BASE.size - 1
        while (LENGTH_BASE[li] > len) li--
        return li
    }

    private fun distIndex(d: Int): Int {
        var di = DIST_BASE.size - 1
        while (DIST_BASE[di] > d) di--
        return di
    }

    /** LZ77 over `dictionary + input` with lazy matching; only `input` positions produce tokens. */
    private fun tokenize(input: ByteArray, dictionary: ByteArray): Tokens {
        val buf = if (dictionary.isEmpty()) input else dictionary + input
        val start = dictionary.size
        val n = buf.size
        val hashBits = 15
        val hashSize = 1 shl hashBits
        val head = IntArray(hashSize) { -1 }
        val prev = IntArray(n)
        fun hash(i: Int): Int =
            ((((buf[i].toInt() and 0xFF) shl 10) xor ((buf[i + 1].toInt() and 0xFF) shl 5) xor (buf[i + 2].toInt() and 0xFF)) * 0x9E37) ushr 1 and (hashSize - 1)
        fun insert(i: Int) {
            if (i + 2 >= n) return
            val h = hash(i)
            prev[i] = head[h]
            head[h] = i
        }
        fun longest(i: Int, minBetter: Int): Long {
            if (i + 2 >= n) return 0
            var bestLen = minBetter
            var bestDist = 0
            var cand = head[hash(i)]
            var chain = MAX_CHAIN
            val max = minOf(MAX_MATCH, n - i)
            while (cand >= 0 && i - cand <= WINDOW && chain-- > 0) {
                if (buf[cand + bestLen.coerceAtMost(max - 1)] == buf[i + bestLen.coerceAtMost(max - 1)]) {
                    var len = 0
                    while (len < max && buf[cand + len] == buf[i + len]) len++
                    if (len > bestLen) {
                        bestLen = len
                        bestDist = i - cand
                        if (len >= NICE_MATCH || len == max) break
                    }
                }
                cand = prev[cand]
            }
            return if (bestDist == 0) 0L else (bestLen.toLong() shl 32) or bestDist.toLong()
        }

        for (i in 0 until start) insert(i)
        val tokens = Tokens(input.size / 2 + 16)
        var i = start
        while (i < n) {
            val m = longest(i, MIN_MATCH - 1)
            var len = (m ushr 32).toInt()
            var dist = (m and 0xFFFFFFFFL).toInt()
            if (len >= MIN_MATCH && i + 1 < n && len < NICE_MATCH) {
                // Lazy evaluation: a longer match one byte later beats taking this one now.
                insert(i)
                val next = longest(i + 1, len)
                val nextLen = (next ushr 32).toInt()
                if (nextLen > len) {
                    tokens.add(buf[i].toInt() and 0xFF, 0)
                    i++
                    len = nextLen
                    dist = (next and 0xFFFFFFFFL).toInt()
                    for (k in 0 until len) insert(i + k)
                    tokens.add(len, dist)
                    i += len
                    continue
                }
                for (k in 1 until len) insert(i + k)
                tokens.add(len, dist)
                i += len
                continue
            }
            if (len >= MIN_MATCH) {
                for (k in 0 until len) insert(i + k)
                tokens.add(len, dist)
                i += len
            } else {
                insert(i)
                tokens.add(buf[i].toInt() and 0xFF, 0)
                i++
            }
        }
        return tokens
    }

    /**
     * Huffman code lengths for [freq], limited to [maxLen] bits (miniz's method: plain Huffman
     * depths, then the per-length counts are rebalanced until the code fits, and lengths are
     * handed out again by frequency).
     */
    private fun codeLengths(freq: IntArray, maxLen: Int): IntArray {
        val lengths = IntArray(freq.size)
        val used = freq.indices.filter { freq[it] > 0 }
        if (used.isEmpty()) return lengths
        if (used.size == 1) {
            lengths[used[0]] = 1
            return lengths
        }
        // Build a Huffman tree with two sorted queues (leaves sorted by frequency, then merged nodes).
        val sorted = used.sortedWith(compareBy({ freq[it] }, { it }))
        val m = sorted.size
        val weight = LongArray(2 * m)
        val parent = IntArray(2 * m) { -1 }
        for (k in 0 until m) weight[k] = freq[sorted[k]].toLong()
        var leaf = 0
        var node = m
        var next = m
        fun takeMin(): Int =
            if (leaf < m && (node >= next || weight[leaf] <= weight[node])) leaf++ else node++
        while (next < 2 * m - 1) {
            val a = takeMin()
            val b = takeMin()
            weight[next] = weight[a] + weight[b]
            parent[a] = next
            parent[b] = next
            next++
        }
        val depth = IntArray(2 * m)
        for (k in 2 * m - 3 downTo 0) depth[k] = depth[parent[k]] + 1
        val counts = IntArray(maxOf(maxLen, 64) + 1)
        for (k in 0 until m) counts[depth[k]]++
        // Enforce the length limit.
        for (l in maxLen + 1 until counts.size) {
            counts[maxLen] += counts[l]
            counts[l] = 0
        }
        var total = 0L
        for (l in maxLen downTo 1) total += counts[l].toLong() shl (maxLen - l)
        while (total != (1L shl maxLen)) {
            counts[maxLen]--
            for (l in maxLen - 1 downTo 1) {
                if (counts[l] > 0) {
                    counts[l]--
                    counts[l + 1] += 2
                    break
                }
            }
            total--
        }
        // Most frequent symbols get the shortest codes.
        var k = m - 1
        for (l in 1..maxLen) {
            repeat(counts[l]) { lengths[sorted[k--]] = l }
        }
        return lengths
    }

    /** Canonical codes for [lengths] (RFC 1951 section 3.2.2). */
    private fun canonicalCodes(lengths: IntArray): IntArray {
        val blCount = IntArray(16)
        for (l in lengths) if (l > 0) blCount[l]++
        val nextCode = IntArray(16)
        var code = 0
        for (bits in 1..15) {
            code = (code + blCount[bits - 1]) shl 1
            nextCode[bits] = code
        }
        return IntArray(lengths.size) { s -> if (lengths[s] == 0) 0 else nextCode[lengths[s]]++ }
    }

    private val FIXED_LIT_LENGTHS = IntArray(288) { when { it < 144 -> 8; it < 256 -> 9; it < 280 -> 7; else -> 8 } }
    private val FIXED_DIST_LENGTHS = IntArray(30) { 5 }
    private val FIXED_LIT_CODES = canonicalCodes(FIXED_LIT_LENGTHS)
    private val FIXED_DIST_CODES = canonicalCodes(FIXED_DIST_LENGTHS)

    private fun writeTokens(w: BitWriter, t: Tokens, litLen: IntArray, litCode: IntArray, distLen: IntArray, distCode: IntArray) {
        for (k in 0 until t.size) {
            val d = t.dist[k]
            if (d == 0) {
                val s = t.lit[k]
                w.code(litCode[s], litLen[s])
            } else {
                val len = t.lit[k]
                val li = lengthIndex(len)
                w.code(litCode[257 + li], litLen[257 + li])
                w.bits(len - LENGTH_BASE[li], LENGTH_EXTRA[li])
                val di = distIndex(d)
                w.code(distCode[di], distLen[di])
                w.bits(d - DIST_BASE[di], DIST_EXTRA[di])
            }
        }
        w.code(litCode[256], litLen[256])
    }

    /** Run-length codes (16/17/18) for the concatenated literal and distance code lengths. */
    private fun rleCodeLengths(lens: IntArray): List<IntArray> {
        val out = ArrayList<IntArray>()
        var i = 0
        while (i < lens.size) {
            val v = lens[i]
            var run = 1
            while (i + run < lens.size && lens[i + run] == v) run++
            var left = run
            if (v == 0) {
                while (left >= 11) { val r = minOf(left, 138); out += intArrayOf(18, r - 11); left -= r }
                if (left >= 3) { out += intArrayOf(17, left - 3); left = 0 }
            } else {
                out += intArrayOf(v, 0)
                left--
                while (left >= 3) { val r = minOf(left, 6); out += intArrayOf(16, r - 3); left -= r }
            }
            repeat(left) { out += intArrayOf(v, 0) }
            i += run
        }
        return out
    }

    private fun writeDynamic(w: BitWriter, t: Tokens) {
        val litFreq = IntArray(286)
        val distFreq = IntArray(30)
        for (k in 0 until t.size) {
            if (t.dist[k] == 0) litFreq[t.lit[k]]++
            else {
                litFreq[257 + lengthIndex(t.lit[k])]++
                distFreq[distIndex(t.dist[k])]++
            }
        }
        litFreq[256]++
        if (distFreq.all { it == 0 }) distFreq[0] = 1
        val litLen = codeLengths(litFreq, 15)
        val distLen = codeLengths(distFreq, 15)
        var hlit = 286
        while (hlit > 257 && litLen[hlit - 1] == 0) hlit--
        var hdist = 30
        while (hdist > 1 && distLen[hdist - 1] == 0) hdist--
        val all = litLen.copyOf(hlit) + distLen.copyOf(hdist)
        val rle = rleCodeLengths(all)
        val clFreq = IntArray(19)
        for (e in rle) clFreq[e[0]]++
        val clLen = codeLengths(clFreq, 7)
        val clCode = canonicalCodes(clLen)
        var hclen = 19
        while (hclen > 4 && clLen[CL_ORDER[hclen - 1]] == 0) hclen--

        w.bits(hlit - 257, 5)
        w.bits(hdist - 1, 5)
        w.bits(hclen - 4, 4)
        for (k in 0 until hclen) w.bits(clLen[CL_ORDER[k]], 3)
        for (e in rle) {
            w.code(clCode[e[0]], clLen[e[0]])
            when (e[0]) {
                16 -> w.bits(e[1], 2)
                17 -> w.bits(e[1], 3)
                18 -> w.bits(e[1], 7)
            }
        }
        writeTokens(w, t, litLen, canonicalCodes(litLen), distLen, canonicalCodes(distLen))
    }

    private fun stored(input: ByteArray): ByteArray {
        val w = BitWriter()
        if (input.isEmpty()) {
            w.bits(1, 1); w.bits(0, 2); w.alignToByte()
            w.bits(0, 16); w.bits(0xFFFF, 16)
            return w.finish()
        }
        var off = 0
        while (off < input.size) {
            val len = minOf(65535, input.size - off)
            w.bits(if (off + len == input.size) 1 else 0, 1)
            w.bits(0, 2)
            w.alignToByte()
            w.bits(len, 16)
            w.bits(len.inv() and 0xFFFF, 16)
            for (k in 0 until len) w.bits(input[off + k].toInt() and 0xFF, 8)
            off += len
        }
        return w.finish()
    }

    /**
     * Compresses [input] as one raw DEFLATE stream. With a [dictionary], back-references may point
     * into it; the reader must pass the same dictionary to [inflate].
     */
    fun deflate(input: ByteArray, dictionary: ByteArray = ByteArray(0)): ByteArray {
        require(dictionary.size <= MAX_DICTIONARY_BYTES) { "Preset dictionary exceeds $MAX_DICTIONARY_BYTES bytes" }
        val tokens = tokenize(input, dictionary)
        val fixed = BitWriter().also {
            it.bits(1, 1); it.bits(1, 2)
            writeTokens(it, tokens, FIXED_LIT_LENGTHS, FIXED_LIT_CODES, FIXED_DIST_LENGTHS, FIXED_DIST_CODES)
        }.finish()
        val dynamic = BitWriter().also {
            it.bits(1, 1); it.bits(2, 2)
            writeDynamic(it, tokens)
        }.finish()
        val best = if (dynamic.size < fixed.size) dynamic else fixed
        // A stored block can't use the dictionary, but only wins on incompressible input anyway.
        return if (input.size + 5 * (input.size / 65535 + 1) < best.size) stored(input) else best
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
            require(size < max) { "Inflated payload exceeds the size limit" }
            if (size == buf.size) buf = buf.copyOf(minOf(buf.size * 2, max))
            buf[size++] = b.toByte()
        }
    }

    fun inflate(input: ByteArray, maxOutputBytes: Int, dictionary: ByteArray = ByteArray(0)): ByteArray {
        require(maxOutputBytes > 0) { "maxOutputBytes must be positive" }
        require(dictionary.size <= MAX_DICTIONARY_BYTES) { "Preset dictionary exceeds $MAX_DICTIONARY_BYTES bytes" }
        val r = BitReader(input)
        // The dictionary sits in front of the output so back-references can reach it; it is cut off at the end.
        val out = Output(maxOf(input.size * 3, 16) + dictionary.size, maxOutputBytes + dictionary.size)
        for (b in dictionary) out.put(b.toInt())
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
        return out.buf.copyOfRange(dictionary.size, out.size)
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
