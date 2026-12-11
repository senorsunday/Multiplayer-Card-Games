package com.cardgames.core.model

/**
 * Pure-Kotlin, zero-dependency ISO/IEC 18004 QR Code decoder for versions 1..40 at EC levels L
 * and M, in byte or alphanumeric mode ([QrCodeMatrix], [QrCodeEncoder.QrMatrix] and camera frames),
 * for offline in-app Room Invite (`mcg://join?...` / `MCGJ2:`), Turn Sync (`MCGT2:`), and House-Rule (`MCG1:`)
 * camera scanning (Issue #53).
 *
 * Supports both direct matrix decoding ([decodeMatrix]) and camera luminance frame decoding ([decodeGrayscale]).
 * Camera frames are sampled through a perspective transform fitted to the three finder patterns and
 * the bottom-right alignment pattern, with the affine grid as a fallback.
 */
object QrCodeDecoder {

    private enum class EcLevel { L, M }

    private data class VerSpec(
        val ver: Int,
        val size: Int,
        val ecLevel: EcLevel,
        val ecPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int,
        val g2Data: Int,
        val alignCenters: IntArray
    ) {
        val dataBytes: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
        val ecBytes: Int get() = (g1Blocks + g2Blocks) * ecPerBlock
    }

    private fun specsFor(level: EcLevel, ecc: QrTables.Ecc): List<VerSpec> =
        (QrTables.MIN_VERSION..QrTables.MAX_VERSION).map { v ->
            val t = QrTables.spec(v, ecc)
            VerSpec(v, t.size, level, t.ecPerBlock, t.g1Blocks, t.g1Data, t.g2Blocks, t.g2Data, t.alignment)
        }

    private val SPECS_L = specsFor(EcLevel.L, QrTables.Ecc.L)
    private val SPECS_M = specsFor(EcLevel.M, QrTables.Ecc.M)

    /** One candidate per symbol size, for estimating the grid from a camera frame. */
    private val SPECS = SPECS_M
    private val SPECS_BY_SIZE = (SPECS_L + SPECS_M).groupBy { it.size }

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
     * Decodes a [QrCodeMatrix] (Versions 1..6, EC Level L) into its UTF-8 payload.
     */
    fun decodeMatrix(matrix: QrCodeMatrix): String? =
        decodeModules(matrix.size) { r, c -> matrix.isDark(r, c) }

    /**
     * Decodes a high-capacity [QrCodeEncoder.QrMatrix] (Versions 1..40, EC Level L or M) into its payload.
     */
    fun decodeMatrix(matrix: QrCodeEncoder.QrMatrix): String? =
        decodeModules(matrix.size) { r, c -> matrix.isDark(c, r) }

