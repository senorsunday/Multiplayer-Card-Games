package com.cardgames.core

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.QrCodeDecoder
import com.cardgames.core.model.QrCodeEncoder
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.MessageTurnCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class CompactTurnCodeTest {
    private val registry = DefaultFamilyRegistry.create()
    private val host = Ed25519.createProfile("Host")
    private val guest = Ed25519.createProfile("Guest")

    private fun packetFor(presetId: String, seatCount: Int, moves: Int = 20): MessageTurnCodec.TurnPacket {
        val p = registry.getPreset(presetId)!!
        val n = seatCount.coerceIn(p.minPlayers, p.maxPlayers)
        val seats = (0 until n).map { i ->
            when (i) {
                0 -> Seat(0, host.publicKeyHex, "Host")
                1 -> Seat(1, guest.publicKeyHex, "Guest")
                else -> Seat(i, "seat-$i", "Bot $i", isAi = true, aiRunnerPeerId = host.publicKeyHex)
            }
        }
        val c = TableMatchController("mcg-1a2b3c4d", p, p.defaultRuleset, PlayMode.PASS_AND_PLAY, seats, explicitInitialSeed = 1234567L)
        // AI Seats move themselves; a human Seat on turn plays the Turn Timer's safe move.
        repeat(moves) {
            if (c.isDealComplete()) return@repeat
            if (!c.stepAiTurnIfNeeded()) c.autoPlayForTimeout(c.snapshot().activeSeatIndex)
        }
        return MessageTurnCodec.createSignedPacket(c.exportResyncState(), host, 3, "Your turn")
    }

    @Test
    fun everyPresetRoundTripsAndStillVerifies() {
        for (preset in registry.allPresets()) {
            val packet = packetFor(preset.id, 4)
            val code = MessageTurnCodec.encode(packet)
            assertTrue(code.startsWith(MessageTurnCodec.PREFIX))
            val back = MessageTurnCodec.decode(code)
            assertEquals(preset.id, packet, back)
            assertTrue(preset.id, back.verifySignature())

            val qr = MessageTurnCodec.qrPayload(MessageTurnCodec.buildDeepLink(code))
            assertTrue(qr.startsWith(MessageTurnCodec.QR_PREFIX))
            assertEquals(packet, MessageTurnCodec.decode(qr))
        }
    }

    @Test
    fun turnCodesFitInAScannableQrCode() {
        for ((id, seats) in listOf("hearts" to 4, "gin-rummy" to 2)) {
            val packet = packetFor(id, seats)
            // The size check must cover a code with moves in it, not just a fresh deal.
            assertTrue("$id recorded no moves", packet.resyncState.actionHistory.isNotEmpty())
            val code = MessageTurnCodec.encode(packet)
            val qrText = MessageTurnCodec.qrPayload(code)
            val matrix = QrCodeEncoder.encode(qrText)
            println("TURN-SIZE $id code=${code.length} qr=${qrText.length} version=${matrix.version}")
            assertTrue("$id turn code is ${code.length} chars", code.length < 700)
            assertEquals(qrText, QrCodeDecoder.decodeMatrix(matrix))
        }
    }

    @Test
    fun tamperingAndOldCodesAreRejected() {
        val code = MessageTurnCodec.encode(packetFor("hearts", 4))
        val bytes = com.cardgames.core.platform.Base64Url.decode(code.removePrefix(MessageTurnCodec.PREFIX))
        bytes[bytes.size - 3] = (bytes[bytes.size - 3].toInt() xor 0x40).toByte()
        val tampered = MessageTurnCodec.PREFIX + com.cardgames.core.platform.Base64Url.encode(bytes)
        assertThrows(Exception::class.java) { MessageTurnCodec.decode(tampered) }
        assertNull(MessageTurnCodec.extractCode("MCGT1:AbCdEfGhIjKlMn"))
        assertNotNull(MessageTurnCodec.extractCode("see mcg://turn?data=$code"))
    }

    @Test
    fun forgedSenderFailsVerification() {
        val packet = packetFor("gin-rummy", 2)
        val forged = MessageTurnCodec.decode(MessageTurnCodec.encode(packet.copy(senderName = "Mallory")))
        assertEquals("Mallory", forged.senderName)
        assertTrue(!forged.verifySignature())
    }

    @Test
    fun pastedCodesStopAtTheirRealEnd() {
        val packet = packetFor("hearts", 4)
        val code = MessageTurnCodec.encode(packet)
        val qr = MessageTurnCodec.qrPayload(code)
        // Text after a QR code isn't payload, even though Base45 allows spaces.
        assertEquals(packet, MessageTurnCodec.decode("$qr A"))
        assertEquals(packet, MessageTurnCodec.decode("$qr and thanks"))
        // Suffixes that are themselves valid Base45 (one, two or three more characters).
        for (suffix in listOf(" 0", " 00", " 000", " 00 00", " ABC DEF")) {
            assertEquals("suffix '$suffix'", packet, MessageTurnCodec.decode("$qr$suffix"))
        }
        // A code-like name before the real link doesn't hide the link.
        assertEquals(packet, MessageTurnCodec.decode("Next: MCGT2Q:ABCDEFGH\n${MessageTurnCodec.buildDeepLink(code)}"))
    }

    @Test
    fun aDictionaryMismatchIsReportedAsAVersionMismatch() {
        val packet = packetFor("hearts", 4)
        val frame = MessageTurnCodec.encodeCompressedBytes(packet)
        val presetLen = frame[2].toInt() and 0xFF
        // Pretend the sender had another dictionary.
        frame[3 + presetLen] = (frame[3 + presetLen].toInt() xor 0x5A).toByte()
        val error = assertThrows(IllegalArgumentException::class.java) { MessageTurnCodec.decodeCompressedBytes(frame) }
        assertTrue(error.message!!.contains("different version"))
    }
}
