package com.cardgames.app.network

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.IsoDep
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Build
import com.cardgames.core.protocol.MessageTurnCodec
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets

/**
 * Manages real Android NFC tag reading/writing AND phone-to-phone NFC HCE handoff via
 * [NfcAdapter.enableReaderMode] (`Ndef`, `NdefFormatable`, and `IsoDep` against
 * [CardGamesNfcHceService]).
 */
object NfcJoinManager {

    private const val READER_FLAGS =
        NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_B or
            NfcAdapter.FLAG_READER_NFC_F or
            NfcAdapter.FLAG_READER_NFC_V

    /**
     * Incremented on every reader start/stop so results posted by a reader session that has
     * since been stopped (or replaced) are dropped on the UI thread instead of being delivered.
     */
    private val readerGeneration = java.util.concurrent.atomic.AtomicLong(0L)

    fun isNfcSupported(context: Context): Boolean = NfcAdapter.getDefaultAdapter(context) != null

    fun isNfcEnabled(context: Context): Boolean = NfcAdapter.getDefaultAdapter(context)?.isEnabled == true

    fun startReaderMode(
        activity: Activity,
        writeUriPayload: String? = null,
        onPayloadRead: (String) -> Unit,
        onTagWritten: () -> Unit = {},
        onError: (String) -> Unit = {}
    ): Boolean {
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return false
        if (!adapter.isEnabled) return false

        val generation = readerGeneration.incrementAndGet()
        val callback = NfcAdapter.ReaderCallback { tag ->
            if (readerGeneration.get() != generation) return@ReaderCallback
            if (writeUriPayload != null) {
                val writeResult = writeUriToTag(tag, writeUriPayload)
                activity.runOnUiThread {
                    if (readerGeneration.get() != generation) return@runOnUiThread
                    if (writeResult == null) onTagWritten() else onError(writeResult)
                }
            } else {
                val read = readFromNdefTag(tag) ?: readFromPeerHce(tag)
                activity.runOnUiThread {
                    if (readerGeneration.get() != generation) return@runOnUiThread
                    if (!read.isNullOrBlank() && isSupportedReceivePayload(read)) {
                        onPayloadRead(read)
                    } else if (!read.isNullOrBlank()) {
                        // An ordinary tag (a website, say): keep listening for the right one.
                        onError("That tag doesn't hold a game invite or turn. Try another.")
                    } else {
                        onError("NFC tag or peer did not return a Multiplayer Card Games payload")
                    }
                }
            }
        }
        return runCatching {
            adapter.enableReaderMode(activity, callback, READER_FLAGS, null)
            true
        }.getOrDefault(false)
    }

    fun stopReaderMode(activity: Activity) {
        // Invalidate in-flight callbacks before disabling, so a read already posted to the UI thread is dropped.
        readerGeneration.incrementAndGet()
        val adapter = NfcAdapter.getDefaultAdapter(activity) ?: return
        runCatching { adapter.disableReaderMode(activity) }
    }