    fun decodeModules(size: Int, isDark: (row: Int, col: Int) -> Boolean): String? {
        val candidates = SPECS_BY_SIZE[size] ?: return null

        // Read 15-bit format info (EC level bits 14..13, mask pattern bits 12..10 after XOR 0x5412)
        val rawFormat = readFormatBits(size, isDark)
        val unmaskedFormat = rawFormat xor 0x5412
        val ecBits = (unmaskedFormat ushr 13) and 0x03
        val preferredEc = if (ecBits == 0b00) EcLevel.M else EcLevel.L
        val maskPattern = (unmaskedFormat ushr 10) and 0x07

        val orderedSpecs = candidates.sortedBy { if (it.ecLevel == preferredEc) 0 else 1 }
        val triedMasks = listOf(maskPattern) + (0..7).filter { it != maskPattern }
        for (spec in orderedSpecs) {
            val reserved = buildReservedMask(spec)
            for (mask in triedMasks) {
                val codewords = extractCodewords(spec, reserved, mask, isDark)
                val dataBytes = recoverDataBytes(spec, codewords) ?: continue
                val decoded = parsePayload(dataBytes, spec.ver)
                if (decoded != null) return decoded
            }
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

        // Coarse row sampling first for speed; if that misses small symbols' finder bands, retry denser.
        val coarseSkip = maxOf(1, height / 120)
        val denseSkip = maxOf(1, height / 360)
        val rowSkips = if (denseSkip < coarseSkip) intArrayOf(coarseSkip, denseSkip) else intArrayOf(coarseSkip)
        for (rowSkip in rowSkips) {
            for (delta in intArrayOf(0, -18, 18)) {
                val threshold = (baseThreshold + delta).coerceIn(30, 225)
                val centers = findFinderCenters(luminance, width, height, threshold, rowSkip)
                if (centers.size < 3) continue
                val decoded = tryDecodeFromFinders(luminance, width, height, threshold, centers)
                if (decoded != null) return decoded
            }
        }
        return null
    }

    private data class FinderCenter(val x: Float, val y: Float, val moduleSize: Float, val hits: Int = 1)

    private fun findFinderCenters(lum: ByteArray, w: Int, h: Int, threshold: Int, rowSkip: Int): List<FinderCenter> {
        val candidates = mutableListOf<FinderCenter>()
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
                                // Pixel-index center (the vertical check returns index coordinates too).
                                val cx = x - runs[4] - runs[3] - runs[2] / 2f - 0.5f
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
        // Bound every vertical scan segment to a small multiple of estMod so striped non-QR frames
        // cannot degrade into O(h) work per horizontal candidate.
        val maxCenter = (estMod * 7f).toInt().coerceAtLeast(16)
        val maxBand = (estMod * 3f).toInt().coerceAtLeast(8)

        var y = startY
        val minCenterY = (startY - maxCenter).coerceAtLeast(0)
        while (y >= minCenterY && darkAt(y)) y--
        if (y >= 0 && darkAt(y)) return null
        val topCenter = y + 1

        var yUp = y
        val minWhiteUpY = (y - maxBand).coerceAtLeast(0)
        while (yUp >= minWhiteUpY && !darkAt(yUp)) yUp--
        if (yUp >= 0 && !darkAt(yUp)) return null
        val whiteUp = y - yUp
        if (whiteUp <= 0) return null

        var yTopDark = yUp
        val minDarkUpY = (yUp - maxBand).coerceAtLeast(0)
        while (yTopDark >= minDarkUpY && darkAt(yTopDark)) yTopDark--
        if (yTopDark >= 0 && darkAt(yTopDark)) return null
        val darkUp = yUp - yTopDark
        if (darkUp <= 0) return null

        y = startY
        val maxCenterY = (topCenter + maxCenter).coerceAtMost(h - 1)
        while (y <= maxCenterY && darkAt(y)) y++
        if (y < h && darkAt(y)) return null
        val bottomCenter = y - 1
        val centerDark = bottomCenter - topCenter + 1

        var yDn = y
        val maxWhiteDnY = (y + maxBand).coerceAtMost(h - 1)
        while (yDn <= maxWhiteDnY && !darkAt(yDn)) yDn++
        if (yDn < h && !darkAt(yDn)) return null
        val whiteDn = yDn - y
        if (whiteDn <= 0) return null

        var yBotDark = yDn
        val maxDarkDnY = (yDn + maxBand).coerceAtMost(h - 1)
        while (yBotDark <= maxDarkDnY && darkAt(yBotDark)) yBotDark++
        if (yBotDark < h && darkAt(yBotDark)) return null
        val darkDn = yBotDark - yDn
        if (darkDn <= 0) return null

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
                val n = e.hits + c.hits
                list[i] = FinderCenter(
                    x = (e.x * e.hits + c.x * c.hits) / n,
                    y = (e.y * e.hits + c.y * c.hits) / n,
                    moduleSize = (e.moduleSize * e.hits + c.moduleSize * c.hits) / n,
                    hits = n
                )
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
        // Identify top-left (right-angle vertex), top-right, and bottom-left among highest-confidence triplets
        val top = centers.sortedByDescending { it.hits }.take(8)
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
                    // Only spend time hunting the alignment pattern for triplets shaped like a QR code.
                    val armA = hypot(tl, tr)
                    val armB = hypot(tl, bl)
                    val cosAngle = ((tr.x - tl.x) * (bl.x - tl.x) + (tr.y - tl.y) * (bl.y - tl.y)) / (armA * armB)
                    val mods = listOf(tl.moduleSize, tr.moduleSize, bl.moduleSize)
                    val plausibleSquare = armA / armB in 0.6f..1.67f && kotlin.math.abs(cosAngle) < 0.5f &&
                        mods.max() / mods.min() < 1.8f
                    val estSpan = ((hypot(tl, tr) + hypot(tl, bl)) / 2f) / avgMod + 7f
                    val spanTol = maxOf(4.5f, estSpan * 0.12f)
                    val candidateSpecs = SPECS
                        .filter { kotlin.math.abs(it.size - estSpan) <= spanTol }
                        .sortedBy { kotlin.math.abs(it.size - estSpan) }
                    for (bestSpec in candidateSpecs) {
                        val spanModules = (bestSpec.size - 7).toFloat()
                        val ux = (tr.x - tl.x) / spanModules
                        val uy = (tr.y - tl.y) / spanModules
                        val vx = (bl.x - tl.x) / spanModules
                        val vy = (bl.y - tl.y) / spanModules
                        val originX = tl.x - 3f * ux - 3f * vx
                        val originY = tl.y - 3f * uy - 3f * vy

                        fun dark(x: Double, y: Double): Boolean {
                            val px = kotlin.math.round(x).toInt().coerceIn(0, w - 1)
                            val py = kotlin.math.round(y).toInt().coerceIn(0, h - 1)
                            return (lum[py * w + px].toInt() and 0xFF) < threshold
                        }
                        // Perspective first: a phone camera rarely looks at the code square-on, and on a
                        // dense code the affine grid drifts by more than a module towards the far corner.
                        val alignment = if (bestSpec.ver >= 2 && plausibleSquare) {
                            findBottomRightAlignment(bestSpec.size, originX, originY, ux, uy, vx, vy, avgMod, ::dark)
                        } else null
                        if (alignment != null) {
                            val n = bestSpec.size
                            val warp = Homography.fromPoints(
                                doubleArrayOf(3.0, 3.0, n - 4.0, 3.0, 3.0, n - 4.0, n - 7.0, n - 7.0),
                                doubleArrayOf(
                                    tl.x.toDouble(), tl.y.toDouble(), tr.x.toDouble(), tr.y.toDouble(),
                                    bl.x.toDouble(), bl.y.toDouble(), alignment.first, alignment.second
                                )
                            )
                            if (warp != null) {
                                val decoded = decodeModules(n) { row, col ->
                                    val (x, y) = warp.map(col.toDouble(), row.toDouble())
                                    dark(x, y)
                                }
                                if (decoded != null) return decoded
                            }
                        }
                        val decoded = decodeModules(bestSpec.size) { row, col ->
                            dark((originX + col * ux + row * vx).toDouble(), (originY + col * uy + row * vy).toDouble())
                        }
                        if (decoded != null) return decoded
                    }
                }
            }
        }
        return null
    }

    /**
     * Finds the bottom-right alignment pattern (module centre (size-7, size-7)) near where the
     * affine grid predicts it. A match is a dark centre, a light 3x3 ring and a dark 5x5 ring,
     * sampled along the module axes. Under perspective the far corner's modules look smaller (or
     * larger), so the rings are tried at a few scales. Returns its pixel centre, or null.
     */
    private fun findBottomRightAlignment(
        size: Int, originX: Float, originY: Float, ux: Float, uy: Float, vx: Float, vy: Float,
        moduleSize: Float, dark: (Double, Double) -> Boolean
    ): Pair<Double, Double>? {
        val m = (size - 7).toDouble()
        val px = originX + m * ux + m * vx
        val py = originY + m * uy + m * vy
        val wantedRadius = maxOf(4.0 * moduleSize, size * 0.2 * moduleSize).coerceAtMost(600.0)
        fun score(cx: Double, cy: Double, k: Double): Int {
            var s = 0
            if (dark(cx, cy)) s++
            for (dr in -2..2) for (dc in -2..2) {
                val ring = maxOf(kotlin.math.abs(dr), kotlin.math.abs(dc))
                if (ring == 0) continue
                val x = cx + k * (dc * ux + dr * vx)
                val y = cy + k * (dc * uy + dr * vy)
                if (dark(x, y) == (ring == 2)) s++
            }
            return s
        }
        // Coarse pass half a module apart, then a fine pass around the best coarse hit. The coarse
        // pass has a fixed budget of positions over all scales, so a dense candidate that won't decode
        // can't hold up the rest of the scan: past it the step grows (up to a whole module, which still
        // lands inside the pattern's dark centre ring), and only then does the radius shrink.
        val scales = doubleArrayOf(1.0, 0.9, 1.1, 0.8, 1.25, 0.7, 0.6)
        val perScale = ALIGNMENT_SEARCH_BUDGET / scales.size
        val side = kotlin.math.sqrt(perScale.toDouble())
        val coarse = maxOf(1.0, moduleSize / 2.0, minOf(moduleSize.toDouble(), 2.0 * wantedRadius / side))
        val radius = minOf(wantedRadius, coarse * side / 2.0)
        var best = -1
        var bestX = px
        var bestY = py
        var bestK = 1.0
        for (k in scales) {
            var dy = -radius
            while (dy <= radius) {
                var dx = -radius
                while (dx <= radius) {
                    val sc = score(px + dx, py + dy, k)
                    if (sc > best) {
                        best = sc; bestX = px + dx; bestY = py + dy; bestK = k
                    }
                    dx += coarse
                }
                dy += coarse
            }
            if (best >= 24) break
        }
        if (best < 19) return null
        var fineBest = -1
        var sumX = 0.0
        var sumY = 0.0
        var hits = 0
        var dy = -coarse
        while (dy <= coarse) {
            var dx = -coarse
            while (dx <= coarse) {
                val sc = score(bestX + dx, bestY + dy, bestK)
                if (sc > fineBest) {
                    fineBest = sc; sumX = bestX + dx; sumY = bestY + dy; hits = 1
                } else if (sc == fineBest) {
                    sumX += bestX + dx; sumY += bestY + dy; hits++
                }
                dx += 1.0
            }
            dy += 1.0
        }
        // 25 samples in all; allow a few misreads from blur, noise and the skew of the far corner.
        if (fineBest < 21) return null
        return (sumX / hits) to (sumY / hits)
    }

    /** Projective map from module coordinates to pixels, solved from four point pairs. */
    private class Homography(private val h: DoubleArray) {
        fun map(x: Double, y: Double): Pair<Double, Double> {
            val d = h[6] * x + h[7] * y + 1.0
            return ((h[0] * x + h[1] * y + h[2]) / d) to ((h[3] * x + h[4] * y + h[5]) / d)
        }

        companion object {
            fun fromPoints(src: DoubleArray, dst: DoubleArray): Homography? {
                val a = Array(8) { DoubleArray(9) }
                for (i in 0 until 4) {
                    val x = src[2 * i]
                    val y = src[2 * i + 1]
                    val u = dst[2 * i]
                    val v = dst[2 * i + 1]
                    a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                    a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
                }
                for (col in 0 until 8) {
                    var pivot = col
                    for (r in col + 1 until 8) if (kotlin.math.abs(a[r][col]) > kotlin.math.abs(a[pivot][col])) pivot = r
                    if (kotlin.math.abs(a[pivot][col]) < 1e-12) return null
                    val tmp = a[col]; a[col] = a[pivot]; a[pivot] = tmp
                    for (r in 0 until 8) {
                        if (r == col) continue
                        val f = a[r][col] / a[col][col]
                        if (f == 0.0) continue
                        for (c in col until 9) a[r][c] -= f * a[col][c]
                    }
                }
                return Homography(DoubleArray(8) { a[it][8] / a[it][it] })
            }
        }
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
        if (spec.alignCenters.isNotEmpty()) {
            for (cy in spec.alignCenters) {
                for (cx in spec.alignCenters) {
                    val overlapsFinder =
                        (cx == 6 && cy == 6) ||
                            (cx == 6 && cy == size - 7) ||
                            (cx == size - 7 && cy == 6)
                    if (overlapsFinder) continue
                    for (r in -2..2) for (c in -2..2) mark(cy + r, cx + c)
                }
            }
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
        if (spec.ver >= 7) {
            for (i in 0 until 6) {
                for (j in 0 until 3) {
                    mark(i, size - 11 + j)
                    mark(size - 11 + j, i)
                }
            }
        }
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
        val totalBlocks = spec.g1Blocks + spec.g2Blocks
        if (allCodewords.size < spec.dataBytes + spec.ecBytes) return null
        val dataLens = IntArray(totalBlocks) { b ->
            if (b < spec.g1Blocks) spec.g1Data else spec.g2Data
        }
        val blocks = Array(totalBlocks) { b -> ByteArray(dataLens[b] + spec.ecPerBlock) }
        val maxDataLen = maxOf(spec.g1Data, spec.g2Data)
        var idx = 0
        for (i in 0 until maxDataLen) {
            for (b in 0 until totalBlocks) {
                if (i < dataLens[b]) {
                    blocks[b][i] = allCodewords[idx++]
                }
            }
        }
        for (i in 0 until spec.ecPerBlock) {
            for (b in 0 until totalBlocks) {
                blocks[b][dataLens[b] + i] = allCodewords[idx++]
            }
        }
        val out = ByteArray(spec.dataBytes)
        var outPos = 0
        for (b in 0 until totalBlocks) {
            if (!rsCorrectInPlace(blocks[b], spec.ecPerBlock)) return null
            blocks[b].copyInto(out, outPos, 0, dataLens[b])
            outPos += dataLens[b]
        }
        return out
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

    private fun parsePayload(data: ByteArray, ver: Int): String? {
        if (data.isEmpty()) return null
        val mode = (data[0].toInt() and 0xF0) ushr 4
        return if (mode == 0b0010) parseAlphanumericPayload(data, ver) else parseByteModePayload(data, ver)
    }

    private fun parseAlphanumericPayload(data: ByteArray, ver: Int): String? {
        var bitPos = 4
        fun read(n: Int): Int? {
            if (bitPos + n > data.size * 8) return null
            var v = 0
            repeat(n) {
                val bit = (data[bitPos ushr 3].toInt() ushr (7 - (bitPos and 7))) and 1
                v = (v shl 1) or bit
                bitPos++
            }
            return v
        }
        val length = read(QrTables.alphanumericCountBits(ver)) ?: return null
        if (length <= 0) return null
        val sb = StringBuilder(length)
        while (sb.length + 1 < length) {
            val pair = read(11) ?: return null
            if (pair >= 45 * 45) return null
            sb.append(QrTables.ALPHANUMERIC[pair / 45]).append(QrTables.ALPHANUMERIC[pair % 45])
        }
        if (sb.length < length) {
            val single = read(6) ?: return null
            if (single >= 45) return null
            sb.append(QrTables.ALPHANUMERIC[single])
        }
        return sb.toString()
    }

    private fun parseByteModePayload(data: ByteArray, ver: Int): String? {
        if (data.size < 2) return null
        val mode = (data[0].toInt() and 0xF0) ushr 4
        if (mode != 0b0100) return null // Byte mode
        val length: Int
        val startByte: Int
        if (ver <= 9) {
            length = ((data[0].toInt() and 0x0F) shl 4) or ((data[1].toInt() and 0xF0) ushr 4)
            startByte = 1
            if (length <= 0 || length > data.size - 2) return null
        } else {
            if (data.size < 3) return null
            length = ((data[0].toInt() and 0x0F) shl 12) or
                ((data[1].toInt() and 0xFF) shl 4) or
                ((data[2].toInt() and 0xF0) ushr 4)
            startByte = 2
            if (length <= 0 || length > data.size - 3) return null
        }
        val bytes = ByteArray(length)
        for (i in 0 until length) {
            val hi = (data[startByte + i].toInt() and 0x0F) shl 4
            val lo = (data[startByte + 1 + i].toInt() and 0xF0) ushr 4
            bytes[i] = (hi or lo).toByte()
        }
        return bytes.decodeToString()
    }
}

/** Positions the bottom-right alignment search may score per candidate size (about 25 reads each). */
private const val ALIGNMENT_SEARCH_BUDGET = 28_000
