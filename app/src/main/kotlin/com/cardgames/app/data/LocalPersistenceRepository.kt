package com.cardgames.app.data

import android.content.Context
import com.cardgames.app.network.NetworkSettings
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.model.*
import com.cardgames.core.storage.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class AppThemeMode {
    SYSTEM,
    DARK,
    LIGHT
}

enum class TableFeltTheme(val defaultLabel: String) {
    EMERALD_FELT("Emerald Felt"),
    MIDNIGHT_NAVY("Midnight Navy"),
    BURGUNDY_PARLOR("Burgundy Parlor"),
    WARM_WALNUT("Warm Walnut")
}

enum class CardBackPattern(val defaultLabel: String) {
    CLASSIC_LATTICE("Classic Lattice"),
    ROYAL_TARTAN("Royal Tartan"),
    GEOMETRIC_DIAMOND("Geometric Diamond"),
    HANAFUDA_CREST("Hanafuda Crest")
}

data class UiPreferences(
    val preferredSkin: RegionalSuitSkin = RegionalSuitSkin.FRENCH_CLASSIC,
    val learnerOverlay: LearnerOverlayConfig = LearnerOverlayConfig(
        showCardPointValues = true,
        showHanafudaMonthAndTier = true
    ),
    val soundEnabled: Boolean = true,
    val hapticsEnabled: Boolean = true,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val highContrast: Boolean = false,
    val reduceMotion: Boolean = false,
    val languageTag: String = CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG,
    val sortHandByRank: Boolean = false,
    val aiPaceMs: Long = 380L,
    val feltTheme: TableFeltTheme = TableFeltTheme.EMERALD_FELT,
    val cardBackPattern: CardBackPattern = CardBackPattern.CLASSIC_LATTICE,
    val defaultAiTier: Int = 6,
    val screenPrivacyEnabled: Boolean = false
)

/**
 * Persistence contract implemented by [LocalPersistenceRepository] and fakeable in pure JVM unit tests (Issues #14, #20).
 */
interface AppPersistenceGateway {
    fun loadOrCreateProfile(): PlayerProfile
    fun saveProfile(profile: PlayerProfile)
    fun loadSavedRulesets(): List<Ruleset>
    fun saveRulesets(rulesets: List<Ruleset>)
    fun loadFavorites(): Set<String>
    fun saveFavorites(favorites: Set<String>)
    fun loadPausedMatches(): List<PausedMatchSnapshot>
    fun savePausedMatch(snapshot: PausedMatchSnapshot)
    fun removePausedMatch(matchId: String)
    fun loadDealHistory(): List<DealReplayRecord>
    fun appendDealReplay(record: DealReplayRecord)
    fun loadStats(): LocalStatsSnapshot
    fun recordMatchOutcome(
        familyId: String,
        presetId: String,
        opponentPeerKeys: Collection<String>,
        localWon: Boolean,
        dealsPlayed: Int,
        highlightScoreOrPot: Long = 0L
    )
    fun loadUiPreferences(): UiPreferences
    fun saveUiPreferences(prefs: UiPreferences)
    fun loadNetworkSettings(): NetworkSettings
    fun saveNetworkSettings(settings: NetworkSettings)
    fun loadCustomGameNames(): Map<String, String> = emptyMap()
    fun saveCustomGameNames(names: Map<String, String>) {}
    fun eraseAllLocalData(): PlayerProfile = loadOrCreateProfile()
}

/**
 * Atomic local persistence for PlayerProfile (Ed25519 keypair), saved Custom Rulesets,
 * Favorite Presets, Custom Game Names, Paused Structured Matches, Deal Replay History, Stats,
 * UI Preferences, and NetworkSettings (Issues #7, #14, #20, #34).
 *
 * Device-bound secrets (`privateKeyHex` and optional `turnCredential`) are encrypted at rest via
 * [SecretStorageCipher] (Android Keystore AES-256-GCM) and stored in a sibling `mcg_secrets/`
 * directory excluded from Android Auto Backup (`data_extraction_rules.xml` & `full_backup_content.xml`).
 */
