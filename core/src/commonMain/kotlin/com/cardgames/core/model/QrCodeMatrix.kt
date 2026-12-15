package com.cardgames.core.model

/**
 * Compact ISO/IEC 18004 QR Code matrix view (Versions 1..6, up to [MAX_BYTE_CAPACITY] UTF-8 bytes)
 * for offline Room Code, Deep-Link, and House-Rule (`MCG1:...`) QR generation (Issue #16).
 *
 * Delegates all encoding, Reed-Solomon error correction, and mask selection to [QrCodeEncoder] so
 * both matrix interfaces share a single encoder implementation.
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

        fun encode(text: String): QrCodeMatrix {
            val payload = text.encodeToByteArray()
            // Reject rather than truncate: a truncated invite would scan as valid but lose fields.
            require(payload.size <= MAX_BYTE_CAPACITY) {
                "QR payload of ${payload.size} bytes exceeds the $MAX_BYTE_CAPACITY-byte capacity"
            }
            val encoded = QrCodeEncoder.encode(text)
            return QrCodeMatrix(version = encoded.version, size = encoded.size, modules = encoded.modules)
        }
    }
}
