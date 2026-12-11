package com.cardgames.core

import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.families.*
import com.cardgames.core.model.*
import com.cardgames.core.protocol.ProtoWriter
import org.junit.Assert.*
import org.junit.Test

class ModelCodecReviewFixesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun render(matrix: QrCodeMatrix, scale: Int, width: Int, height: Int, top: Int, left: Int): ByteArray {
        val gray = ByteArray(width * height) { 245.toByte() }
        for (r in 0 until matrix.size) for (c in 0 until matrix.size) {
            if (!matrix.isDark(r, c)) continue
            for (dy in 0 until scale) for (dx in 0 until scale) {
                gray[(top + r * scale + dy) * width + left + c * scale + dx] = 15.toByte()
            }
        }
        return gray
    }

    @Test
    fun qrDecoderReadsOnePixelModulesAndSmallSymbolsInTallFrames() {
        val payload = "mcg://join?room=A7K9P2"
        val matrix = QrCodeMatrix.encode(payload)
        val onePx = render(matrix, 1, matrix.size + 8, matrix.size + 8, 4, 4)
        assertEquals(payload, QrCodeDecoder.decodeGrayscale(onePx, matrix.size + 8, matrix.size + 8))

        val tall = render(matrix, 2, 640, 1080, 16, 16)
        assertEquals(payload, QrCodeDecoder.decodeGrayscale(tall, 640, 1080))
    }

    @Test
    fun qrMatrixRejectsOversizedInput() {
        assertThrows(IllegalArgumentException::class.java) {
            QrCodeMatrix.encode("X".repeat(QrCodeMatrix.MAX_BYTE_CAPACITY + 1))
        }
    }

    @Test
    fun inviteLinksRejectValuesTheDecoderWouldAlter() {
        val longRules = "R".repeat(InviteLinkCodec.MAX_RULESET_CODE_LENGTH + 1)
        assertThrows(IllegalArgumentException::class.java) {
            InviteLinkCodec.encode(InviteLinkPayload(roomCode = "A7K9P2", rulesetCode = longRules))
        }
        assertThrows(IllegalArgumentException::class.java) {
            InviteLinkCodec.encodeCompact(InviteLinkPayload(roomCode = "A7K9P2", rulesetCode = longRules))
        }
        val okRules = "R".repeat(InviteLinkCodec.MAX_RULESET_CODE_LENGTH)
        assertEquals(okRules, InviteLinkCodec.decode(InviteLinkCodec.encode(InviteLinkPayload("A7K9P2", rulesetCode = okRules)))?.rulesetCode)
    }

    @Test
    fun joinInvitesRejectUnknownChannelsAndOversizedPayloads() {
        val w = ProtoWriter()
        w.writeInt32(1, 99, writeDefault = true)
        w.writeString(3, "A7K9P2")
        assertThrows(IllegalArgumentException::class.java) { JoinInviteCodec.decodeBytes(w.toByteArray()) }

        val ok = JoinInviteCodec.JoinInvite(JoinInviteCodec.JoinChannel.INTERNET_WEBRTC, roomCode = "A7K9P2")
        assertEquals(ok, JoinInviteCodec.decode(JoinInviteCodec.encode(ok)))

        val huge = ok.copy(turnCode = "T".repeat(JoinInviteCodec.MAX_DECOMPRESSED_BYTES))
        assertThrows(IllegalArgumentException::class.java) { JoinInviteCodec.encode(huge) }
    }

    @Test
    fun transformationBannersOnlyNameGamesTheRulesActuallyPlay() {
        val sevens = registry.getPreset("sevens")!!
        val latin = sevens.defaultRuleset.copy(deckSystemId = DeckSystemIds.LATIN_40)
        assertNull(HouseRuleTransformationCatalog.activeTransformation(sevens, latin)?.targetPresetId)
    }
}
