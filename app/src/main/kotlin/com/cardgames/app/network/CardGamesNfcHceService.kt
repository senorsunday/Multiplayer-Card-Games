package com.cardgames.app.network

import android.nfc.cardemulation.HostApduService
import android.os.Bundle
import java.nio.charset.StandardCharsets

/**
 * In-memory handoff store shared between the foreground UI and [CardGamesNfcHceService].
 * Holding the active `MCGJ2:` join invite or `MCGT2:` turn packet here lets two modern Android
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
    /** An elapsed-time clock, so a wall-clock change can't stretch or cut a payload's lifetime. */
    internal var clockMs: () -> Long = { System.nanoTime() / 1_000_000L }

    /**
     * One immutable published payload. The bytes, expiry and served-callback are swapped together
     * so the HCE service can bind a tap to exactly the payload that was SELECTed.
     */
    internal class Entry(
        val bytes: ByteArray,
        val expiresAtMs: Long,
        val onServed: (() -> Unit)?
    ) {
        fun isExpired(nowMs: Long): Boolean = expiresAtMs > 0L && nowMs > expiresAtMs
    }

    private val currentRef = java.util.concurrent.atomic.AtomicReference<Entry?>(null)

    val onTapServed: (() -> Unit)?
        get() = currentRef.get()?.onServed

    val activePayload: ByteArray
        get() = activeEntry()?.bytes ?: ByteArray(0)

    /** Returns the live, unexpired entry, clearing it when its TTL has passed. */
    internal fun activeEntry(): Entry? {
        val entry = currentRef.get() ?: return null
        if (entry.bytes.isEmpty()) return null
        if (entry.isExpired(clockMs())) {
            currentRef.compareAndSet(entry, null)
            return null
        }
        return entry
    }

    /** True while [entry] is still the published, unexpired payload. */
    internal fun isStillActive(entry: Entry): Boolean = currentRef.get() === entry && !entry.isExpired(clockMs())

    /**
     * Publishes [text] for the next tap. Returns false (and clears any previous payload) when the
     * UTF-8 encoding exceeds [MAX_HCE_PAYLOAD_BYTES], so callers can offer another transfer method.
     */
    fun setPayloadText(text: String, ttlMs: Long = DEFAULT_TTL_MS, onServed: (() -> Unit)? = null): Boolean {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        if (bytes.size > MAX_HCE_PAYLOAD_BYTES) {
            clear()
            return false
        }
        currentRef.set(Entry(bytes, if (ttlMs > 0L) clockMs() + ttlMs else 0L, onServed))
        return true
    }

    const val MAX_HCE_PAYLOAD_BYTES: Int = 32 * 1024

    fun clear() {
        currentRef.set(null)
    }
}

/**
 * ISO-DEP Host Card Emulation (HCE) service for Multiplayer Card Games phone-to-phone NFC tap.
 */
class CardGamesNfcHceService : HostApduService() {
    /** Payload bound at SELECT; every READ BINARY of this tap is served from it. */
    @Volatile
    private var selectedEntry: NfcHcePayloadStore.Entry? = null

    /** How far from the start this tap has read without a gap; the send counts once it covers the payload. */
    @Volatile
    private var coveredBytes = 0

    @Volatile
    private var servedReported = false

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
            selectedEntry = null
            coveredBytes = 0
            servedReported = false
            val entry = NfcHcePayloadStore.activeEntry() ?: return SW_FILE_NOT_FOUND
            selectedEntry = entry
            val len = entry.bytes.size.coerceAtMost(0xFFFF)
            return byteArrayOf(
                ((len ushr 8) and 0xFF).toByte(),
                (len and 0xFF).toByte(),
                0x90.toByte(),
                0x00.toByte()
            )
        }

        // READ BINARY CHUNK (00 B0 offsetHi offsetLo Le)
        if (cla == 0x00 && ins == 0xB0 && apdu.size >= 5) {
            val entry = selectedEntry ?: return SW_CONDITIONS_NOT_SATISFIED
            // The dialog replaced, cleared or let the payload expire mid-tap: fail and require a new SELECT
            // instead of mixing bytes from two payloads or reporting the replacement as sent.
            if (!NfcHcePayloadStore.isStillActive(entry)) {
                selectedEntry = null
                return SW_CONDITIONS_NOT_SATISFIED
            }
            val payload = entry.bytes
            val offset = ((apdu[2].toInt() and 0xFF) shl 8) or (apdu[3].toInt() and 0xFF)
            val reqLen = (apdu[4].toInt() and 0xFF).let { if (it == 0) 220 else it.coerceAtMost(240) }
            if (offset >= payload.size) return SW_WRONG_LENGTH
            val end = (offset + reqLen).coerceAtMost(payload.size)
            val sliceLen = end - offset
            val out = ByteArray(sliceLen + 2)
            payload.copyInto(out, 0, offset, end)
            out[sliceLen] = 0x90.toByte()
            out[sliceLen + 1] = 0x00.toByte()
            // Report the send once this tap has read every byte, not just the last chunk.
            if (offset <= coveredBytes) coveredBytes = maxOf(coveredBytes, end)
            if (coveredBytes >= payload.size && !servedReported) {
                servedReported = true
                entry.onServed?.invoke()
            }
            return out
        }

        return SW_INS_NOT_SUPPORTED
    }

    override fun onDeactivated(reason: Int) {
        selectedEntry = null
        coveredBytes = 0
        servedReported = false
    }

    companion object {
        private val SW_FILE_NOT_FOUND = byteArrayOf(0x6A.toByte(), 0x82.toByte())
        private val SW_WRONG_LENGTH = byteArrayOf(0x67.toByte(), 0x00.toByte())
        private val SW_CONDITIONS_NOT_SATISFIED = byteArrayOf(0x69.toByte(), 0x85.toByte())
        private val SW_INS_NOT_SUPPORTED = byteArrayOf(0x6D.toByte(), 0x00.toByte())
    }
}
