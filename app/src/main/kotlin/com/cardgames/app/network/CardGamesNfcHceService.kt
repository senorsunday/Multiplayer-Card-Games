package com.cardgames.app.network

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import java.nio.charset.StandardCharsets

/**
 * In-memory handoff store shared between the foreground UI and [CardGamesNfcHceService].
 * Holding the active `MCGJ2:` join invite or `MCGT1:` turn packet here lets two modern Android
 * devices tap back-to-back via Host Card Emulation (HCE) + ReaderMode without deprecated Android Beam.
 */
object NfcHcePayloadStore {
    /** Custom Application ID (`F0` + ASCII `"MCGAME"` + `0x01`). */
    val AID_BYTES: ByteArray = byteArrayOf(
        0xF0.toByte(), 0x4D, 0x43, 0x47, 0x41, 0x4D, 0x45, 0x01
    )

    /** Payloads automatically expire after 2 minutes to prevent stale invite/turn reads on stray taps. */
    const val DEFAULT_TTL_MS: Long = 120_000L

    @Volatile
    internal var clockMs: () -> Long = { System.currentTimeMillis() }

    @Volatile
    private var storedPayload: ByteArray = ByteArray(0)

    @Volatile
    private var expiresAtMs: Long = 0L

    @Volatile
    var onTapServed: (() -> Unit)? = null

    val activePayload: ByteArray
        get() {
            val payload = storedPayload
            if (payload.isEmpty()) return ByteArray(0)
            if (expiresAtMs > 0L && clockMs() > expiresAtMs) {
                clear()
                return ByteArray(0)
            }
            return payload
        }

    fun setPayloadText(text: String, ttlMs: Long = DEFAULT_TTL_MS, onServed: (() -> Unit)? = null) {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_HCE_PAYLOAD_BYTES) {
            clear()
            return
        }
        storedPayload = bytes
        expiresAtMs = if (ttlMs > 0L) clockMs() + ttlMs else 0L
        onTapServed = onServed
    }

    const val MAX_HCE_PAYLOAD_BYTES: Int = 32 * 1024

    fun clear() {
        storedPayload = ByteArray(0)
        expiresAtMs = 0L
        onTapServed = null
    }
}

/**
 * ISO-DEP Host Card Emulation (HCE) service for Multiplayer Card Games phone-to-phone NFC tap.
 */
class CardGamesNfcHceService : HostApduService() {
    override fun processCommandApdu(commandApdu: ByteArray?, extras: Bundle?): ByteArray {
        val apdu = commandApdu ?: return SW_WRONG_LENGTH
        if (apdu.size < 4) return SW_WRONG_LENGTH

        val cla = apdu[0].toInt() and 0xFF
        val ins = apdu[1].toInt() and 0xFF

        // SELECT AID (00 A4 04 00 Lc AID...)
        if (cla == 0x00 && ins == 0xA4 && apdu[2] == 0x04.toByte()) {
            val expectedAid = NfcHcePayloadStore.AID_BYTES
            if (apdu.size < 5 + expectedAid.size) return SW_FILE_NOT_FOUND
            val lc = apdu[4].toInt() and 0xFF
            if (lc != expectedAid.size || !apdu.copyOfRange(5, 5 + lc).contentEquals(expectedAid)) {
                return SW_FILE_NOT_FOUND
            }
            val payload = NfcHcePayloadStore.activePayload
            if (payload.isEmpty()) return SW_FILE_NOT_FOUND
            val len = payload.size.coerceAtMost(0xFFFF)
            return byteArrayOf(
                ((len ushr 8) and 0xFF).toByte(),
                (len and 0xFF).toByte(),
                0x90.toByte(),
                0x00.toByte()
            )
        }

        // READ BINARY CHUNK (00 B0 offsetHi offsetLo Le)
        if (cla == 0x00 && ins == 0xB0 && apdu.size >= 5) {
            val payload = NfcHcePayloadStore.activePayload
            if (payload.isEmpty()) return SW_FILE_NOT_FOUND
            val offset = ((apdu[2].toInt() and 0xFF) shl 8) or (apdu[3].toInt() and 0xFF)
            val reqLen = (apdu[4].toInt() and 0xFF).let { if (it == 0) 220 else it.coerceAtMost(240) }
            if (offset >= payload.size) return SW_WRONG_LENGTH
            val end = (offset + reqLen).coerceAtMost(payload.size)
            val sliceLen = end - offset
            val out = ByteArray(sliceLen + 2)
            payload.copyInto(out, 0, offset, end)
            out[sliceLen] = 0x90.toByte()
            out[sliceLen + 1] = 0x00.toByte()
            if (end >= payload.size) {
                NfcHcePayloadStore.onTapServed?.invoke()
            }
            return out
        }

        return SW_INS_NOT_SUPPORTED
    }

    override fun onDeactivated(reason: Int) = Unit

    companion object {
        private val SW_FILE_NOT_FOUND = byteArrayOf(0x6A.toByte(), 0x82.toByte())
        private val SW_WRONG_LENGTH = byteArrayOf(0x67.toByte(), 0x00.toByte())
        private val SW_INS_NOT_SUPPORTED = byteArrayOf(0x6D.toByte(), 0x00.toByte())
    }
}
