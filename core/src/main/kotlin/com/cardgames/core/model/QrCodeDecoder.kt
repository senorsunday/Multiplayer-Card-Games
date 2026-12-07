package com.cardgames.core.model

/**
 * Pure-Kotlin, zero-dependency ISO/IEC 18004 QR Code decoder (Versions 1..6, EC Level L, Byte mode)
 * paired with [QrCodeMatrix] for offline in-app Room Invite (`mcg://join?...`) and House-Rule (`MCG1:...`)
 * camera scanning (Issue #53).
 *
 * Supports both direct matrix decoding ([decodeMatrix]) and camera luminance frame decoding ([decodeGrayscale]).
 */
object QrCodeDecoder {

    private data class VerSpec(val ver: Int, val size: Int, val dataBytes: Int, val ecBytes: Int, val align: Int?)

    private val SPECS = listOf(
        VerSpec(1, 21, 19, 7, null),
        VerSpec(2, 25, 34, 10, 18),
        VerSpec(3, 29, 55, 15, 22),
        VerSpec(4, 33, 80, 20, 26),
        VerSpec(5, 37, 108, 26, 30),
        VerSpec(6, 41, 136, 36, 34)
    )

    private val SPECS_BY_SIZE = SPECS.associateBy { it.size }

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

    private fun gfInv(a: Int): Int = GF_EXP[255 - GF_LOG[a]]

    /**
     * Decodes a [QrCodeMatrix] (or any sampled boolean module grid of size 21, 25, 29, 33, 37, or 41)
     * into its UTF-8 string payload, returning `null` if invalid or unreadable.
     */
    fun decodeMatrix(matrix: QrCodeMatrix): String? =
        decodeModules(matrix.size) { r, c -> matrix.isDark(r, c) }

    fun decodeModules(size: Int, isDark: (row: Int, col: Int) -> Boolean): String? {
        val spec = SPECS_BY_SIZE[size] ?: return null
        val reserved = buildReservedMask(spec)

        // Read 15-bit format info (mask pattern is bits 12..10 after XOR 0x5412)
        val rawFormat = readFormatBits(size, isDark)
        val unmaskedFormat = rawFormat xor 0x5412
        val maskPattern = (unmaskedFormat ushr 10) and 0x07

        val triedMasks = listOf(maskPattern) + (0..7).filter { it != maskPattern }
        for (mask in triedMasks) {
            val codewords = extractCodewords(spec, reserved, mask, isDark)
            val dataBytes = recoverDataBytes(spec, codewords) ?: continue
            val decoded = parseByteModePayload(dataBytes)
            if (decoded != null) return decoded
        }
        return null
    }