class LocalPersistenceRepository(
    private val baseDir: File,
    private val secretsDir: File = File(baseDir, ".mcg_secrets")
) : AppPersistenceGateway {
    constructor(context: Context) : this(
        baseDir = File(context.applicationContext.filesDir, "mcg_store"),
        secretsDir = File(context.applicationContext.filesDir, "mcg_secrets")
    )

    init {
        baseDir.mkdirs()
        secretsDir.mkdirs()
        restrictToOwner(baseDir, isDir = true)
        restrictToOwner(secretsDir, isDir = true)
    }

    companion object {
        private const val MAX_SMALL_FILE_BYTES = 256 * 1024
        private const val MAX_LARGE_FILE_BYTES = 4 * 1024 * 1024
        private const val MAX_SAVED_RULESETS = 200
        private const val MAX_FAVORITES = 500
        private const val MAX_CUSTOM_NAMES = 500
        private const val MAX_STAT_ENTRIES = 500
    }

    private fun readBoundedBytes(file: File, maxBytes: Int): ByteArray? {
        if (!file.exists() || !file.isFile) return null
        val len = file.length()
        if (len <= 0L || len > maxBytes.toLong()) return null
        return runCatching { file.readBytes() }.getOrNull()?.takeIf { it.size <= maxBytes }
    }

    private fun readBoundedText(file: File, maxBytes: Int): String? =
        readBoundedBytes(file, maxBytes)?.toString(Charsets.UTF_8)

    private fun restrictToOwner(file: File, isDir: Boolean = false) {
        runCatching {
            file.setReadable(false, false)
            file.setReadable(true, true)
            file.setWritable(false, false)
            file.setWritable(true, true)
            if (isDir) {
                file.setExecutable(false, false)
                file.setExecutable(true, true)
            } else {
                file.setExecutable(false, false)
            }
        }
    }

    private val profileFile = File(baseDir, "profile.json")
    private val secretsFile = File(secretsDir, "device_secrets.enc")
    private val rulesetsFile = File(baseDir, "rulesets.json")
    private val favoritesFile = File(baseDir, "favorites.json")
    private val customNamesFile = File(baseDir, "custom_names.json")
    private val networkFile = File(baseDir, "network.json")
    private val pausedMatchesPbFile = File(baseDir, "paused_matches.pb")
    private val pausedMatchesFile = File(baseDir, "paused_matches.json")
    private val replayHistoryFile = File(baseDir, "deal_history.json")
    private val statsFile = File(baseDir, "stats.json")
    private val prefsFile = File(baseDir, "ui_prefs.json")

    private fun loadSecretsJson(): JSONObject {
        val raw = readBoundedText(secretsFile, MAX_SMALL_FILE_BYTES) ?: return JSONObject()
        val decrypted = SecretStorageCipher.decrypt(raw) ?: return JSONObject()
        return runCatching { JSONObject(decrypted) }.getOrDefault(JSONObject())
    }

    private fun saveSecretsJson(obj: JSONObject) {
        secretsDir.mkdirs()
        restrictToOwner(secretsDir, isDir = true)
        writeAtomically(secretsFile, SecretStorageCipher.encrypt(obj.toString()), ownerOnly = true)
    }

    override fun loadOrCreateProfile(): PlayerProfile {
        val raw = readBoundedText(profileFile, MAX_SMALL_FILE_BYTES)
        if (raw != null) {
            runCatching {
                val obj = JSONObject(raw)
                val displayName = obj.getString("displayName")
                val avatarColorHex = obj.getLong("avatarColorHex")
                val publicKeyHex = obj.getString("publicKeyHex")
                val legacyPrivateKey = obj.optString("privateKeyHex", "")
                val secretPrivateKey = loadSecretsJson().optString("privateKeyHex", "")
                val resolvedPrivateKey = secretPrivateKey.ifBlank { legacyPrivateKey }
                if (resolvedPrivateKey.isNotBlank()) {
                    val profile = PlayerProfile(
                        displayName = displayName,
                        avatarColorHex = avatarColorHex,
                        publicKeyHex = publicKeyHex,
                        privateKeyHex = resolvedPrivateKey
                    )
                    // Seamlessly migrate legacy plaintext private key out of backup-eligible profile.json
                    if (legacyPrivateKey.isNotBlank() || secretPrivateKey.isBlank()) {
                        saveProfile(profile)
                    }
                    return profile
                }
                // After restoring from cloud backup on a new device without mcg_secrets, mint a fresh local keypair
                val regenerated = Ed25519.createProfile(displayName).copy(avatarColorHex = avatarColorHex)
                saveProfile(regenerated)
                return regenerated
            }
        }
        val created = Ed25519.createProfile("Player")
        saveProfile(created)
        return created
    }

    override fun saveProfile(profile: PlayerProfile) {
        baseDir.mkdirs()
        restrictToOwner(baseDir, isDir = true)
        val obj = JSONObject().apply {
            put("displayName", profile.displayName)
            put("avatarColorHex", profile.avatarColorHex)
            put("publicKeyHex", profile.publicKeyHex)
        }
        writeAtomically(profileFile, obj.toString())
        val secrets = loadSecretsJson()
        secrets.put("privateKeyHex", profile.privateKeyHex)
        saveSecretsJson(secrets)
    }

    override fun eraseAllLocalData(): PlayerProfile {
        baseDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        secretsDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        SecretStorageCipher.deleteKeystoreKey()
        baseDir.mkdirs()
        secretsDir.mkdirs()
        restrictToOwner(baseDir, isDir = true)
        restrictToOwner(secretsDir, isDir = true)
        val fresh = Ed25519.createProfile("Player")
        saveProfile(fresh)
        return fresh
    }

    override fun loadSavedRulesets(): List<Ruleset> {
        val raw = readBoundedText(rulesetsFile, MAX_LARGE_FILE_BYTES) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val count = minOf(arr.length(), MAX_SAVED_RULESETS)
            (0 until count).mapNotNull { i ->
                runCatching { RulesetCodec.fromShareCode(arr.getString(i)) }.getOrNull()
            }
        }.getOrDefault(emptyList())
    }

    override fun saveRulesets(rulesets: List<Ruleset>) {
        val arr = JSONArray()
        for (rs in rulesets.take(MAX_SAVED_RULESETS)) arr.put(RulesetCodec.toShareCode(rs))
        writeAtomically(rulesetsFile, arr.toString())
    }

    override fun loadFavorites(): Set<String> {
        val raw = readBoundedText(favoritesFile, MAX_SMALL_FILE_BYTES) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            val count = minOf(arr.length(), MAX_FAVORITES)
            (0 until count).map { arr.getString(it) }.toSet()
        }.getOrDefault(emptySet())
    }

    override fun saveFavorites(favorites: Set<String>) {
        writeAtomically(favoritesFile, JSONArray(favorites.sorted().take(MAX_FAVORITES)).toString())
    }

    override fun loadCustomGameNames(): Map<String, String> {
        val raw = readBoundedText(customNamesFile, MAX_SMALL_FILE_BYTES) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            obj.keys().asSequence()
                .take(MAX_CUSTOM_NAMES)
                .mapNotNull { key ->
                    val value = obj.optString(key, "").trim()
                    if (value.isNotEmpty()) key to value else null
                }
                .toMap()
        }.getOrDefault(emptyMap())
    }

    override fun saveCustomGameNames(names: Map<String, String>) {
        val obj = JSONObject()
        for ((k, v) in names.toSortedMap().entries.take(MAX_CUSTOM_NAMES)) {
            val clean = v.trim()
            if (clean.isNotEmpty()) obj.put(k, clean)
        }
        writeAtomically(customNamesFile, obj.toString())
    }

    override fun loadPausedMatches(): List<PausedMatchSnapshot> {
        val pbBytes = readBoundedBytes(pausedMatchesPbFile, MAX_LARGE_FILE_BYTES)
        if (pbBytes != null) {
            val decoded = runCatching {
                com.cardgames.core.protocol.PausedMatchProtobufCodec.decodeList(pbBytes)
            }.getOrNull()
            if (decoded != null) return decoded
        }
        val legacyRaw = readBoundedText(pausedMatchesFile, MAX_LARGE_FILE_BYTES) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(legacyRaw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                val scoreObj = o.getJSONObject("seatScores")
                val scores = scoreObj.keys().asSequence().associateWith { scoreObj.getInt(it) }
                val cumObj = o.optJSONObject("cumulativeScoresBySeat")
                val cumScores = if (cumObj == null) emptyMap() else cumObj.keys().asSequence()
                    .mapNotNull { k -> k.toIntOrNull()?.let { it to cumObj.getInt(k) } }.toMap()
                val seatsArr = o.optJSONArray("seats")
                val seats = if (seatsArr == null) emptyList() else (0 until seatsArr.length()).map { idx ->
                    val s = seatsArr.getJSONObject(idx)
                    Seat(
                        seatIndex = s.getInt("seatIndex"),
                        peerId = s.getString("peerId"),
                        displayName = s.getString("displayName"),
                        isAi = s.optBoolean("isAi", false),
                        aiDifficultyTier = s.optInt("aiDifficultyTier", 5),
                        aiRunnerPeerId = s.optString("aiRunnerPeerId", "").takeIf { it.isNotBlank() }
                    )
                }
                val histArr = o.optJSONArray("dealActionHistory")
                val actionHistory = if (histArr == null) emptyList() else (0 until histArr.length()).map { histArr.getString(it) }
                val evArr = o.optJSONArray("recentEvents")
                val recentEvents = if (evArr == null) emptyList() else (0 until evArr.length()).map { evArr.getString(it) }
                PausedMatchSnapshot(
                    matchId = o.getString("matchId"),
                    rulesetCode = o.getString("rulesetCode"),
                    familyId = o.getString("familyId"),
                    presetId = o.getString("presetId"),
                    fairPlayMode = FairPlayMode.valueOf(o.getString("fairPlayMode")),
                    dealNumber = o.getInt("dealNumber"),
                    seatScores = scores,
                    savedAtEpochMs = o.getLong("savedAtEpochMs"),
                    playMode = runCatching { PlayMode.valueOf(o.optString("playMode", PlayMode.SOLO_AI.name)) }.getOrDefault(PlayMode.SOLO_AI),
                    seats = seats,
                    cumulativeScoresBySeat = cumScores,
                    dealSeed = o.optLong("dealSeed", 0L),
                    dealActionHistory = actionHistory,
                    recentEvents = recentEvents
                )
            }.sortedByDescending { it.savedAtEpochMs }
        }.getOrDefault(emptyList())
    }

    override fun savePausedMatch(snapshot: PausedMatchSnapshot) {
        val updated = (loadPausedMatches().filterNot { it.matchId == snapshot.matchId } + snapshot)
            .sortedByDescending { it.savedAtEpochMs }
            .take(20)
        writeAtomicallyBytes(
            pausedMatchesPbFile,
            com.cardgames.core.protocol.PausedMatchProtobufCodec.encodeList(updated)
        )
    }

    override fun removePausedMatch(matchId: String) {
        val remaining = loadPausedMatches().filterNot { it.matchId == matchId }
        writeAtomicallyBytes(
            pausedMatchesPbFile,
            com.cardgames.core.protocol.PausedMatchProtobufCodec.encodeList(remaining)
        )
    }

    override fun loadDealHistory(): List<DealReplayRecord> {
        val raw = readBoundedText(replayHistoryFile, MAX_LARGE_FILE_BYTES) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val count = minOf(arr.length(), 100)
            (0 until count).map { i ->
                val o = arr.getJSONObject(i)
                val evArr = o.getJSONArray("events")
                val events = (0 until minOf(evArr.length(), 1000)).map { evArr.getString(it) }
                val redArr = o.optJSONArray("redactedFoldedPeers")
                val redacted = if (redArr == null) emptySet() else (0 until minOf(redArr.length(), 64)).map { redArr.getString(it) }.toSet()
                val deltaObj = o.getJSONObject("scoreDeltas")
                val deltas = deltaObj.keys().asSequence().take(64).associateWith { deltaObj.getInt(it) }
                val shownObj = o.optJSONObject("shownHandsByPeer")
                val shownHands = if (shownObj == null) emptyMap() else shownObj.keys().asSequence().take(64).associateWith { k ->
                    val a = shownObj.getJSONArray(k)
                    (0 until minOf(a.length(), 256)).map { a.getString(it) }
                }
                DealReplayRecord(
                    dealId = o.getString("dealId"),
                    matchId = o.getString("matchId"),
                    familyId = o.getString("familyId"),
                    presetId = o.getString("presetId"),
                    isRealTimeSummaryOnly = o.optBoolean("isRealTimeSummaryOnly", false),
                    events = events,
                    shownHandsByPeer = shownHands,
                    redactedFoldedPeers = redacted,
                    scoreDeltasByPeer = deltas,
                    completedAtEpochMs = o.getLong("completedAtEpochMs"),
                    auditDeckCommitmentHash = o.optString("auditDeckCommitmentHash", "").takeIf { it.isNotBlank() }
                )
            }
        }.getOrDefault(emptyList())
    }

    override fun appendDealReplay(record: DealReplayRecord) {
        val updated = (listOf(record) + loadDealHistory()).take(100)
        val arr = JSONArray()
        for (r in updated) {
            arr.put(JSONObject().apply {
                put("dealId", r.dealId)
                put("matchId", r.matchId)
                put("familyId", r.familyId)
                put("presetId", r.presetId)
                put("isRealTimeSummaryOnly", r.isRealTimeSummaryOnly)
                put("events", JSONArray(r.events))
                put("shownHandsByPeer", JSONObject().apply {
                    for ((k, v) in r.shownHandsByPeer) put(k, JSONArray(v))
                })
                put("redactedFoldedPeers", JSONArray(r.redactedFoldedPeers.sorted()))
                put("scoreDeltas", JSONObject(r.scoreDeltasByPeer))
                put("completedAtEpochMs", r.completedAtEpochMs)
                put("auditDeckCommitmentHash", r.auditDeckCommitmentHash ?: "")
            })
        }
        writeAtomically(replayHistoryFile, arr.toString())
    }

    override fun loadStats(): LocalStatsSnapshot {
        val raw = readBoundedText(statsFile, MAX_LARGE_FILE_BYTES) ?: return LocalStatsSnapshot()
        return runCatching {
            val o = JSONObject(raw)
            LocalStatsSnapshot(
                byFamily = decodeStatMap(o.optJSONObject("byFamily")),
                byPreset = decodeStatMap(o.optJSONObject("byPreset")),
                headToHeadByPeerKey = decodeStatMap(o.optJSONObject("h2h"))
            )
        }.getOrDefault(LocalStatsSnapshot())
    }

    override fun recordMatchOutcome(
        familyId: String,
        presetId: String,
        opponentPeerKeys: Collection<String>,
        localWon: Boolean,
        dealsPlayed: Int,
        highlightScoreOrPot: Long
    ) {
        val prev = loadStats()
        fun bump(map: Map<String, StatBucket>, key: String): Map<String, StatBucket> {
            val cur = map[key] ?: StatBucket()
            val streak = if (localWon) cur.currentWinStreak + 1 else 0
            val updated = map + (key to StatBucket(
                dealsPlayed = cur.dealsPlayed + dealsPlayed,
                matchesWon = cur.matchesWon + if (localWon) 1 else 0,
                matchesLost = cur.matchesLost + if (localWon) 0 else 1,
                currentWinStreak = streak,
                bestWinStreak = maxOf(cur.bestWinStreak, streak),
                highestScoreOrPot = maxOf(cur.highestScoreOrPot, highlightScoreOrPot)
            ))
            return if (updated.size <= MAX_STAT_ENTRIES) {
                updated
            } else {
                updated.entries
                    .sortedByDescending { it.value.dealsPlayed }
                    .take(MAX_STAT_ENTRIES)
                    .associate { it.key to it.value }
            }
        }
        var h2h = prev.headToHeadByPeerKey
        for (k in opponentPeerKeys.take(32)) h2h = bump(h2h, k)
        val next = LocalStatsSnapshot(
            byFamily = bump(prev.byFamily, familyId),
            byPreset = bump(prev.byPreset, presetId),
            headToHeadByPeerKey = h2h
        )
        val root = JSONObject().apply {
            put("byFamily", encodeStatMap(next.byFamily))
            put("byPreset", encodeStatMap(next.byPreset))
            put("h2h", encodeStatMap(next.headToHeadByPeerKey))
        }
        writeAtomically(statsFile, root.toString())
    }

    override fun loadUiPreferences(): UiPreferences {
        val raw = readBoundedText(prefsFile, MAX_SMALL_FILE_BYTES) ?: return UiPreferences()
        return runCatching {
            val o = JSONObject(raw)
            val parsedTheme = runCatching {
                AppThemeMode.valueOf(o.optString("themeMode", AppThemeMode.SYSTEM.name))
            }.getOrDefault(AppThemeMode.SYSTEM)
            val parsedFelt = runCatching {
                TableFeltTheme.valueOf(o.optString("feltTheme", TableFeltTheme.EMERALD_FELT.name))
            }.getOrDefault(TableFeltTheme.EMERALD_FELT)
            val parsedBack = runCatching {
                CardBackPattern.valueOf(o.optString("cardBackPattern", CardBackPattern.CLASSIC_LATTICE.name))
            }.getOrDefault(CardBackPattern.CLASSIC_LATTICE)
            UiPreferences(
                preferredSkin = RegionalSuitSkin.valueOf(o.optString("skin", RegionalSuitSkin.FRENCH_CLASSIC.name)),
                learnerOverlay = LearnerOverlayConfig(
                    showCardPointValues = o.optBoolean("showPoints", true),
                    showHanafudaMonthAndTier = o.optBoolean("showHana", true),
                    showTrumpAndRankBadges = o.optBoolean("showTrump", false),
                    showHandRankHelper = o.optBoolean("showHandRank", false)
                ),
                soundEnabled = o.optBoolean("sound", true),
                hapticsEnabled = o.optBoolean("haptics", true),
                themeMode = parsedTheme,
                highContrast = o.optBoolean("highContrast", false),
                reduceMotion = o.optBoolean("reduceMotion", false),
                languageTag = o.optString("languageTag", CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG),
                sortHandByRank = o.optBoolean("sortHandByRank", false),
                aiPaceMs = o.optLong("aiPaceMs", 380L).coerceIn(80L, 1500L),
                feltTheme = parsedFelt,
                cardBackPattern = parsedBack,
                defaultAiTier = o.optInt("defaultAiTier", 6).coerceIn(1, 10),
                screenPrivacyEnabled = o.optBoolean("screenPrivacyEnabled", false)
            )
        }.getOrDefault(UiPreferences())
    }

    override fun saveUiPreferences(prefs: UiPreferences) {
        val o = JSONObject().apply {
            put("skin", prefs.preferredSkin.name)
            put("showPoints", prefs.learnerOverlay.showCardPointValues)
            put("showHana", prefs.learnerOverlay.showHanafudaMonthAndTier)
            put("showTrump", prefs.learnerOverlay.showTrumpAndRankBadges)
            put("showHandRank", prefs.learnerOverlay.showHandRankHelper)
            put("sound", prefs.soundEnabled)
            put("haptics", prefs.hapticsEnabled)
            put("themeMode", prefs.themeMode.name)
            put("highContrast", prefs.highContrast)
            put("reduceMotion", prefs.reduceMotion)
            put("languageTag", prefs.languageTag)
            put("sortHandByRank", prefs.sortHandByRank)
            put("aiPaceMs", prefs.aiPaceMs)
            put("feltTheme", prefs.feltTheme.name)
            put("cardBackPattern", prefs.cardBackPattern.name)
            put("defaultAiTier", prefs.defaultAiTier.coerceIn(1, 10))
            put("screenPrivacyEnabled", prefs.screenPrivacyEnabled)
        }
        writeAtomically(prefsFile, o.toString())
    }

    override fun loadNetworkSettings(): NetworkSettings {
        val raw = readBoundedText(networkFile, MAX_SMALL_FILE_BYTES) ?: return NetworkSettings()
        return runCatching {
            val obj = JSONObject(raw)
            val stuns = obj.optJSONArray("stunUrls")?.let { arr ->
                (0 until minOf(arr.length(), 16)).map { arr.getString(it) }
            } ?: NetworkSettings().stunUrls
            val legacyTurnCred = obj.optString("turnCredential", "")
            val secretTurnCred = loadSecretsJson().optString("turnCredential", "")
            val resolvedTurnCred = secretTurnCred.ifBlank { legacyTurnCred }
            val loaded = NetworkSettings(
                signalingServerUrl = obj.optString("signalingServerUrl", NetworkSettings().signalingServerUrl),
                stunUrls = stuns,
                turnUrl = obj.optString("turnUrl", ""),
                turnUsername = obj.optString("turnUsername", ""),
                turnCredential = resolvedTurnCred,
                autoScanWifiAndBluetooth = obj.optBoolean("autoScanWifiAndBluetooth", false),
                autoRefreshOnlineRooms = obj.optBoolean("autoRefreshOnlineRooms", false)
            )
            // Migrate legacy plaintext TURN credential out of backup-eligible network.json
            if (legacyTurnCred.isNotBlank()) {
                saveNetworkSettings(loaded)
            }
            loaded
        }.getOrDefault(NetworkSettings())
    }

    override fun saveNetworkSettings(settings: NetworkSettings) {
        val obj = JSONObject().apply {
            put("signalingServerUrl", settings.signalingServerUrl)
            put("stunUrls", JSONArray(settings.stunUrls.take(16)))
            put("turnUrl", settings.turnUrl)
            put("turnUsername", settings.turnUsername)
            put("autoScanWifiAndBluetooth", settings.autoScanWifiAndBluetooth)
            put("autoRefreshOnlineRooms", settings.autoRefreshOnlineRooms)
        }
        writeAtomically(networkFile, obj.toString())
        val secrets = loadSecretsJson()
        if (settings.turnCredential.isNotBlank()) {
            secrets.put("turnCredential", settings.turnCredential)
        } else {
            secrets.remove("turnCredential")
        }
        saveSecretsJson(secrets)
    }

    private fun encodeStatMap(map: Map<String, StatBucket>): JSONObject = JSONObject().apply {
        for ((k, b) in map) {
            put(k, JSONObject().apply {
                put("deals", b.dealsPlayed)
                put("won", b.matchesWon)
                put("lost", b.matchesLost)
                put("streak", b.currentWinStreak)
                put("best", b.bestWinStreak)
                put("high", b.highestScoreOrPot)
            })
        }
    }

    private fun decodeStatMap(obj: JSONObject?): Map<String, StatBucket> {
        if (obj == null) return emptyMap()
        return obj.keys().asSequence().take(MAX_STAT_ENTRIES).associateWith { k ->
            val b = obj.getJSONObject(k)
            StatBucket(
                dealsPlayed = b.optInt("deals", 0),
                matchesWon = b.optInt("won", 0),
                matchesLost = b.optInt("lost", 0),
                currentWinStreak = b.optInt("streak", 0),
                bestWinStreak = b.optInt("best", 0),
                highestScoreOrPot = b.optLong("high", 0L)
            )
        }
    }

    private fun writeAtomically(target: File, content: String, ownerOnly: Boolean = false) {
        writeAtomicallyBytes(target, content.toByteArray(Charsets.UTF_8), ownerOnly = ownerOnly)
    }

    private fun writeAtomicallyBytes(target: File, bytes: ByteArray, ownerOnly: Boolean = false) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        if (ownerOnly) {
            runCatching {
                if (tmp.exists()) tmp.delete()
                tmp.createNewFile()
            }
            restrictToOwner(tmp, isDir = false)
        }
        tmp.writeBytes(bytes)
        if (ownerOnly) {
            restrictToOwner(tmp, isDir = false)
        }
        if (!tmp.renameTo(target)) {
            if (ownerOnly) {
                runCatching { if (!target.exists()) target.createNewFile() }
                restrictToOwner(target, isDir = false)
            }
            target.writeBytes(bytes)
            tmp.delete()
        }
        if (ownerOnly) {
            restrictToOwner(target, isDir = false)
        }
    }
}
