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
    val screenPrivacyEnabled: Boolean = false,
    /** Explanations are written out under every setting instead of waiting behind an info button. */
    val showDescriptions: Boolean = false
) {
    /** "Maximum accessibility": high contrast, reduced motion and written descriptions, all on. */
    val maxAccessibility: Boolean get() = highContrast && reduceMotion && showDescriptions

    fun withMaxAccessibility(on: Boolean): UiPreferences =
        copy(highContrast = on, reduceMotion = on, showDescriptions = on)
}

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
    /**
     * Saves [record]. Returns every place an unreadable archive was moved to, relative to the store,
     * that [acknowledgeReplayRecovery] hasn't yet been told the player saw; empty when there are none.
     */
    fun appendDealReplay(record: DealReplayRecord): List<String>
    /** The player has seen these recovery [paths]; stop reporting them, and only them. */
    fun acknowledgeReplayRecovery(paths: Collection<String>) {}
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
    fun rebindPausedMatchesPeerId(oldPeerId: String, newPeerId: String) {}
    /** Retries a recorded paused-match rebind for [currentPublicKeyHex]; true if it's still unfinished. */
    fun hasUnfinishedRebind(currentPublicKeyHex: String): Boolean = false
    /** Replaces the local identity and rebinds paused-match seats from [oldPublicKeyHex] to the new key. */
    fun rotateIdentity(oldPublicKeyHex: String, replacement: PlayerProfile) {
        saveProfile(replacement)
        rebindPausedMatchesPeerId(oldPublicKeyHex, replacement.publicKeyHex)
    }
    /** Replaces the paused match [evictMatchId] with [snapshot]; implementations should commit both in one write. */
    fun replacePausedMatch(evictMatchId: String, snapshot: PausedMatchSnapshot) {
        removePausedMatch(evictMatchId)
        savePausedMatch(snapshot)
    }
    /** Deletes an encrypted secrets file that can no longer be decrypted (explicit user recovery only). */
    fun discardUnreadableSecrets() {}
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
        /** Start of the name an unreadable deal replay archive is kept under when a new one is started. */
        const val UNREADABLE_REPLAY_ARCHIVE_PREFIX = "deal_history.unreadable-"
        /** Folder in the store, excluded from backups, holding unreadable replay archives. */
        const val UNREADABLE_REPLAY_DIR = "unreadable_replays"
        /** Lists, one per line, the archives set aside that the player hasn't been told about yet. */
        const val UNREADABLE_REPLAY_PENDING_NOTE = "deal_history.unreadable.pending"
        private const val MAX_SMALL_FILE_BYTES = 256 * 1024
        private const val MAX_LARGE_FILE_BYTES = 4 * 1024 * 1024
        private const val MAX_SAVED_RULESETS = 200
        private const val MAX_FAVORITES = 500
        private const val MAX_CUSTOM_NAMES = 500
        private const val MAX_STAT_ENTRIES = 500
        /** The most saved matches the archive holds; past it, saving another drops the oldest. */
        const val MAX_PAUSED_MATCHES_STORED = 20
        /** Events kept per stored deal replay; the reader accepts exactly what the writer keeps. */
        private const val MAX_REPLAY_EVENTS = 2000
        private const val MAX_REPLAY_RECORDS = 100
    }

    /**
     * True while the TURN credential could not be read from the encrypted store, so the blank credential
     * held in memory means "unknown", not "cleared by the user".
     */
    @Volatile private var turnCredentialUnknown = false

    private sealed class SecretsLoadResult {
        data object Missing : SecretsLoadResult()
        data class Loaded(val json: JSONObject) : SecretsLoadResult()
        data class Failed(val reason: String, val cause: Throwable? = null) : SecretsLoadResult()
    }

    private fun readBoundedBytes(file: File, maxBytes: Int, allowEmpty: Boolean = false): ByteArray? {
        if (!file.exists() || !file.isFile) return null
        val len = file.length()
        val minLen = if (allowEmpty) 0L else 1L
        if (len < minLen || len > maxBytes.toLong()) return null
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
    private val pendingRebindFile = File(baseDir, "pending_identity_rebind.json")

    private fun loadSecretsResult(): SecretsLoadResult {
        if (!secretsFile.exists()) return SecretsLoadResult.Missing
        val raw = readBoundedText(secretsFile, MAX_SMALL_FILE_BYTES)
            ?: return SecretsLoadResult.Failed("Encrypted secrets file is unreadable or exceeds size limit")
        val decrypted = SecretStorageCipher.decrypt(raw)
            ?: return SecretsLoadResult.Failed("Encrypted secrets could not be decrypted (Keystore may be temporarily unavailable)")
        return runCatching { SecretsLoadResult.Loaded(JSONObject(decrypted)) }
            .getOrElse { SecretsLoadResult.Failed("Encrypted secrets payload is malformed", it) }
    }

    private fun saveSecretsJson(obj: JSONObject) {
        val encoded = SecretStorageCipher.encrypt(obj.toString()).toByteArray(Charsets.UTF_8)
        // Never replace the secrets file with one the reader would reject (that would lock out the identity).
        require(encoded.size <= MAX_SMALL_FILE_BYTES) {
            "Encrypted secrets would exceed the ${MAX_SMALL_FILE_BYTES / 1024} KiB storage limit; the previous secrets were kept"
        }
        secretsDir.mkdirs()
        restrictToOwner(secretsDir, isDir = true)
        writeAtomicallyBytes(secretsFile, encoded, ownerOnly = true)
    }

    /** True when an encrypted secrets file exists but cannot currently be read or decrypted. */
    fun hasUnreadableSecrets(): Boolean = loadSecretsResult() is SecretsLoadResult.Failed

    override fun discardUnreadableSecrets() {
        if (loadSecretsResult() !is SecretsLoadResult.Failed) return
        // Delete the key first: if that fails, the unreadable file stays, and so does the recovery
        // screen, so the player can try again. The next save mints a fresh key.
        try {
            SecretStorageCipher.deleteKeystoreKey()
        } catch (e: Exception) {
            throw java.io.IOException("Could not delete the old secrets key", e)
        }
        if (secretsFile.exists() && !secretsFile.delete()) {
            throw java.io.IOException("Could not delete the unreadable secrets file")
        }
    }

    /**
     * The rebind journal: every identity key this profile has had whose paused-match Seats may still
     * name it. Keys are added BEFORE a new identity is committed, and the journal is cleared only once
     * every listed key's Seats have moved to the current key AND profile.json names that key, so a
     * failure or a backup taken at any point in between can still be repaired (also on restore).
     */
    private fun readRebindJournal(): List<String> {
        if (!pendingRebindFile.exists()) return emptyList()
        val obj = readBoundedText(pendingRebindFile, MAX_SMALL_FILE_BYTES)
            ?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return emptyList()
        val arr = obj.optJSONArray("keys") ?: return emptyList()
        return (0 until arr.length()).map { arr.optString(it, "") }.filter { it.isNotBlank() }
    }

    private fun beginPendingRebind(oldPeerId: String, newPeerId: String) {
        val keys = (readRebindJournal() + oldPeerId + newPeerId).distinct()
        writeAtomically(pendingRebindFile, JSONObject().apply {
            put("keys", org.json.JSONArray(keys))
        }.toString())
    }

    private fun profileJsonPublicKey(): String? =
        readBoundedText(profileFile, MAX_SMALL_FILE_BYTES)
            ?.let { runCatching { JSONObject(it).optString("publicKeyHex", "") }.getOrNull() }

    /**
     * Moves paused-match Seats of every journaled key to [currentPeerId]. Clears the journal only once
     * all of them succeeded and profile.json names [currentPeerId]; otherwise it stays for a retry.
     */
    private fun completePendingRebind(currentPeerId: String) {
        val keys = readRebindJournal()
        if (keys.isEmpty()) {
            if (pendingRebindFile.exists()) runCatching { pendingRebindFile.delete() }
            return
        }
        val allMoved = keys.filter { it != currentPeerId }
            .map { runCatching { rebindPausedMatchesPeerId(it, currentPeerId) }.isSuccess }
            .all { it }
        if (!allMoved || profileJsonPublicKey() != currentPeerId) return
        runCatching { pendingRebindFile.delete() }
    }

    override fun hasUnfinishedRebind(currentPublicKeyHex: String): Boolean {
        completePendingRebind(currentPublicKeyHex)
        return pendingRebindFile.exists()
    }

    override fun rotateIdentity(oldPublicKeyHex: String, replacement: PlayerProfile) {
        val newPub = deriveAuthoritativePublicKeyHex(replacement.privateKeyHex, replacement.publicKeyHex)
        if (oldPublicKeyHex.isNotBlank() && oldPublicKeyHex != newPub) {
            beginPendingRebind(oldPublicKeyHex, newPub)
        }
        try {
            saveProfile(replacement)
        } catch (e: ProfileMetadataWriteException) {
            // The new key is committed: rebind now. The journal stays while profile.json names the
            // old key, so a backup taken meanwhile can still map both keys to a restored one.
            completePendingRebind(newPub)
            throw e
        }
        completePendingRebind(newPub)
    }

    private fun deriveAuthoritativePublicKeyHex(privateKeyHex: String, fallbackPublicKeyHex: String): String {
        val derived = runCatching {
            val seed = com.cardgames.core.crypto.hexToBytesOrNull(privateKeyHex)
            if (seed != null && seed.size == 32) {
                try {
                    Ed25519.derivePublicKey(seed).let { bytes ->
                        bytes.joinToString("") { "%02x".format(it) }
                    }
                } finally {
                    seed.fill(0)
                }
            } else null
        }.getOrNull()
        return derived ?: fallbackPublicKeyHex
    }

    private fun writeProfileJsonOnly(profile: PlayerProfile) {
        baseDir.mkdirs()
        restrictToOwner(baseDir, isDir = true)
        val obj = JSONObject().apply {
            put("displayName", profile.displayName)
            put("avatarColorHex", profile.avatarColorHex)
            put("publicKeyHex", profile.publicKeyHex)
        }
        writeAtomically(profileFile, obj.toString())
    }

    override fun loadOrCreateProfile(): PlayerProfile {
        val secretsRes = loadSecretsResult()
        if (secretsRes is SecretsLoadResult.Failed) {
            // Preserve the existing encrypted secrets file rather than regenerating and overwriting
            // the player's identity or TURN credentials on a transient Keystore failure.
            throw IllegalStateException(secretsRes.reason, secretsRes.cause)
        }
        val secretsObj = (secretsRes as? SecretsLoadResult.Loaded)?.json ?: JSONObject()
        val secretPrivateKey = secretsObj.optString("privateKeyHex", "")
        val secretPublicKey = secretsObj.optString("publicKeyHex", "")

        val raw = readBoundedText(profileFile, MAX_SMALL_FILE_BYTES)
        if (raw != null) {
            val parsedObj = runCatching { JSONObject(raw) }.getOrNull()
            if (parsedObj != null) {
                val displayName = parsedObj.optString("displayName", "Player").ifBlank { "Player" }
                val avatarColorHex = parsedObj.optLong("avatarColorHex", 0xFF1565C0L)
                val filePublicKey = parsedObj.optString("publicKeyHex", "")
                val legacyPrivateKey = parsedObj.optString("privateKeyHex", "")

                if (secretPrivateKey.isNotBlank()) {
                    // Authoritative private key is in encrypted device storage; derive/verify its
                    // matching public key so an interrupted rotation can never pair mismatched halves.
                    val authoritativePub = deriveAuthoritativePublicKeyHex(
                        secretPrivateKey,
                        secretPublicKey.ifBlank { filePublicKey }
                    )
                    val profile = PlayerProfile(
                        displayName = displayName,
                        avatarColorHex = avatarColorHex,
                        publicKeyHex = authoritativePub,
                        privateKeyHex = secretPrivateKey
                    )
                    if (legacyPrivateKey.isNotBlank() || filePublicKey != authoritativePub) {
                        runCatching { writeProfileJsonOnly(profile) }
                    }
                    if (secretPublicKey != authoritativePub) {
                        runCatching {
                            secretsObj.put("publicKeyHex", authoritativePub)
                            saveSecretsJson(secretsObj)
                        }
                    }
                    completePendingRebind(authoritativePub)
                    return profile
                }

                if (legacyPrivateKey.isNotBlank()) {
                    val authoritativePub = deriveAuthoritativePublicKeyHex(legacyPrivateKey, filePublicKey)
                    val legacyProfile = PlayerProfile(
                        displayName = displayName,
                        avatarColorHex = avatarColorHex,
                        publicKeyHex = authoritativePub,
                        privateKeyHex = legacyPrivateKey
                    )
                    // Commit encrypted secrets BEFORE stripping the legacy key from profile.json;
                    // if encryption fails transiently, retain the legacy profile for retry next launch.
                    runCatching { saveProfile(legacyProfile) }
                    return legacyProfile
                }

                // Restored from cloud backup on a new device where mcg_secrets/ was excluded:
                // mint a fresh device-bound keypair while preserving displayName & avatar,
                // and rebind restored paused-match seats from the backed-up publicKeyHex.
                val regenerated = Ed25519.createProfile(displayName).copy(avatarColorHex = avatarColorHex)
                // The journal (backed up with this store) may list keys rotated since profile.json was
                // written; rotateIdentity adds this one and moves all of them to the new key.
                rotateIdentity(filePublicKey, regenerated)
                return regenerated
            }
        }

        if (secretPrivateKey.isNotBlank()) {
            val authoritativePub = deriveAuthoritativePublicKeyHex(secretPrivateKey, secretPublicKey)
            val recovered = PlayerProfile(
                displayName = "Player",
                avatarColorHex = 0xFF1565C0L,
                publicKeyHex = authoritativePub,
                privateKeyHex = secretPrivateKey
            )
            runCatching { writeProfileJsonOnly(recovered) }
            completePendingRebind(authoritativePub)
            return recovered
        }

        val created = Ed25519.createProfile("Player")
        saveProfile(created)
        return created
    }

    override fun saveProfile(profile: PlayerProfile) {
        val authoritativePub = deriveAuthoritativePublicKeyHex(profile.privateKeyHex, profile.publicKeyHex)
        val normalized = if (authoritativePub == profile.publicKeyHex) profile else profile.copy(publicKeyHex = authoritativePub)
        val secretsRes = loadSecretsResult()
        if (secretsRes is SecretsLoadResult.Failed) {
            throw IllegalStateException("Refusing to overwrite unreadable encrypted secrets: ${secretsRes.reason}", secretsRes.cause)
        }
        val secrets = (secretsRes as? SecretsLoadResult.Loaded)?.json ?: JSONObject()
        secrets.put("privateKeyHex", normalized.privateKeyHex)
        secrets.put("publicKeyHex", normalized.publicKeyHex)
        // Commit the complete encrypted keypair BEFORE updating backup-eligible profile.json
        // so an interrupted write or legacy migration can never leave a torn pair or drop the key.
        saveSecretsJson(secrets)
        // The encrypted write is the commit point: the identity is saved now, and the next load
        // repairs profile.json from it. Report a failed profile.json write separately.
        try {
            writeProfileJsonOnly(normalized)
        } catch (e: Exception) {
            throw ProfileMetadataWriteException(e)
        }
    }

    override fun eraseAllLocalData(): PlayerProfile {
        baseDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        secretsDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        val leftovers = (baseDir.listFiles()?.toList().orEmpty() + secretsDir.listFiles()?.toList().orEmpty()).map { it.name }
        if (leftovers.isNotEmpty()) {
            throw java.io.IOException("Could not erase all local data (still present: ${leftovers.sorted().joinToString()}); try again")
        }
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

    override fun loadPausedMatches(): List<PausedMatchSnapshot> =
        runCatching { readPausedArchive() }.getOrDefault(emptyList())

    /**
     * The paused-match archive, or an exception when a file exists but can't be read. Changes to the
     * archive go through this, so an unreadable archive is never replaced by a list missing its matches.
     */
    private fun readPausedArchive(): List<PausedMatchSnapshot> {
        val pbExists = pausedMatchesPbFile.exists()
        val pbBytes = readBoundedBytes(pausedMatchesPbFile, MAX_LARGE_FILE_BYTES, allowEmpty = true)
        if (pbBytes != null) {
            val decoded = runCatching {
                com.cardgames.core.protocol.PausedMatchProtobufCodec.decodeList(pbBytes)
            }.getOrNull()
            if (decoded != null) return decoded
        }
        // An unreadable protobuf archive is newer than any legacy JSON left beside it; that JSON may be
        // stale, so refuse rather than let a save or rebind overwrite newer matches from it.
        if (pbExists) throw java.io.IOException("The paused-match archive couldn't be read")
        if (!pausedMatchesFile.exists()) return emptyList()
        val legacyRaw = readBoundedText(pausedMatchesFile, MAX_LARGE_FILE_BYTES)
            ?: throw java.io.IOException("The paused-match archive couldn't be read")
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
                    playMode = PlayMode.fromSerializedName(o.optString("playMode", PlayMode.SOLO_AI.name), PlayMode.SOLO_AI),
                    seats = seats,
                    cumulativeScoresBySeat = cumScores,
                    dealSeed = o.optLong("dealSeed", 0L),
                    dealActionHistory = actionHistory,
                    recentEvents = recentEvents
                )
            }.sortedByDescending { it.savedAtEpochMs }
        }.getOrElse { throw java.io.IOException("The paused-match archive couldn't be read", it) }
    }

    /** Encodes and commits the whole archive in one write, refusing archives the reader would reject. */
    private fun writePausedMatches(matches: List<PausedMatchSnapshot>) {
        val encoded = com.cardgames.core.protocol.PausedMatchProtobufCodec.encodeList(matches)
        require(encoded.size <= MAX_LARGE_FILE_BYTES) {
            "Paused matches would exceed the ${MAX_LARGE_FILE_BYTES / (1024 * 1024)} MiB storage limit; delete a paused match and try again"
        }
        writeAtomicallyBytes(pausedMatchesPbFile, encoded)
        if (pausedMatchesFile.exists()) runCatching { pausedMatchesFile.delete() }
    }

    override fun savePausedMatch(snapshot: PausedMatchSnapshot) {
        val updated = (readPausedArchive().filterNot { it.matchId == snapshot.matchId } + snapshot)
            .sortedByDescending { it.savedAtEpochMs }
            .take(MAX_PAUSED_MATCHES_STORED)
        writePausedMatches(updated)
    }

    override fun replacePausedMatch(evictMatchId: String, snapshot: PausedMatchSnapshot) {
        val updated = (readPausedArchive().filterNot { it.matchId == evictMatchId || it.matchId == snapshot.matchId } + snapshot)
            .sortedByDescending { it.savedAtEpochMs }
            .take(MAX_PAUSED_MATCHES_STORED)
        writePausedMatches(updated)
    }

    override fun removePausedMatch(matchId: String) {
        writePausedMatches(readPausedArchive().filterNot { it.matchId == matchId })
    }

    override fun rebindPausedMatchesPeerId(oldPeerId: String, newPeerId: String) {
        if (oldPeerId.isBlank() || newPeerId.isBlank() || oldPeerId == newPeerId) return
        // An unreadable archive throws, so the pending rebind stays for a later launch.
        val matches = readPausedArchive()
        if (matches.isEmpty()) return
        var changed = false
        val rebound = matches.map { snap ->
            val updatedSeats = snap.seats.map { seat ->
                val nextPeer = if (seat.peerId == oldPeerId) newPeerId else seat.peerId
                val nextRunner = if (seat.aiRunnerPeerId == oldPeerId) newPeerId else seat.aiRunnerPeerId
                if (nextPeer != seat.peerId || nextRunner != seat.aiRunnerPeerId) {
                    changed = true
                    seat.copy(peerId = nextPeer, aiRunnerPeerId = nextRunner)
                } else {
                    seat
                }
            }
            // Legacy snapshots without seat-indexed scores keep scores keyed by peer ID; move them with the seat.
            val updatedScores = if (oldPeerId in snap.seatScores) {
                changed = true
                val moved = LinkedHashMap(snap.seatScores)
                val score = moved.remove(oldPeerId)
                if (score != null && !moved.containsKey(newPeerId)) moved[newPeerId] = score
                moved
            } else {
                snap.seatScores
            }
            if (updatedSeats != snap.seats || updatedScores != snap.seatScores) {
                snap.copy(seats = updatedSeats, seatScores = updatedScores)
            } else {
                snap
            }
        }
        if (changed) {
            writePausedMatches(rebound)
        }
    }

    override fun loadDealHistory(): List<DealReplayRecord> =
        runCatching { readDealArchive() }.getOrDefault(emptyList())

    /**
     * The replay archive, or an IOException when a file exists but can't be read or parsed. Appends go
     * through this, so an unreadable archive is never replaced by one holding only the newest replay.
     */
    private fun readDealArchive(): List<DealReplayRecord> {
        if (!replayHistoryFile.exists()) return emptyList()
        val raw = readBoundedText(replayHistoryFile, MAX_LARGE_FILE_BYTES)
            ?: throw java.io.IOException("The deal replay archive couldn't be read")
        return runCatching {
            val arr = JSONArray(raw)
            val count = minOf(arr.length(), MAX_REPLAY_RECORDS)
            (0 until count).map { i ->
                val o = arr.getJSONObject(i)
                val evArr = o.getJSONArray("events")
                val events = (0 until minOf(evArr.length(), MAX_REPLAY_EVENTS)).map { evArr.getString(it) }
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
                    auditDeckCommitmentHash = o.optString("auditDeckCommitmentHash", "").takeIf { it.isNotBlank() },
                    deckSystemId = o.optString("deckSystemId", "").takeIf { it.isNotBlank() }
                )
            }
        }.getOrElse { throw java.io.IOException("The deal replay archive couldn't be parsed", it) }
    }

    /**
     * Keeps at most [MAX_REPLAY_EVENTS] events per replay: the most recent ones (which hold the deal's
     * result), preceded by an explicit line saying how many earlier events were left out.
     */
    private fun boundedReplayEvents(events: List<String>): List<String> {
        if (events.size <= MAX_REPLAY_EVENTS) return events
        val kept = events.takeLast(MAX_REPLAY_EVENTS - 1)
        return listOf("… ${events.size - kept.size} earlier events not stored …") + kept
    }

    @Synchronized
    override fun appendDealReplay(record: DealReplayRecord): List<String> {
        // An archive that can't be read is moved aside, not overwritten, so its replays can still be
        // recovered, and new deals keep saving instead of failing on the same file every time.
        val existing = try {
            readDealArchive()
        } catch (e: java.io.IOException) {
            null
        }
        // Each unreadable archive gets a name of its own, so an earlier one is never replaced. They go
        // in a folder the backup rules exclude, so old hands don't outlive the history in backups. Each
        // name joins the outstanding list before the move and leaves it only once the player has seen
        // it (acknowledgeReplayRecovery), so a crash at any point still lets a later append report it.
        val dir = replayHistoryFile.parentFile
        val untold = readUntoldReplayRecoveries()
        if (existing == null) {
            val asideDir = File(dir, UNREADABLE_REPLAY_DIR).apply { mkdirs() }
            val stamp = System.currentTimeMillis()
            val target = generateSequence(0) { it + 1 }
                .map { n -> File(asideDir, UNREADABLE_REPLAY_ARCHIVE_PREFIX + stamp + (if (n == 0) "" else "-$n") + ".json") }
                .first { !it.exists() }
            val relative = "$UNREADABLE_REPLAY_DIR/${target.name}"
            writeUntoldReplayRecoveries(untold + relative)
            if (!replayHistoryFile.renameTo(target)) {
                writeUntoldReplayRecoveries(untold)
                throw java.io.IOException("The deal replay archive couldn't be read or set aside")
            }
        }
        val updated = (listOf(record) + existing.orEmpty()).take(MAX_REPLAY_RECORDS).toMutableList()
        // Drop the oldest replays until the archive fits what loadDealHistory accepts; never write an
        // archive the reader would reject (that would silently discard the whole history).
        var encoded = encodeDealHistory(updated)
        while (encoded.size > MAX_LARGE_FILE_BYTES && updated.size > 1) {
            updated.removeAt(updated.lastIndex)
            encoded = encodeDealHistory(updated)
        }
        require(encoded.size <= MAX_LARGE_FILE_BYTES) {
            "Deal replay is too large to store"
        }
        writeAtomicallyBytes(replayHistoryFile, encoded)
        return readUntoldReplayRecoveries()
    }

    @Synchronized
    override fun acknowledgeReplayRecovery(paths: Collection<String>) {
        val untold = readUntoldReplayRecoveries()
        if (untold.any { it in paths }) writeUntoldReplayRecoveries(untold.filterNot { it in paths })
    }

    /** Recovery paths the player hasn't seen yet, oldest first, skipping any whose file is gone. */
    private fun readUntoldReplayRecoveries(): List<String> {
        val dir = replayHistoryFile.parentFile
        return runCatching { File(dir, UNREADABLE_REPLAY_PENDING_NOTE).readLines() }.getOrDefault(emptyList())
            .map { it.trim() }.filter { it.isNotEmpty() && File(dir, it).exists() }.distinct()
    }

    private fun writeUntoldReplayRecoveries(paths: List<String>) {
        val note = File(replayHistoryFile.parentFile, UNREADABLE_REPLAY_PENDING_NOTE)
        if (paths.isEmpty()) note.delete() else writeAtomicallyBytes(note, paths.joinToString("\n").toByteArray())
    }

    private fun encodeDealHistory(records: List<DealReplayRecord>): ByteArray {
        val arr = JSONArray()
        for (r in records) {
            arr.put(JSONObject().apply {
                put("dealId", r.dealId)
                put("matchId", r.matchId)
                put("familyId", r.familyId)
                put("presetId", r.presetId)
                put("isRealTimeSummaryOnly", r.isRealTimeSummaryOnly)
                put("events", JSONArray(boundedReplayEvents(r.events)))
                put("shownHandsByPeer", JSONObject().apply {
                    for ((k, v) in r.shownHandsByPeer) put(k, JSONArray(v))
                })
                put("redactedFoldedPeers", JSONArray(r.redactedFoldedPeers.sorted()))
                put("scoreDeltas", JSONObject(r.scoreDeltasByPeer))
                put("completedAtEpochMs", r.completedAtEpochMs)
                put("auditDeckCommitmentHash", r.auditDeckCommitmentHash ?: "")
                put("deckSystemId", r.deckSystemId ?: "")
            })
        }
        return arr.toString().toByteArray(Charsets.UTF_8)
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
                screenPrivacyEnabled = o.optBoolean("screenPrivacyEnabled", false),
                showDescriptions = o.optBoolean("showDescriptions", false)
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
            put("showDescriptions", prefs.showDescriptions)
        }
        writeAtomically(prefsFile, o.toString())
    }

    override fun loadNetworkSettings(): NetworkSettings {
        // A missing or damaged network.json still reads the TURN record from encrypted storage, which
        // can commit before network.json on a first save; only the fields kept in network.json default.
        val raw = readBoundedText(networkFile, MAX_SMALL_FILE_BYTES)
        return runCatching {
            val obj = raw?.let { runCatching { JSONObject(it) }.getOrNull() } ?: JSONObject()
            val stuns = obj.optJSONArray("stunUrls")?.let { arr ->
                (0 until minOf(arr.length(), 16)).map { arr.getString(it) }
            } ?: NetworkSettings().stunUrls
            val legacyTurnCred = obj.optString("turnCredential", "")
            val secretsRes = loadSecretsResult()
            turnCredentialUnknown = secretsRes is SecretsLoadResult.Failed
            val secretsJson = (secretsRes as? SecretsLoadResult.Loaded)?.json
            val secretTurnCred = secretsJson?.optString("turnCredential", "") ?: ""
            val resolvedTurnCred = secretTurnCred.ifBlank { legacyTurnCred }
            // The encrypted store keeps the TURN URL and username together with their credential as one
            // record, so an interrupted save can never pair one server's credential with another's endpoint.
            val bindsTurnConfig = secretsJson != null && secretsJson.has("turnUrl")
            val loaded = NetworkSettings(
                signalingServerUrl = obj.optString("signalingServerUrl", NetworkSettings().signalingServerUrl),
                stunUrls = stuns,
                turnUrl = if (bindsTurnConfig) secretsJson.optString("turnUrl", "") else obj.optString("turnUrl", ""),
                turnUsername = if (bindsTurnConfig) secretsJson.optString("turnUsername", "") else obj.optString("turnUsername", ""),
                turnCredential = resolvedTurnCred,
                autoScanWifiAndBluetooth = obj.optBoolean("autoScanWifiAndBluetooth", false),
                autoRefreshOnlineRooms = obj.optBoolean("autoRefreshOnlineRooms", false)
            )
            // Migrate legacy plaintext TURN credential out of backup-eligible network.json
            // only when encrypted secrets store is healthy; on failure keep legacy copy for retry.
            if (legacyTurnCred.isNotBlank() && secretsRes !is SecretsLoadResult.Failed) {
                runCatching { saveNetworkSettings(loaded) }
            }
            loaded
        }.getOrDefault(NetworkSettings())
    }

    override fun saveNetworkSettings(settings: NetworkSettings) {
        val secretsRes = loadSecretsResult()
        if (secretsRes is SecretsLoadResult.Failed) {
            throw IllegalStateException("Refusing to overwrite unreadable encrypted secrets: ${secretsRes.reason}", secretsRes.cause)
        }
        val secrets = (secretsRes as? SecretsLoadResult.Loaded)?.json ?: JSONObject()
        val storedCredential = secrets.optString("turnCredential", "")
        val sameTurnConfig = !secrets.has("turnUrl") || (
            secrets.optString("turnUrl", "") == settings.turnUrl &&
                secrets.optString("turnUsername", "") == settings.turnUsername
            )
        // A blank credential that only reflects an earlier failed read must not erase the stored one.
        val keepStoredCredential = settings.turnCredential.isBlank() && turnCredentialUnknown &&
            storedCredential.isNotBlank() && sameTurnConfig
        when {
            settings.turnCredential.isNotBlank() -> secrets.put("turnCredential", settings.turnCredential)
            keepStoredCredential -> Unit
            else -> secrets.remove("turnCredential")
        }
        secrets.put("turnUrl", settings.turnUrl)
        secrets.put("turnUsername", settings.turnUsername)
        val obj = JSONObject().apply {
            put("signalingServerUrl", settings.signalingServerUrl)
            put("stunUrls", JSONArray(settings.stunUrls.take(16)))
            put("turnUrl", settings.turnUrl)
            put("turnUsername", settings.turnUsername)
            put("autoScanWifiAndBluetooth", settings.autoScanWifiAndBluetooth)
            put("autoRefreshOnlineRooms", settings.autoRefreshOnlineRooms)
        }
        val networkText = obj.toString()
        // Refuse settings the next launch couldn't read, before either file changes.
        require(networkText.toByteArray(Charsets.UTF_8).size <= MAX_SMALL_FILE_BYTES) {
            "These network settings are too large to save; the previous settings were kept"
        }
        // Commit encrypted secrets (credential + its TURN URL/username in one record) BEFORE stripping any
        // legacy turnCredential from network.json. saveSecretsJson refuses an oversized record itself.
        saveSecretsJson(secrets)
        if (settings.turnCredential.isNotBlank()) turnCredentialUnknown = false
        writeAtomically(networkFile, networkText)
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

    /**
     * Writes [bytes] to a synced temporary file and atomically renames it over [target]. If any step fails
     * the previous [target] is left untouched and an [java.io.IOException] is thrown; the target is never
     * truncated or written in place.
     */
    private fun writeAtomicallyBytes(target: File, bytes: ByteArray, ownerOnly: Boolean = false) {
        val tmp = File(target.parentFile, "${target.name}.tmp")
        try {
            if (ownerOnly) {
                runCatching {
                    if (tmp.exists()) tmp.delete()
                    tmp.createNewFile()
                }
                restrictToOwner(tmp, isDir = false)
            }
            java.io.FileOutputStream(tmp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (ownerOnly) {
                restrictToOwner(tmp, isDir = false)
            }
            try {
                java.nio.file.Files.move(
                    tmp.toPath(),
                    target.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                java.nio.file.Files.move(tmp.toPath(), target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (e: Exception) {
            runCatching { tmp.delete() }
            throw java.io.IOException("Could not save ${target.name}; the previous copy was kept", e)
        }
        if (ownerOnly) {
            restrictToOwner(target, isDir = false)
        }
    }
}

/**
 * The identity was committed to encrypted storage, but the public profile file (name and color)
 * couldn't be written. The caller should keep using the new profile; the next load repairs the file.
 */
class ProfileMetadataWriteException(cause: Throwable) :
    java.io.IOException("Saved your identity, but couldn't update the profile file", cause)