    /**
     * Locates and decodes a QR code from a grayscale camera frame (Y-plane luminance bytes, 0..255).
     * Scans for the three 1:1:3:1:1 finder patterns, aligns the module grid, and decodes via [decodeModules].
     */
    fun decodeGrayscale(luminance: ByteArray, width: Int, height: Int): String? {
        if (width !in 21..4096 || height !in 21..4096) return null
        if (width.toLong() * height.toLong() > luminance.size.toLong()) return null

        // Compute adaptive global threshold using sampled mean
        var sum = 0L
        var count = 0
        val step = maxOf(1, minOf(width, height) / 64)
        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                sum += luminance[y * width + x].toInt() and 0xFF
                count++
                x += step
            }
            y += step
        }
        val baseThreshold = (sum / maxOf(1, count)).toInt()

        for (delta in intArrayOf(0, -18, 18)) {
            val threshold = (baseThreshold + delta).coerceIn(30, 225)
            val centers = findFinderCenters(luminance, width, height, threshold)
            if (centers.size < 3) continue
            val decoded = tryDecodeFromFinders(luminance, width, height, threshold, centers)
            if (decoded != null) return decoded
        }
        return null
    }

    private data class FinderCenter(val x: Float, val y: Float, val moduleSize: Float)

    private fun findFinderCenters(lum: ByteArray, w: Int, h: Int, threshold: Int): List<FinderCenter> {
        val candidates = mutableListOf<FinderCenter>()
        val rowSkip = maxOf(1, h / 120)
        var y = 0
        while (y < h) {
            val runs = IntArray(5)
            var state = 0
            for (x in 0 until w) {
                val dark = (lum[y * w + x].toInt() and 0xFF) < threshold
                if (dark) {
                    if ((state and 1) == 1) state++
                    runs[state]++
                } else {
                    if ((state and 1) == 0) {
                        if (state == 4) {
                            if (matchesFinderRatio(runs)) {
                                val total = runs.sum().toFloat()
                                val cx = x - runs[4] - runs[3] - runs[2] / 2f
                                val modSize = total / 7f
                                val cy = verifyVerticalFinder(lum, w, h, threshold, cx.toInt(), y, modSize)
                                if (cy != null) {
                                    mergeFinderCandidate(candidates, FinderCenter(cx, cy, modSize))
                                }
                            }
                            runs[0] = runs[2]
                            runs[1] = runs[3]
                            runs[2] = runs[4]
                            runs[3] = 1
                            runs[4] = 0
                            state = 3
                        } else {
                            state++
                            runs[state]++
                        }
                    } else {
                        runs[state]++
                    }
                }
            }
            y += rowSkip
        }
        return candidates
    }

    private fun matchesFinderRatio(runs: IntArray): Boolean {
        val total = runs.sum()
        if (total < 7) return false
        val unit = total / 7f
        val tol = unit * 0.6f
        return kotlin.math.abs(runs[0] - unit) <= tol &&
            kotlin.math.abs(runs[1] - unit) <= tol &&
            kotlin.math.abs(runs[2] - 3f * unit) <= 3f * tol &&
            kotlin.math.abs(runs[3] - unit) <= tol &&
            kotlin.math.abs(runs[4] - unit) <= tol
    }

    private fun verifyVerticalFinder(
        lum: ByteArray,
        w: Int,
        h: Int,
        threshold: Int,
        cx: Int,
        startY: Int,
        estMod: Float
    ): Float? {
        if (cx !in 0 until w) return null
        fun darkAt(py: Int) = (lum[py * w + cx].toInt() and 0xFF) < threshold
        var y = startY
        while (y >= 0 && darkAt(y)) y--
        val topCenter = y + 1
        var yUp = y
        while (yUp >= 0 && !darkAt(yUp)) yUp--
        val whiteUp = y - yUp
        var yTopDark = yUp
        while (yTopDark >= 0 && darkAt(yTopDark)) yTopDark--
        val darkUp = yUp - yTopDark

        y = startY
        while (y < h && darkAt(y)) y++
        val bottomCenter = y - 1
        val centerDark = bottomCenter - topCenter + 1
        var yDn = y
        while (yDn < h && !darkAt(yDn)) yDn++
        val whiteDn = yDn - y
        var yBotDark = yDn
        while (yBotDark < h && darkAt(yBotDark)) yBotDark++
        val darkDn = yBotDark - yDn

        val runs = intArrayOf(darkUp, whiteUp, centerDark, whiteDn, darkDn)
        if (!matchesFinderRatio(runs)) return null
        val vMod = runs.sum() / 7f
        if (kotlin.math.abs(vMod - estMod) > estMod * 0.45f) return null
        return (topCenter + bottomCenter) / 2f
    }

    private fun mergeFinderCandidate(list: MutableList<FinderCenter>, c: FinderCenter) {
        for (i in list.indices) {
            val e = list[i]
            val dist = kotlin.math.hypot((e.x - c.x).toDouble(), (e.y - c.y).toDouble())
            if (dist < maxOf(e.moduleSize, c.moduleSize) * 2.5) {
                list[i] = FinderCenter((e.x + c.x) / 2f, (e.y + c.y) / 2f, (e.moduleSize + c.moduleSize) / 2f)
                return
            }
        }
        if (list.size < 64) {
            list += c
        }
    }

    private fun tryDecodeFromFinders(
        lum: ByteArray,
        w: Int,
        h: Int,
        threshold: Int,
        centers: List<FinderCenter>
    ): String? {
        // Identify top-left (right-angle vertex), top-right, and bottom-left among triplets
        val top = centers.take(6)
        for (i in top.indices) {
            for (j in i + 1 until top.size) {
                for (k in j + 1 until top.size) {
                    val pts = listOf(top[i], top[j], top[k])
                    val d01 = hypot(pts[0], pts[1])
                    val d12 = hypot(pts[1], pts[2])
                    val d02 = hypot(pts[0], pts[2])
                    val (tl, a, b) = when {
                        d12 >= d01 && d12 >= d02 -> Triple(pts[0], pts[1], pts[2])
                        d02 >= d01 && d02 >= d12 -> Triple(pts[1], pts[0], pts[2])
                        else -> Triple(pts[2], pts[0], pts[1])
                    }
                    // Cross product determines clockwise orientation (top-right vs bottom-left)
                    val cross = (a.x - tl.x) * (b.y - tl.y) - (a.y - tl.y) * (b.x - tl.x)
                    val (tr, bl) = if (cross > 0) a to b else b to a
                    val avgMod = (tl.moduleSize + tr.moduleSize + bl.moduleSize) / 3f
                    if (avgMod <= 0.5f) continue
                    val estSpan = ((hypot(tl, tr) + hypot(tl, bl)) / 2f) / avgMod + 7f
                    val bestSpec = SPECS.minByOrNull { kotlin.math.abs(it.size - estSpan) } ?: continue
                    if (kotlin.math.abs(bestSpec.size - estSpan) > 3.5f) continue

                    val spanModules = (bestSpec.size - 7).toFloat()
                    val ux = (tr.x - tl.x) / spanModules
                    val uy = (tr.y - tl.y) / spanModules
                    val vx = (bl.x - tl.x) / spanModules
                    val vy = (bl.y - tl.y) / spanModules
                    val originX = tl.x - 3f * ux - 3f * vx
                    val originY = tl.y - 3f * uy - 3f * vy

                    val decoded = decodeModules(bestSpec.size) { row, col ->
                        val px = (originX + col * ux + row * vx).toInt().coerceIn(0, w - 1)
                        val py = (originY + col * uy + row * vy).toInt().coerceIn(0, h - 1)
                        (lum[py * w + px].toInt() and 0xFF) < threshold
                    }
                    if (decoded != null) return decoded
                }
            }
        }
        return null
    }

    private fun hypot(a: FinderCenter, b: FinderCenter): Float =
        kotlin.math.hypot((a.x - b.x).toDouble(), (a.y - b.y).toDouble()).toFloat()

    private fun buildReservedMask(spec: VerSpec): BooleanArray {
        val size = spec.size
        val res = BooleanArray(size * size)
        fun mark(r: Int, c: Int) {
            if (r in 0 until size && c in 0 until size) res[r * size + c] = true
        }
        fun markFinder(top: Int, left: Int) {
            for (r in -1..7) for (c in -1..7) mark(top + r, left + c)
        }
        markFinder(0, 0)
        markFinder(0, size - 7)
        markFinder(size - 7, 0)
        for (i in 8 until size - 8) {
            mark(6, i)
            mark(i, 6)
        }
        spec.align?.let { center ->
            for (r in -2..2) for (c in -2..2) mark(center + r, center + c)
        }
        for (i in 0..8) {
            mark(8, i)
            mark(i, 8)
        }
        for (i in 0..7) {
            mark(8, size - 1 - i)
            mark(size - 1 - i, 8)
        }
        mark(size - 8, 8)
        return res
    }

    private fun readFormatBits(size: Int, isDark: (Int, Int) -> Boolean): Int {
        var bits = 0
        val coords = listOf(
            8 to 0, 8 to 1, 8 to 2, 8 to 3, 8 to 4, 8 to 5, 8 to 7, 8 to 8,
            7 to 8, 5 to 8, 4 to 8, 3 to 8, 2 to 8, 1 to 8, 0 to 8
        )
        for ((r, c) in coords) {
            bits = (bits shl 1) or if (isDark(r, c)) 1 else 0
        }
        return bits
    }

    private fun maskMatches(mask: Int, r: Int, c: Int): Boolean = when (mask) {
        0 -> (r + c) % 2 == 0
        1 -> r % 2 == 0
        2 -> c % 3 == 0
        3 -> (r + c) % 3 == 0
        4 -> ((r / 2) + (c / 3)) % 2 == 0
        5 -> ((r * c) % 2) + ((r * c) % 3) == 0
        6 -> (((r * c) % 2) + ((r * c) % 3)) % 2 == 0
        else -> (((r + c) % 2) + ((r * c) % 3)) % 2 == 0
    }

    private fun extractCodewords(
        spec: VerSpec,
        reserved: BooleanArray,
        mask: Int,
        isDark: (Int, Int) -> Boolean
    ): ByteArray {
        val size = spec.size
        val totalCodewords = spec.dataBytes + spec.ecBytes
        val out = ByteArray(totalCodewords)
        var bitIdx = 0
        var upward = true
        var col = size - 1
        while (col > 0) {
            if (col == 6) col--
            val rows = if (upward) (size - 1 downTo 0) else (0 until size)
            for (row in rows) {
                for (dc in 0..1) {
                    val c = col - dc
                    if (reserved[row * size + c]) continue
                    val raw = isDark(row, c)
                    val bit = if (maskMatches(mask, row, c)) !raw else raw
                    val bytePos = bitIdx / 8
                    if (bytePos < out.size) {
                        if (bit) out[bytePos] = (out[bytePos].toInt() or (1 shl (7 - (bitIdx % 8)))).toByte()
                    }
                    bitIdx++
                }
            }
            upward = !upward
            col -= 2
        }
        return out
    }

    private fun recoverDataBytes(spec: VerSpec, allCodewords: ByteArray): ByteArray? {
        return if (spec.ver == 6) {
            val b1 = ByteArray(68 + 18)
            val b2 = ByteArray(68 + 18)
            var idx = 0
            for (i in 0 until 68) {
                b1[i] = allCodewords[idx++]
                b2[i] = allCodewords[idx++]
            }
            for (i in 0 until 18) {
                b1[68 + i] = allCodewords[idx++]
                b2[68 + i] = allCodewords[idx++]
            }
            if (!rsCorrectInPlace(b1, 18) || !rsCorrectInPlace(b2, 18)) return null
            b1.copyOfRange(0, 68) + b2.copyOfRange(0, 68)
        } else {
            val copy = allCodewords.copyOf()
            if (!rsCorrectInPlace(copy, spec.ecBytes)) return null
            copy.copyOfRange(0, spec.dataBytes)
        }
    }

    /**
     * Reed-Solomon syndrome check & single/multi-symbol correction over GF(2^8) (poly 0x11D).
     * Returns true if zero errors or errors were successfully corrected.
     */
    private fun rsCorrectInPlace(block: ByteArray, ecCount: Int): Boolean {
        val n = block.size
        val syndromes = IntArray(ecCount)
        var hasError = false
        for (i in 0 until ecCount) {
            var eval = 0
            val root = GF_EXP[i]
            for (b in block) {
                eval = gfMul(eval, root) xor (b.toInt() and 0xFF)
            }
            syndromes[i] = eval
            if (eval != 0) hasError = true
        }
        if (!hasError) return true

        // Berlekamp-Massey error-locator polynomial (standard GF(2^8) formulation)
        var sigma = intArrayOf(1)
        var bPoly = intArrayOf(1)
        var lReg = 0
        var mShift = 1
        var bDelta = 1
        for (i in 0 until ecCount) {
            var delta = syndromes[i]
            for (j in 1..lReg) {
                if (j < sigma.size) {
                    delta = delta xor gfMul(sigma[j], syndromes[i - j])
                }
            }
            if (delta == 0) {
                mShift += 1
            } else {
                if (bDelta == 0) return false
                val factor = gfMul(delta, gfInv(bDelta))
                val shiftedB = IntArray(bPoly.size + mShift)
                for (j in bPoly.indices) shiftedB[j + mShift] = gfMul(bPoly[j], factor)
                val nextSigma = IntArray(maxOf(sigma.size, shiftedB.size))
                for (j in sigma.indices) nextSigma[j] = nextSigma[j] xor sigma[j]
                for (j in shiftedB.indices) nextSigma[j] = nextSigma[j] xor shiftedB[j]
                if (2 * lReg <= i) {
                    bPoly = sigma
                    lReg = i + 1 - lReg
                    bDelta = delta
                    mShift = 1
                } else {
                    mShift += 1
                }
                sigma = nextSigma
            }
        }
        val errCount = lReg
        if (errCount <= 0 || errCount > ecCount / 2) return false

        // Chien search for error positions
        val errPositions = mutableListOf<Int>()
        for (pos in 0 until n) {
            val invX = GF_EXP[(255 - (n - 1 - pos)) % 255]
            var eval = 0
            var pwr = 1
            for (coef in sigma) {
                eval = eval xor gfMul(coef, pwr)
                pwr = gfMul(pwr, invX)
            }
            if (eval == 0) errPositions += pos
        }
        if (errPositions.size != errCount) return false

        // Forney algorithm for error magnitudes (QR generator uses first consecutive root b = 0: alpha^0..alpha^(ec-1))
        val omega = IntArray(ecCount)
        for (i in 0 until ecCount) {
            var acc = 0
            for (j in 0 until minOf(sigma.size, i + 1)) {
                acc = acc xor gfMul(sigma[j], syndromes[i - j])
            }
            omega[i] = acc
        }
        for (pos in errPositions) {
            val xi = GF_EXP[(n - 1 - pos) % 255]
            if (xi == 0) return false
            val xiInv = gfInv(xi)
            var num = 0
            var pwr = 1
            for (i in 0 until errCount) {
                num = num xor gfMul(omega[i], pwr)
                pwr = gfMul(pwr, xiInv)
            }
            var den = 0
            var oddPwr = 1
            var j = 1
            while (j < sigma.size) {
                den = den xor gfMul(sigma[j], oddPwr)
                oddPwr = gfMul(oddPwr, gfMul(xiInv, xiInv))
                j += 2
            }
            if (den == 0) return false
            val mag = gfMul(xi, gfMul(num, gfInv(den)))
            block[pos] = ((block[pos].toInt() and 0xFF) xor mag).toByte()
        }

        // Re-verify syndromes are all zero after correction
        for (i in 0 until ecCount) {
            var eval = 0
            val root = GF_EXP[i]
            for (b in block) eval = gfMul(eval, root) xor (b.toInt() and 0xFF)
            if (eval != 0) return false
        }
        return true
    }

    private fun parseByteModePayload(data: ByteArray): String? {
        if (data.size < 2) return null
        val mode = (data[0].toInt() and 0xF0) ushr 4
        if (mode != 0b0100) return null // Byte mode
        val length = ((data[0].toInt() and 0x0F) shl 4) or ((data[1].toInt() and 0xF0) ushr 4)
        if (length <= 0 || length > data.size - 2) return null
        val bytes = ByteArray(length)
        for (i in 0 until length) {
            val hi = (data[1 + i].toInt() and 0x0F) shl 4
            val lo = (data[2 + i].toInt() and 0xF0) ushr 4
            bytes[i] = (hi or lo).toByte()
        }
        return bytes.decodeToString()
    }
}
