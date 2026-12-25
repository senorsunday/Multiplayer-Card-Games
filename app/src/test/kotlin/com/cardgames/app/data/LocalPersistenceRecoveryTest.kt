package com.cardgames.app.data

import com.cardgames.app.network.NetworkSettings
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.FairPlayMode
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.model.Seat
import com.cardgames.core.storage.DealReplayRecord
import com.cardgames.core.storage.LocalStatsSnapshot
import com.cardgames.core.storage.PausedMatchSnapshot
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** What a player keeps when files in the app's store are lost, damaged, old or restored from a backup. */
class LocalPersistenceRecoveryTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val store get() = File(folder.root, "store")
    private val secrets get() = File(folder.root, "secrets")
    private val secretsFile get() = File(secrets, "device_secrets.enc")
    private val profileFile get() = File(store, "profile.json")

    /** A repository as the next launch of the app opens it. */
    private fun relaunch() = LocalPersistenceRepository(store, secrets)

    private fun savedProfile(name: String = "Ana"): PlayerProfile {
        val repo = relaunch()
        repo.saveProfile(repo.loadOrCreateProfile().copy(displayName = name, avatarColorHex = 0xFF112233L))
        return relaunch().loadOrCreateProfile()
    }

    private fun paused(id: String, vararg peers: String, savedAt: Long = 1L) = PausedMatchSnapshot(
        matchId = id, rulesetCode = "MCG1:x", familyId = "trick-taking", presetId = "spades",
        fairPlayMode = FairPlayMode.HOST_DEALT, dealNumber = 1,
        seatScores = peers.associateWith { 10 }, savedAtEpochMs = savedAt,
        seats = peers.mapIndexed { i, p -> Seat(i, p, "P$i") }
    )

    private fun replay(id: String, events: List<String> = listOf("Deal started")) = DealReplayRecord(
        dealId = id, matchId = "m", familyId = "poker-vying", presetId = "texas-holdem", isRealTimeSummaryOnly = false,
        events = events, shownHandsByPeer = mapOf("p0" to listOf("AS", "KS")), redactedFoldedPeers = setOf("p1"),
        scoreDeltasByPeer = mapOf("p0" to 5, "p1" to -5), completedAtEpochMs = 1L
    )

    @Test
    fun theIdentityKeyNeverAppearsInTheBackedUpStore() {
        val profile = savedProfile()
        val backedUp = store.walkTopDown().filter { it.isFile }.map { it.readText() }.toList()
        assertTrue(backedUp.isNotEmpty())
        assertTrue(backedUp.none { profile.privateKeyHex in it })
    }

    @Test
    fun aLostOrDamagedProfileFileKeepsTheIdentity() {
        val profile = savedProfile()
        for (damage in listOf<(File) -> Unit>({ it.delete() }, { it.writeText("{broken") }, { it.writeText("") })) {
            damage(profileFile)
            val recovered = relaunch().loadOrCreateProfile()
            assertEquals(profile.publicKeyHex, recovered.publicKeyHex)
            assertEquals(profile.privateKeyHex, recovered.privateKeyHex)
            assertEquals("the file was repaired", profile.publicKeyHex, JSONObject(profileFile.readText()).getString("publicKeyHex"))
        }
    }

    @Test
    fun aProfileFileNamingAnotherKeyIsCorrectedFromTheStoredSecret() {
        val profile = savedProfile()
        profileFile.writeText(JSONObject(profileFile.readText()).put("publicKeyHex", "00".repeat(32)).toString())
        val loaded = relaunch().loadOrCreateProfile()
        assertEquals(profile, loaded)
        assertEquals(profile.publicKeyHex, JSONObject(profileFile.readText()).getString("publicKeyHex"))
    }

    @Test
    fun anOldProfileWithAPlainTextKeyIsMovedToTheEncryptedStore() {
        val old = Ed25519.createProfile("Old Timer")
        store.mkdirs()
        profileFile.writeText(
            JSONObject().put("displayName", old.displayName).put("publicKeyHex", old.publicKeyHex).put("privateKeyHex", old.privateKeyHex).toString()
        )
        assertEquals(old.privateKeyHex, relaunch().loadOrCreateProfile().privateKeyHex)
        assertFalse(old.privateKeyHex in profileFile.readText())
        val next = relaunch().loadOrCreateProfile()
        assertEquals("Old Timer" to old.privateKeyHex, next.displayName to next.privateKeyHex)
    }

    @Test
    fun unreadableSecretsAreKeptUntilThePlayerDiscardsThem() {
        val before = savedProfile()
        secretsFile.writeText("ks1:sealed-by-another-device")
        val repo = relaunch()
        assertTrue(repo.hasUnreadableSecrets())
        assertThrows(IllegalStateException::class.java) { repo.loadOrCreateProfile() }
        assertThrows(IllegalStateException::class.java) { repo.saveProfile(before) }
        assertThrows(IllegalStateException::class.java) { repo.saveNetworkSettings(NetworkSettings()) }
        assertEquals("ks1:sealed-by-another-device", secretsFile.readText())

        repo.discardUnreadableSecrets()
        val fresh = repo.loadOrCreateProfile()
        assertEquals("the name survives", "Ana", fresh.displayName)
        assertNotEquals(before.publicKeyHex, fresh.publicKeyHex)
        assertFalse(relaunch().hasUnreadableSecrets())
    }

    @Test
    fun discardingLeavesReadableSecretsAlone() {
        val profile = savedProfile()
        relaunch().discardUnreadableSecrets()
        assertEquals(profile, relaunch().loadOrCreateProfile())
    }

    @Test
    fun aBackupRestoredOnANewDeviceKeepsTheSeatsOfPausedMatches() {
        val old = savedProfile()
        relaunch().savePausedMatch(paused("m1", old.publicKeyHex, "friend"))
        // Backups leave the secrets out, so the new device has none.
        secrets.deleteRecursively()

        val repo = relaunch()
        val restored = repo.loadOrCreateProfile()
        assertNotEquals(old.publicKeyHex, restored.publicKeyHex)
        assertEquals("Ana" to 0xFF112233L, restored.displayName to restored.avatarColorHex)
        val match = repo.loadPausedMatches().single()
        assertEquals(listOf(restored.publicKeyHex, "friend"), match.seats.map { it.peerId })
        assertEquals(mapOf(restored.publicKeyHex to 10, "friend" to 10), match.seatScores)
        assertFalse(repo.hasUnfinishedRebind(restored.publicKeyHex))
    }

    @Test
    fun aNewIdentityFinishesMovingSeatsOnceTheMatchArchiveIsReadableAgain() {
        val old = savedProfile()
        relaunch().savePausedMatch(paused("m1", old.publicKeyHex))
        val archive = File(store, "paused_matches.pb")
        val good = archive.readBytes()
        archive.writeBytes(byteArrayOf(-1, -1, -1, 1))

        val replacement = Ed25519.createProfile("Ana")
        relaunch().rotateIdentity(old.publicKeyHex, replacement)
        assertTrue("the move waits", relaunch().hasUnfinishedRebind(replacement.publicKeyHex))

        archive.writeBytes(good)
        assertFalse(relaunch().hasUnfinishedRebind(replacement.publicKeyHex))
        assertEquals(replacement.publicKeyHex, relaunch().loadPausedMatches().single().seats.single().peerId)
    }

    @Test
    fun aProfileFileThatCannotBeWrittenStillSavesTheIdentity() {
        val old = savedProfile()
        val replacement = Ed25519.createProfile("Ana")
        profileFile.delete()
        File(profileFile, "in-the-way").mkdirs()
        assertThrows(ProfileMetadataWriteException::class.java) { relaunch().rotateIdentity(old.publicKeyHex, replacement) }
        profileFile.deleteRecursively()
        assertEquals(replacement.privateKeyHex, relaunch().loadOrCreateProfile().privateKeyHex)
        assertTrue("no half-written file is left", store.listFiles()!!.none { it.name.endsWith(".tmp") })
    }

    @Test
    fun erasingRemovesEverythingAndStartsANewIdentity() {
        val old = savedProfile()
        val repo = relaunch()
        repo.saveFavorites(setOf("hearts"))
        repo.savePausedMatch(paused("m1", old.publicKeyHex))
        repo.appendDealReplay(replay("d1"))
        val fresh = repo.eraseAllLocalData()
        assertNotEquals(old.publicKeyHex, fresh.publicKeyHex)
        val next = relaunch()
        assertEquals(fresh, next.loadOrCreateProfile())
        assertTrue(next.loadFavorites().isEmpty() && next.loadPausedMatches().isEmpty() && next.loadDealHistory().isEmpty())
    }

    @Test
    fun damagedSettingsFilesFallBackToDefaultsWithoutLosingTheRest() {
        savedProfile()
        relaunch().saveFavorites(setOf("hearts"))
        for (name in listOf("rulesets.json", "custom_names.json", "stats.json", "ui_prefs.json", "network.json")) {
            File(store, name).writeText("{broken")
        }
        val repo = relaunch()
        assertTrue(repo.loadSavedRulesets().isEmpty())
        assertTrue(repo.loadCustomGameNames().isEmpty())
        assertEquals(LocalStatsSnapshot(), repo.loadStats())
        assertEquals(UiPreferences(), repo.loadUiPreferences())
        assertEquals(NetworkSettings(), repo.loadNetworkSettings())
        assertEquals(setOf("hearts"), repo.loadFavorites())
    }

    @Test
    fun unknownOrOutOfRangePreferencesBecomeUsableOnes() {
        relaunch()
        File(store, "ui_prefs.json").writeText(
            """{"themeMode":"NEON","feltTheme":"?","cardBackPattern":"?","aiPaceMs":999999,"defaultAiTier":-4,"highContrast":true}"""
        )
        val prefs = relaunch().loadUiPreferences()
        assertEquals(UiPreferences(highContrast = true, aiPaceMs = 1500L, defaultAiTier = 1), prefs)
    }

    @Test
    fun savedRulesetsAndNamesComeBackAndOneBadCodeDoesNotHideTheOthers() {
        val rules = DefaultFamilyRegistry.create().allPresets().take(3).map { it.defaultRuleset }
        val repo = relaunch()
        repo.saveRulesets(rules)
        val file = File(store, "rulesets.json")
        file.writeText(file.readText().replaceFirst("[", "[\"MCG1:garbage\","))
        assertEquals(rules.map { it.presetId }, relaunch().loadSavedRulesets().map { it.presetId })

        repo.saveCustomGameNames(mapOf("hearts" to "  Black Lady ", "spades" to "   "))
        assertEquals(mapOf("hearts" to "Black Lady"), relaunch().loadCustomGameNames())
    }

    @Test
    fun aTurnPasswordInTheOldPlainFileIsMovedOutOfIt() {
        savedProfile()
        File(store, "network.json").writeText("""{"turnUrl":"turn:t.example","turnUsername":"u","turnCredential":"hunter2"}""")
        assertEquals("hunter2", relaunch().loadNetworkSettings().turnCredential)
        assertFalse("hunter2" in File(store, "network.json").readText())
        val next = relaunch().loadNetworkSettings()
        assertEquals(listOf("turn:t.example", "u", "hunter2"), listOf(next.turnUrl, next.turnUsername, next.turnCredential))
    }

    @Test
    fun aTurnPasswordThatCouldNotBeReadIsNotErasedBySavingOtherSettings() {
        savedProfile()
        val settings = NetworkSettings(turnUrl = "turn:t.example", turnUsername = "u", turnCredential = "hunter2")
        relaunch().saveNetworkSettings(settings)
        val sealed = secretsFile.readText()

        val repo = relaunch()
        secretsFile.writeText("ks1:not-readable-yet")
        val seen = repo.loadNetworkSettings()
        assertEquals("", seen.turnCredential)
        secretsFile.writeText(sealed)
        repo.saveNetworkSettings(seen.copy(turnUrl = settings.turnUrl, turnUsername = settings.turnUsername, autoRefreshOnlineRooms = true))
        assertEquals(settings.copy(autoRefreshOnlineRooms = true), relaunch().loadNetworkSettings())

        // Once it has been read, clearing it really clears it.
        val healthy = relaunch()
        healthy.saveNetworkSettings(healthy.loadNetworkSettings().copy(turnCredential = ""))
        assertEquals("", relaunch().loadNetworkSettings().turnCredential)
    }

    @Test
    fun settingsTooLargeToReadBackAreRefusedAndTheOldOnesKept() {
        savedProfile()
        val repo = relaunch()
        val good = NetworkSettings(signalingServerUrl = "wss://mine.example/ws")
        repo.saveNetworkSettings(good)
        assertThrows(IllegalArgumentException::class.java) {
            repo.saveNetworkSettings(good.copy(signalingServerUrl = "wss://" + "x".repeat(300 * 1024)))
        }
        assertEquals(good, relaunch().loadNetworkSettings())
    }

    @Test
    fun onlyTheTwentyNewestPausedMatchesAreKept() {
        val repo = relaunch()
        for (i in 1..22) repo.savePausedMatch(paused("m$i", "p", savedAt = i.toLong()))
        assertEquals((22 downTo 3).map { "m$it" }, repo.loadPausedMatches().map { it.matchId })
        repo.replacePausedMatch("m22", paused("new", "p", savedAt = 50L))
        assertEquals(listOf("new", "m21"), repo.loadPausedMatches().take(2).map { it.matchId })
        repo.removePausedMatch("new")
        assertEquals("m21", repo.loadPausedMatches().first().matchId)
    }

    @Test
    fun aLongReplayKeepsItsEndingAndSaysWhatWasLeftOut() {
        val repo = relaunch()
        repo.appendDealReplay(replay("long", (1..2_500).map { "event $it" }))
        val stored = relaunch().loadDealHistory().single()
        assertEquals(2_000, stored.events.size)
        assertEquals("event 2500", stored.events.last())
        assertTrue(stored.events.first(), "501" in stored.events.first())
        assertEquals(mapOf("p0" to listOf("AS", "KS")), stored.shownHandsByPeer)
        assertEquals(setOf("p1"), stored.redactedFoldedPeers)
    }

    @Test
    fun anArchiveNearItsSizeLimitDropsTheOldestReplays() {
        val repo = relaunch()
        val large = List(1_000) { "x".repeat(1_500) }
        for (i in 1..4) repo.appendDealReplay(replay("d$i", large))
        assertEquals(listOf("d4", "d3"), relaunch().loadDealHistory().map { it.dealId })
        assertThrows(IllegalArgumentException::class.java) { repo.appendDealReplay(replay("huge", List(1_000) { "x".repeat(5_000) })) }
        assertEquals("a replay too big to store changes nothing", listOf("d4", "d3"), relaunch().loadDealHistory().map { it.dealId })
    }

    @Test
    fun statsCountStreaksAndTheMostPlayedGamesStayWhenFull() {
        val repo = relaunch()
        fun play(preset: String, won: Boolean, pot: Long = 0L, deals: Int = 1) =
            repo.recordMatchOutcome("poker-vying", preset, listOf("friend"), won, deals, pot)
        play("texas-holdem", won = true, pot = 50L)
        play("texas-holdem", won = true, pot = 20L)
        play("texas-holdem", won = false)
        play("omaha", won = true)
        val stats = relaunch().loadStats()
        val holdem = stats.byPreset.getValue("texas-holdem")
        assertEquals(listOf(3, 2, 1, 0, 2), listOf(holdem.dealsPlayed, holdem.matchesWon, holdem.matchesLost, holdem.currentWinStreak, holdem.bestWinStreak))
        assertEquals(50L, holdem.highestScoreOrPot)
        assertEquals(4, stats.headToHeadByPeerKey.getValue("friend").dealsPlayed)

        val buckets = (1..500).joinToString(",") { "\"g$it\":{\"deals\":${it + 10}}" }
        File(store, "stats.json").writeText("{\"byPreset\":{$buckets}}")
        relaunch().recordMatchOutcome("f", "newcomer", emptyList(), localWon = true, dealsPlayed = 99, highlightScoreOrPot = 0L)
        val full = relaunch().loadStats().byPreset
        assertEquals(500, full.size)
        assertTrue("newcomer" in full && "g1" !in full && "g500" in full)
    }

    @Test
    fun aFailedSaveKeepsThePreviousFile() {
        val repo = relaunch()
        repo.saveFavorites(setOf("hearts"))
        val blocker = File(store, "favorites.json.tmp").apply { mkdirs() }
        File(blocker, "x").writeText("in the way")
        assertThrows(IOException::class.java) { repo.saveFavorites(setOf("spades")) }
        assertEquals(setOf("hearts"), relaunch().loadFavorites())
    }
}
