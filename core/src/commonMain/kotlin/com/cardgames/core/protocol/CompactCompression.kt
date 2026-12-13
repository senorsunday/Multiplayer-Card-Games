package com.cardgames.core.protocol

import com.cardgames.core.platform.RawDeflate

/**
 * Pure-Kotlin lossless compression wrapper for compact SMS/MMS/RCS, QR, NFC, and ultrasonic
 * invite & turn-sync payloads.
 *
 * Uses a 1-byte algorithm tag followed by payload bytes:
 * - [ALGO_RAW] (`0x00`): uncompressed raw bytes (optimal for tiny payloads)
 * - [ALGO_DEFLATE] (`0x01`): raw Deflate level 9
 *
 * [compressSmallest] compares Raw vs Deflate-9 and returns whichever is strictly smaller.
 */
object CompactCompression {
    const val ALGO_RAW: Byte = 0x00
    const val ALGO_DEFLATE: Byte = 0x01

    fun compressSmallest(input: ByteArray): ByteArray {
        val rawTagged = tag(ALGO_RAW, input)
        val deflated = deflateRaw(input)
        val deflateTagged = tag(ALGO_DEFLATE, deflated)
        return if (deflateTagged.size < rawTagged.size) deflateTagged else rawTagged
    }

    fun decompress(encoded: ByteArray, maxOutputBytes: Int = 512 * 1024): ByteArray {
        require(encoded.isNotEmpty()) { "Compressed payload is empty" }
        val algo = encoded[0]
        val body = encoded.copyOfRange(1, encoded.size)
        return when (algo) {
            ALGO_RAW -> {
                require(body.size <= maxOutputBytes) { "Raw payload exceeds limit ($maxOutputBytes bytes)" }
                body
            }
            ALGO_DEFLATE -> inflateRaw(body, maxOutputBytes)
            else -> throw IllegalArgumentException("Unsupported compression algorithm id: ${algo.toInt() and 0xFF}")
        }
    }

    private fun tag(algo: Byte, payload: ByteArray): ByteArray {
        val out = ByteArray(1 + payload.size)
        out[0] = algo
        payload.copyInto(out, 1)
        return out
    }

    fun deflateRaw(input: ByteArray): ByteArray = RawDeflate.deflate(input)

    fun inflateRaw(input: ByteArray, maxOutputBytes: Int = 512 * 1024): ByteArray = RawDeflate.inflate(input, maxOutputBytes)
}
