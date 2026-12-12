package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.WireCodec
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.model.*
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.storage.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class Pr1aAppWireAndPersistenceFixesTest {

    @Test
    fun wireCodecDecodesProtobufLobbySyncStartingWith0x0A7B() {
        // Craft a LobbySync whose inner protobuf message length is exactly 123 bytes (0x7B),
        // so the outer oneof bytes start with 0x0A ('\n') 0x7B ('{').
        val base = TableMessage.LobbySync(
            matchId = "m1",
            hostPeerId = "host",
            rulesetCode = "",
            playTempo = PlayTempo.TURN_BASED,
            fairPlayMode = FairPlayMode.HOST_DEALT,
            seats = listOf(Seat(0, "host", "Host")),
            spectators = emptyList(),
            initialDealSeed = 42L
        )
        var matched: TableMessage.LobbySync? = null
        var matchedBytes: ByteArray? = null
        for (padLen in 1..200) {
            val candidate = base.copy(rulesetCode = "A".repeat(padLen))
            val encoded = WireCodec.encode(candidate)
            if (encoded.size >= 2 && (encoded[0].toInt() and 0xFF) == 0x0A && (encoded[1].toInt() and 0xFF) == 0x7B) {
                matched = candidate
                matchedBytes = encoded
                break
            }
        }
        assertNotNull("Expected to construct a 0x0A 0x7B LobbySync protobuf frame", matchedBytes)
        val decoded = WireCodec.decode(matchedBytes!!)
        assertEquals(matched, decoded)
    }

    @Test
    fun persistenceMutationsAbortWhenExistingArchiveIsCorrupt() {
        val dir = Files.createTempDirectory("mcg-pr1a-test").toFile()
        try {
            val repo = LocalPersistenceRepository(dir)
            val pausedFile = File(dir, "paused_matches.pb")
            pausedFile.writeBytes(byteArrayOf(0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0x01))

            val snap = PausedMatchSnapshot(
                matchId = "m-new",
                rulesetCode = "MCG1:test",
                familyId = "trick-taking",
                presetId = "spades",
                fairPlayMode = FairPlayMode.HOST_DEALT,
                dealNumber = 1,
                seatScores = emptyMap(),
                savedAtEpochMs = 1_000L
            )
            try {
                repo.savePausedMatch(snap)
                fail("Expected savePausedMatch to abort on corrupt archive")
            } catch (_: IOException) {
                // Corrupt file must remain untouched rather than overwritten.
                assertEquals(4, pausedFile.readBytes().size)
            }

            val replayFile = File(dir, "deal_history.json")
            replayFile.writeText("{not-valid-json")
            val replay = DealReplayRecord(
                dealId = "d-1",
                matchId = "m-1",
                familyId = "trick-taking",
                presetId = "spades",
                isRealTimeSummaryOnly = false,
                events = listOf("Deal started"),
                shownHandsByPeer = emptyMap(),
                redactedFoldedPeers = emptySet(),
                scoreDeltasByPeer = emptyMap(),
                completedAtEpochMs = 1_000L
            )
            // An unreadable archive is kept aside, not overwritten, and new replays still save.
            val firstAside = repo.appendDealReplay(replay).single()
            assertTrue("kept out of backups", firstAside.startsWith(LocalPersistenceRepository.UNREADABLE_REPLAY_DIR + "/"))
            assertEquals("{not-valid-json", File(dir, firstAside).readText())
            assertEquals(listOf("d-1"), repo.loadDealHistory().map { it.dealId })
            // Until the player has been told, every append keeps reporting where the replays went.
            assertEquals(listOf(firstAside), repo.appendDealReplay(replay.copy(dealId = "d-1b")))

            // A second archive turns unreadable before the first is acknowledged: both stay reported,
            // and acknowledging one leaves the other.
            replayFile.writeText("[broken-again")
            val both = repo.appendDealReplay(replay.copy(dealId = "d-2"))
            assertEquals(2, both.size)
            assertEquals(firstAside, both[0])
            val secondAside = both[1]
            assertEquals("{not-valid-json", File(dir, firstAside).readText())
            assertEquals("[broken-again", File(dir, secondAside).readText())
            repo.acknowledgeReplayRecovery(listOf(secondAside))
            assertEquals(listOf(firstAside), repo.appendDealReplay(replay.copy(dealId = "d-3")))
            repo.acknowledgeReplayRecovery(listOf(firstAside))
            assertEquals(emptyList<String>(), repo.appendDealReplay(replay.copy(dealId = "d-4")))
            assertEquals(listOf("d-4", "d-3", "d-2"), repo.loadDealHistory().map { it.dealId })
            assertFalse(File(dir, LocalPersistenceRepository.UNREADABLE_REPLAY_PENDING_NOTE).exists())

            // A crash after the move but before the new archive is written: the live file is gone and
            // the note names the moved one. The next append still reports where the replays went.
            val crashedName = LocalPersistenceRepository.UNREADABLE_REPLAY_DIR + "/" +
                LocalPersistenceRepository.UNREADABLE_REPLAY_ARCHIVE_PREFIX + "1.json"
            replayFile.renameTo(File(dir, crashedName))
            File(dir, LocalPersistenceRepository.UNREADABLE_REPLAY_PENDING_NOTE).writeText(crashedName)
            assertEquals(listOf(crashedName), repo.appendDealReplay(replay.copy(dealId = "d-5")))
            repo.acknowledgeReplayRecovery(listOf(crashedName))
            assertEquals(emptyList<String>(), repo.appendDealReplay(replay.copy(dealId = "d-6")))
        } finally {
            dir.deleteRecursively()
        }
    }
}
