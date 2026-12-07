package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.WireCodec
import com.cardgames.core.crypto.HostDealAuditReveal
import com.cardgames.core.model.FairPlayMode
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayTempo
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.storage.PausedMatchSnapshot
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class WireCodecAndPersistenceProtobufTest {

    @Test
    fun wireCodecEncodesSmallerProtobufAndDecodesBothProtobufAndLegacyJson() {
        val messages = listOf(
            TableMessage.LobbySync(
                matchId = "m-pb-1",
                hostPeerId = "peer-host-1",
                rulesetCode = "MCG1:spades",
                playTempo = PlayTempo.TURN_BASED,
                fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
                seats = (0..3).map { Seat(it, "peer-$it", "Player $it", isAi = it > 0, aiDifficultyTier = 6, playChips = 1000L) },
                spectators = emptyList()
            ),
            TableMessage.HostAuditBroadcast(
                HostDealAuditReveal("deal-audit-1", (0 until 52).toList(), "a1b2c3d4e5f6", "sig-987654321")
            ),
            TableMessage.SeatMove("m-pb-1", 42, 3, "PLAY:3:17")
        )

        var totalPbBytes = 0
        var totalJsonBytes = 0
        for (msg in messages) {
            val pb = WireCodec.encode(msg)
            val json = WireCodec.encodeLegacyJson(msg)
            totalPbBytes += pb.size
            totalJsonBytes += json.size

            assertEquals(msg, WireCodec.decode(pb))
            assertEquals(msg, WireCodec.decode(json))
            assertTrue(
                "Expected Protobuf (${pb.size}B) to be smaller than JSON (${json.size}B) for ${msg::class.simpleName}",
                pb.size < json.size
            )
        }
        assertTrue("Expected significant total wire size savings ($totalPbBytes vs $totalJsonBytes)", totalPbBytes < totalJsonBytes)
    }

    @Test
    fun localPersistenceSavesPausedMatchesAsProtobufAndReadsLegacyJsonFallback() {
        val tmpDir = Files.createTempDirectory("mcg_pb_store_test").toFile()
        try {
            val repo = LocalPersistenceRepository(tmpDir)
            val snap = PausedMatchSnapshot(
                matchId = "match-pb-save",
                rulesetCode = "MCG1:hearts",
                familyId = "trick-taking",
                presetId = "hearts",
                fairPlayMode = FairPlayMode.PRIVATE_SHUFFLING,
                dealNumber = 2,
                seatScores = mapOf("p0" to 13, "p1" to 0),
                savedAtEpochMs = 1750000012345L,
                playMode = PlayMode.LAN_TCP_P2P,
                seats = listOf(Seat(0, "p0", "Host"), Seat(1, "p1", "Guest")),
                cumulativeScoresBySeat = mapOf(0 to 13, 1 to 0),
                dealSeed = 424242L,
                dealActionHistory = listOf("PLAY:0:26"),
                recentEvents = listOf("Queen of Spades dropped!")
            )
            repo.savePausedMatch(snap)

            val pbFile = File(tmpDir, "paused_matches.pb")
            assertTrue("Expected paused_matches.pb binary file to be written", pbFile.exists())
            assertEquals(listOf(snap), repo.loadPausedMatches())

            // Verify legacy JSON fallback when only paused_matches.json is present
            pbFile.delete()
            val legacyJson = """
                [{"matchId":"legacy-1","rulesetCode":"MCG1:spades","familyId":"trick-taking","presetId":"spades",
                "fairPlayMode":"PRIVATE_SHUFFLING","dealNumber":3,"seatScores":{"p0":50},"savedAtEpochMs":1700000000000}]
            """.trimIndent()
            File(tmpDir, "paused_matches.json").writeText(legacyJson, Charsets.UTF_8)
            val migrated = repo.loadPausedMatches()
            assertEquals(1, migrated.size)
            assertEquals("legacy-1", migrated.first().matchId)
            assertEquals(3, migrated.first().dealNumber)

            // Verify custom game names persistence (Issue #34)
            repo.saveCustomGameNames(mapOf("color-shift" to "Color Shift House", "oh-hell" to "Oh Pshaw"))
            assertEquals(
                mapOf("color-shift" to "Color Shift House", "oh-hell" to "Oh Pshaw"),
                repo.loadCustomGameNames()
            )
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