    @Suppress("DEPRECATION")
    fun extractPayloadFromIntent(intent: Intent?): String? {
        if (intent == null) return null
        val rawMsgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)
        } else {
            intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)
        }
        if (rawMsgs != null) {
            // A game record in any message wins over another message's website fallback.
            var fallback: String? = null
            for (raw in rawMsgs) {
                val msg = raw as? NdefMessage ?: continue
                val found = extractFromNdefMessage(msg) ?: continue
                if (isGamePayload(found.trim())) return found
                if (fallback == null) fallback = found
            }
            return fallback
        }
        return null
    }

    private fun readFromNdefTag(tag: Tag): String? {
        val ndef = Ndef.get(tag) ?: return null
        return runCatching {
            ndef.connect()
            val msg = ndef.ndefMessage ?: ndef.cachedNdefMessage
            msg?.let { extractFromNdefMessage(it) }
        }.also {
            runCatching { ndef.close() }
        }.getOrNull()
    }

    private const val MAX_NDEF_RECORDS = 32
    private const val MAX_NFC_PAYLOAD_BYTES = 32_768
    private const val MAX_HCE_CHUNK_BYTES = 220
    private const val MAX_HCE_APDU_ROUNDS = 256

    /**
     * What the receive dialog can use: a game invite or turn, a bare room code, or a Browser Host
     * link on the local network.
     */
    private fun isSupportedReceivePayload(text: String): Boolean {
        val t = text.trim()
        if (isGamePayload(t)) return true
        if (Regex("^[A-Za-z0-9]{4,16}$").matches(t)) return true
        val host = runCatching { java.net.URI(t) }.getOrNull()?.takeIf { it.scheme == "http" }?.host ?: return false
        // The same strict check the Browser Host uses for the addresses it publishes (link-local too).
        return LocalWebHostServer.isStrictLocalIpOrLoopback(host)
    }

    private fun isGamePayload(text: String): Boolean =
        text.contains("MCGJ2:") || MessageTurnCodec.mentionsCode(text) ||
            text.contains("MCG1:") || text.startsWith("mcg://", ignoreCase = true)

    /**
     * Returns the first record carrying a Multiplayer Card Games payload. Unrelated records (for
     * example a website URI ahead of a turn URI) are skipped; if no record matches, the first
     * readable URI/Text record is returned so other supported formats still reach the router.
     */
    private fun extractFromNdefMessage(message: NdefMessage): String? {
        val records = message.records
        val limit = minOf(records.size, MAX_NDEF_RECORDS)
        var fallback: String? = null
        for (i in 0 until limit) {
            val record = records[i]
            val payload = record.payload
            if (payload.size > MAX_NFC_PAYLOAD_BYTES) continue
            val uri = record.toUri()?.toString()?.takeIf { it.isNotBlank() && it.length <= MAX_NFC_PAYLOAD_BYTES }
            if (uri != null) {
                if (isGamePayload(uri.trim())) return uri
                if (fallback == null) fallback = uri
                continue
            }
            if (record.tnf == NdefRecord.TNF_WELL_KNOWN && record.type.contentEquals(NdefRecord.RTD_TEXT)) {
                if (payload.isNotEmpty()) {
                    // NFC Forum Text RTD status byte: bit 7 selects UTF-16, bits 0-5 hold the language code length.
                    val status = payload[0].toInt()
                    val langLen = status and 0x3F
                    val charset = if ((status and 0x80) != 0) StandardCharsets.UTF_16 else StandardCharsets.UTF_8
                    if (payload.size > 1 + langLen) {
                        val text = String(payload, 1 + langLen, payload.size - 1 - langLen, charset)
                        if (text.isNotBlank()) {
                            if (isGamePayload(text.trim())) return text
                            if (fallback == null) fallback = text
                            continue
                        }
                    }
                }
            }
            val rawText = String(payload, StandardCharsets.UTF_8).trim()
            if (isGamePayload(rawText)) return rawText
        }
        return fallback
    }

    private fun readFromPeerHce(tag: Tag): String? {
        val isoDep = IsoDep.get(tag) ?: return null
        return runCatching {
            isoDep.timeout = 4000
            isoDep.connect()
            val aid = NfcHcePayloadStore.AID_BYTES
            val selectCmd = ByteArray(6 + aid.size)
            selectCmd[0] = 0x00
            selectCmd[1] = 0xA4.toByte()
            selectCmd[2] = 0x04
            selectCmd[3] = 0x00
            selectCmd[4] = aid.size.toByte()
            aid.copyInto(selectCmd, 5)
            selectCmd[5 + aid.size] = 0x00

            val selResp = isoDep.transceive(selectCmd)
            if (selResp.size < 4 || !isSuccessSw(selResp)) return@runCatching null
            val totalLen = ((selResp[0].toInt() and 0xFF) shl 8) or (selResp[1].toInt() and 0xFF)
            if (totalLen <= 0 || totalLen > MAX_NFC_PAYLOAD_BYTES) return@runCatching null

            val out = ByteArrayOutputStream(totalLen)
            var offset = 0
            var rounds = 0
            while (offset < totalLen && rounds < MAX_HCE_APDU_ROUNDS) {
                rounds++
                val chunk = minOf(MAX_HCE_CHUNK_BYTES, totalLen - offset)
                val readCmd = byteArrayOf(
                    0x00,
                    0xB0.toByte(),
                    ((offset ushr 8) and 0xFF).toByte(),
                    (offset and 0xFF).toByte(),
                    (chunk and 0xFF).toByte()
                )
                val resp = isoDep.transceive(readCmd)
                if (resp.size < 2 || !isSuccessSw(resp)) return@runCatching null
                val dataLen = resp.size - 2
                if (dataLen <= 0 || dataLen > chunk || offset + dataLen > totalLen) return@runCatching null
                out.write(resp, 0, dataLen)
                offset += dataLen
            }
            if (offset != totalLen) return@runCatching null
            out.toString(StandardCharsets.UTF_8.name()).takeIf { it.isNotBlank() }
        }.also {
            runCatching { isoDep.close() }
        }.getOrNull()
    }

    private fun writeUriToTag(tag: Tag, uri: String): String? {
        val message = NdefMessage(arrayOf(NdefRecord.createUri(uri)))
        val size = message.toByteArray().size
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            return runCatching {
                ndef.connect()
                if (!ndef.isWritable) return@runCatching "NFC tag is read-only"
                if (ndef.maxSize < size) return@runCatching "NFC tag too small ($size bytes needed)"
                ndef.writeNdefMessage(message)
                null
            }.also {
                runCatching { ndef.close() }
            }.getOrElse { it.message ?: "NFC tag write failed" }
        }
        val formatable = NdefFormatable.get(tag)
        if (formatable != null) {
            return runCatching {
                formatable.connect()
                formatable.format(message)
                null
            }.also {
                runCatching { formatable.close() }
            }.getOrElse { it.message ?: "NFC tag format failed" }
        }
        return "Unsupported NFC tag"
    }

    private fun isSuccessSw(resp: ByteArray): Boolean {
        return resp.size >= 2 &&
            resp[resp.size - 2] == 0x90.toByte() &&
            resp[resp.size - 1] == 0x00.toByte()
    }
}
