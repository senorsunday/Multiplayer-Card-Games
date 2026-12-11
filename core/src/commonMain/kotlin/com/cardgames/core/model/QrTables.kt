package com.cardgames.core.model

/**
 * ISO/IEC 18004 symbol structure for versions 1–40 at error-correction levels L and M, computed
 * from the standard's block tables (the same two tables every QR library carries) so the encoder
 * and the decoder agree on every version.
 */
internal object QrTables {
    enum class Ecc(val formatBits: Int) { L(1), M(0) }

    const val MIN_VERSION = 1
    const val MAX_VERSION = 40

    private val ECC_PER_BLOCK = mapOf(
        Ecc.L to intArrayOf(-1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30),
        Ecc.M to intArrayOf(-1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28)
    )
    private val NUM_BLOCKS = mapOf(
        Ecc.L to intArrayOf(-1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25),
        Ecc.M to intArrayOf(-1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49)
    )

    data class Spec(
        val version: Int,
        val ecc: Ecc,
        val size: Int,
        val ecPerBlock: Int,
        val g1Blocks: Int,
        val g1Data: Int,
        val g2Blocks: Int,
        val g2Data: Int,
        val alignment: IntArray
    ) {
        val dataCodewords: Int get() = g1Blocks * g1Data + g2Blocks * g2Data
        val ecCodewords: Int get() = (g1Blocks + g2Blocks) * ecPerBlock
    }

    fun sizeOf(version: Int): Int = version * 4 + 17

    /** Modules left for data and error correction after all function patterns. */
    fun rawDataModules(version: Int): Int {
        var result = (16 * version + 128) * version + 64
        if (version >= 2) {
            val numAlign = version / 7 + 2
            result -= (25 * numAlign - 10) * numAlign - 55
            if (version >= 7) result -= 36
        }
        return result
    }

    fun alignmentPositions(version: Int): IntArray {
        if (version == 1) return IntArray(0)
        val numAlign = version / 7 + 2
        val step = if (version == 32) 26 else (version * 4 + numAlign * 2 + 1) / (numAlign * 2 - 2) * 2
        val size = sizeOf(version)
        val result = IntArray(numAlign)
        result[0] = 6
        for (i in 1 until numAlign) result[i] = size - 7 - (numAlign - 1 - i) * step
        return result
    }

    /** Every version and ECC level, built once (thread-safe) so encoders and decoders only read it. */
    private val specs: List<Spec> by lazy {
        (MIN_VERSION..MAX_VERSION).flatMap { v -> Ecc.entries.map { buildSpec(v, it) } }
    }

    fun spec(version: Int, ecc: Ecc): Spec {
        require(version in MIN_VERSION..MAX_VERSION) { "QR version out of range: $version" }
        return specs[(version - MIN_VERSION) * Ecc.entries.size + ecc.ordinal]
    }

    private fun buildSpec(version: Int, ecc: Ecc): Spec {
        val blocks = NUM_BLOCKS.getValue(ecc)[version]
        val ecLen = ECC_PER_BLOCK.getValue(ecc)[version]
        val raw = rawDataModules(version) / 8
        val shortBlocks = blocks - raw % blocks
        val shortLen = raw / blocks
        return Spec(
            version = version,
            ecc = ecc,
            size = sizeOf(version),
            ecPerBlock = ecLen,
            g1Blocks = shortBlocks,
            g1Data = shortLen - ecLen,
            g2Blocks = blocks - shortBlocks,
            g2Data = shortLen - ecLen + 1,
            alignment = alignmentPositions(version)
        )
    }

    /** Bits used by the character-count field of a byte (8-bit) segment. */
    fun byteCountBits(version: Int): Int = if (version <= 9) 8 else 16

    /** Bits used by the character-count field of an alphanumeric segment. */
    fun alphanumericCountBits(version: Int): Int = when {
        version <= 9 -> 9
        version <= 26 -> 11
        else -> 13
    }

    const val ALPHANUMERIC = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ $%*+-./:"

    fun isAlphanumeric(text: String): Boolean = text.all { ALPHANUMERIC.indexOf(it) >= 0 }

    /** Data bits a single segment of [text] needs at [version], or null if its count field overflows. */
    fun segmentBits(text: String, alphanumeric: Boolean, version: Int): Int? = if (alphanumeric) {
        val countBits = alphanumericCountBits(version)
        if (text.length >= (1 shl countBits)) null else 4 + countBits + (text.length / 2) * 11 + (text.length % 2) * 6
    } else {
        val bytes = text.encodeToByteArray().size
        val countBits = byteCountBits(version)
        if (bytes >= (1 shl countBits)) null else 4 + countBits + bytes * 8
    }
}
