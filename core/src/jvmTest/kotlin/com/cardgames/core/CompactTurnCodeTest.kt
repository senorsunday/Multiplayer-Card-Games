package com.cardgames.core

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.QrCodeDecoder
import com.cardgames.core.model.QrCodeEncoder
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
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
        return MessageTurnCodec.createViewPacket(
            SeatViews.forSeat(c, 1, logLines = SeatViews.TURN_CODE_LOG_LINES, shareKeys = false), presetId, host, 3, "Your turn"
        )
    }

    @Test
    fun repliesCarryOnlyTheMovesAndStillVerify() {
        val reply = MessageTurnCodec.createReplyPacket("mcg-1a2b3c4d", "hearts", 1, 12, 1, listOf("PLAY:1:3,17,40"), guest, 4, "Guest played")
        val code = MessageTurnCodec.encode(reply)
        val back = MessageTurnCodec.decode(code)
        assertEquals(reply, back)
        assertTrue(back.verifySignature())
        assertTrue(back.isReply)
        println("REPLY-SIZE code=${code.length}")
        assertTrue("reply is ${code.length} chars", code.length < 260)
        // Moving the reply to another position breaks its signature.
        assertTrue(!back.copy(position = 11).verifySignature())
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
            assertTrue("$id recorded no moves", packet.position > 0)
            val code = MessageTurnCodec.encode(packet)
            val qrText = MessageTurnCodec.qrPayload(code)
            val matrix = QrCodeEncoder.encode(qrText)
            println("TURN-SIZE $id code=${code.length} qr=${qrText.length} version=${matrix.version}")
            // A Seat View (the Guest's hand and the face-up cards) instead of the whole deal: a bit
            // larger than a seed and moves, still a QR code a phone camera reads at a glance.
            assertTrue("$id turn code is ${code.length} chars", code.length < 680)
            assertTrue("$id needs QR version ${matrix.version}", matrix.version <= 16)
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
    fun signatureBindsTurnSequence() {
        val packet = packetFor("gin-rummy", 2)
        val bumped = MessageTurnCodec.decode(MessageTurnCodec.encode(packet.copy(turnSequence = packet.turnSequence + 1)))
        assertEquals(packet.turnSequence + 1, bumped.turnSequence)
        assertTrue(!bumped.verifySignature())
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
        // Nor does it take the link's place in a QR code made from the share message.
        val share = "Next: MCGT2:AAAAAAAA\n${MessageTurnCodec.buildDeepLink(code)}"
        assertEquals(packet, MessageTurnCodec.decode(MessageTurnCodec.qrPayload(share)))
    }

    @Test
    fun aCodeWithManySpacesStillStopsAtItsRealEnd() {
        // A random summary doesn't compress, so its frame's Base45 has well over 64 spaces.
        val rnd = java.util.Random(7)
        val noise = (1..6000).map { ('!' + rnd.nextInt(90)) }.joinToString("")
        val packet = packetFor("hearts", 4).copy(lastActionSummary = noise)
        val qr = MessageTurnCodec.qrPayload(MessageTurnCodec.encode(packet))
        assertTrue("fixture needs many candidate cuts", qr.count { it == ' ' } > 64)
        for (suffix in listOf(" 00", " 00 00", " and thanks")) {
            assertEquals("suffix '$suffix'", packet, MessageTurnCodec.decode("$qr$suffix"))
        }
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

    @Test
    fun turnCodesStaySmallForEveryGame() {
        val sizes = registry.allPresets().map { MessageTurnCodec.encodeCompressedBytes(packetFor(it.id, 4)).size }.sorted()
        val median = sizes[sizes.size / 2]
        val p90 = sizes[sizes.size * 9 / 10]
        println("TURN-SIZES median=$median p90=$p90 max=${sizes.last()}")
        // With sentences instead of message numbers these were 562 and 686.
        assertTrue("the median turn code is $median bytes", median <= 520)
        assertTrue("nine in ten games need up to $p90 bytes", p90 <= 650)
    }

    @Test
    fun repliesKeepTheOldFormatSoOlderHubsReadThem() {
        val reply = MessageTurnCodec.createReplyPacket("mcg-1a2b3c4d", "hearts", 1, 12, 1, listOf("PLAY:1:3"), guest, 4)
        val code = MessageTurnCodec.encode(reply)
        assertTrue(code.startsWith("MCGT2:"))
        assertEquals(0x5C.toByte(), MessageTurnCodec.encodeCompressedBytes(reply)[0])
        val qr = MessageTurnCodec.qrPayload(MessageTurnCodec.buildDeepLink(code))
        assertTrue(qr.startsWith("MCGT2Q:"))
        assertEquals(reply, MessageTurnCodec.decode("$qr and thanks"))
    }

    @Test
    fun turnsFromOlderHubsStillOpen() {
        // A Seat View made before message numbers, with the Hub's English sentences in it.
        val view = com.cardgames.core.platform.Base64Url.decode(OLD_VIEW)
        val message = com.cardgames.core.protocol.TableMessage.SeatView("mcg-1a2b3c4d", 1, 1, 6, view)
        val packet = MessageTurnCodec.createViewPacket(message, "gin-rummy", host, 3, "Your turn")
        val code = MessageTurnCodec.codeOf(MessageTurnCodec.encodeOldCompressedBytes(packet))
        assertTrue(code.startsWith("MCGT2:"))
        val opened = MessageTurnCodec.decode(code)
        assertEquals(packet, opened)
        assertTrue(opened.verifySignature())
        val table = SeatViews.guestTable(null, opened.seatView()!!, PlayMode.SMS_MMS_RCS)
        val shown = table.snapshot(localeTag = "es")
        // It says what the Hub wrote, in the Hub's language.
        assertEquals("Deal #1 • Guest to play · Left in your hand: 42", shown.statusBanner)
        assertEquals("Host discards J♦", shown.recentLog.last())
        assertEquals(listOf("Draw from the stock", "Take J♦"), shown.actionButtons.map { it.label })
        assertEquals(10, shown.handCards.size)
    }

    private companion object {
        const val OLD_VIEW =
            "GglmcmVuY2gtNTIiISQjAAMCACopABAPACsqADAvABwbACMiABIRABoZAAYFABLtBQoMbWNnLTFhMmIzYzRkEAEaCWdpbi1ydW1teSLLAmlkPXByZXNldC1naW4tcnVtbXkKZmFtaWx5SWQ9cnVtbXktbWVsZGluZwpwcmVzZXRJZD1naW4tcnVtbXkKZGlzcGxheU5hbWU9R2luIFJ1bW15CmRlY2tTeXN0ZW1JZD1mcmVuY2gtNTIKZGVja0NvcGllc092ZXJyaWRlPQptYXRjaE1vZGU9U1RSVUNUVVJFRApydWxlTG9ja0VuYWJsZWQ9dHJ1ZQp0aW1lckVuYWJsZWQ9ZmFsc2UKdGltZXJTZWNvbmRzPTMwCnRpbWVyRXNjYWxhdGlvbj0Kc3RhcnRpbmdQbGF5Q2hpcHM9MApoci5iaWdHaW49dHJ1ZQpoci5naW5Cb251cz0yNQpoci5rbm9ja1RocmVzaG9sZD0xMApoci5tYXRjaFRhcmdldD0xMDAKaHIudW5kZXJjdXRCb251cz0yNQooATAAOhIKEBIGc2VhdC0wGgRIb3N0KAU6FQoTCAESBnNlYXQtMRoFR3Vlc3QoBUACSAJaMkRlYWwgIzEg4oCiIEd1ZXN0IHRvIHBsYXkgwrcgTGVmdCBpbiB5b3VyIGhhbmQ6IDQyYgEAagoBAgMEBQYHCAkKggEeCgVTVE9DSxITRHJhdyBmcm9tIHRoZSBzdG9jaxgBggERCgRUQUtFEglUYWtlIErimaaKAQQIABAAigEECAIQAJoBKEhvc3QgdHVybiB0aW1lciBleHBpcmVkIOKAlCBhdXRvLXBsYXlpbmeaARlIb3N0IGRyYXdzIGZyb20gdGhlIHN0b2NrmgEoSG9zdCB0dXJuIHRpbWVyIGV4cGlyZWQg4oCUIGF1dG8tcGxheWluZ5oBEkhvc3QgZGlzY2FyZHMgSuKZpqABA6gBALIBBFBsYXm6AQp1c2VCdXR0b25z0gESCAASBEhvc3QiCDEwIGNhcmRzsALIAegCAYIDBAgAEBSCAwQIAhAU"
    }
}
