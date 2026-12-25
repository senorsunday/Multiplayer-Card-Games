package com.cardgames.core.model

import com.cardgames.core.platform.toSortedLinkedMap
import com.cardgames.core.platform.Base64Url


/**
 * Local device identity backed by a persistent Ed25519 keypair (zero central accounts).
 */
data class PlayerProfile(
    val displayName: String,
    val avatarColorHex: Long,
    val publicKeyHex: String,
    val privateKeyHex: String
)

enum class PlayMode {
    SOLO_AI,
    PASS_AND_PLAY,
    SPLIT_TABLE,
    NEARBY_P2P,
    LAN_TCP_P2P,
    WEBRTC_P2P,
    USB_DIRECT_P2P,
    LOCAL_WEB_HOST,
    SMS_MMS_RCS,
    ULTRASONIC_AUDIO,
    /** Android's own Bluetooth, without Google Play services. Sent as an ordinal, so new modes go last. */
    BLUETOOTH_P2P;

    /** True for live multi-device transports (Internet Relay, LAN, Nearby, Bluetooth, USB Cable, Local Web Host). */
    val isLiveNetworked: Boolean
        get() = this == WEBRTC_P2P ||
            this == LAN_TCP_P2P ||
            this == NEARBY_P2P ||
            this == USB_DIRECT_P2P ||
            this == BLUETOOTH_P2P ||
            this == LOCAL_WEB_HOST

    /** True for asynchronous turn-by-turn exchange modes (SMS/MMS/RCS/QR/NFC or Ultrasonic/Phone Audio). */
    val isAsyncTurnExchange: Boolean
        get() = this == SMS_MMS_RCS || this == ULTRASONIC_AUDIO

    /** True for any multi-device multiplayer mode (live or turn-by-turn). */
    val isMultiDevice: Boolean
        get() = isLiveNetworked || isAsyncTurnExchange

    companion object {
        /** Parses a persisted [PlayMode] name, mapping the legacy `UHF_RADIO` name to [ULTRASONIC_AUDIO]. */
        fun fromSerializedName(name: String, default: PlayMode = SOLO_AI): PlayMode =
            when (name) {
                "UHF_RADIO" -> ULTRASONIC_AUDIO
                else -> runCatching { valueOf(name) }.getOrDefault(default)
            }
    }
}

enum class PlayTempo {
    TURN_BASED,
    SIMULTANEOUS,
    REAL_TIME_REFLEX
}

enum class MatchMode {
    STRUCTURED,
    DROP_IN
}

enum class RegionalSuitSkin {
    FRENCH_CLASSIC,
    FOUR_COLOR_TOURNAMENT,
    LATIN_ITALIAN_SPANISH,
    GERMAN_SUITS,
    SWISS_SUITS,
    HANAFUDA_JAPANESE,
    HANAFUDA_HWATU,
    KABUFUDA_JAPANESE,
    TAROT_NOUVEAU,
    COLORBLIND_HIGH_CONTRAST
}

data class LearnerOverlayConfig(
    val showCardPointValues: Boolean = false,
    val showHanafudaMonthAndTier: Boolean = false,
    val showTrumpAndRankBadges: Boolean = false,
    val showHandRankHelper: Boolean = false
)

data class TurnTimerConfig(
    val enabled: Boolean = false,
    val secondsPerTurn: Int = 30,
    val blindEscalationMinutes: Int? = null
)

/**
 * Plain-language Fair-Play Mode.
 * UI surfaces [title] and [plainEnglishExplanation] directly without technical jargon.
 */
enum class FairPlayMode(
    val title: String,
    val shortBadge: String,
    val plainEnglishExplanation: String
) {
    PRIVATE_SHUFFLING(
        title = "Peer-to-Peer Table",
        shortBadge = "Peer Table",
        plainEnglishExplanation = "Direct peer-to-peer table for 2–10 players where devices exchange encrypted moves using a shared deal seed."
    ),
    HOST_DEALT(
        title = "Host-Coordinated (Fast / Large Table)",
        shortBadge = "Host-Dealt",
        plainEnglishExplanation = "Fast-action and big-group tables coordinate through the host's device so plays register immediately."
    )
}

object FairPlayResolver {
    const val PRIVATE_SHUFFLING_MAX_SEATS = 10

    fun resolve(playTempo: PlayTempo, seatCount: Int): FairPlayMode {
        return if (playTempo == PlayTempo.REAL_TIME_REFLEX || seatCount > PRIVATE_SHUFFLING_MAX_SEATS) {
            FairPlayMode.HOST_DEALT
        } else {
            FairPlayMode.PRIVATE_SHUFFLING
        }
    }
}

data class Seat(
    val seatIndex: Int,
    val peerId: String,
    val displayName: String,
    val isAi: Boolean = false,
    val aiDifficultyTier: Int = 5,
    val aiRunnerPeerId: String? = null,
    val partnershipId: String? = null,
    val sittingOut: Boolean = false,
    val playChips: Long = 0L
) {
    init {
        require(aiDifficultyTier in 1..10) { "AI difficulty tier must be 1..10" }
    }
}

data class Spectator(
    val peerId: String,
    val displayName: String
)

data class Partnership(
    val id: String,
    val label: String,
    val seatIndices: Set<Int>
)

data class HouseRuleSpec(
    val key: String,
    val label: String,
    val description: String,
    val defaultValue: String,
    val allowedValues: List<String> = emptyList() // empty means free integer/text value
)

data class QuickRules(
    val objective: String,
    val turnFlow: String,
    val scoringSummary: String
)

/**
 * Authoritative bibliographic or archival reference for a card game's documented history.
 */
data class HistoricalSource(
    val title: String,
    val authorOrOrg: String,
    val year: String? = null,
    val url: String? = null
)

/**
 * Historical background, curated fun facts, and verified citations for a Preset.
 */
data class GameHistoryAndLore(
    val originPeriod: String,
    val originRegion: String,
    val history: String,
    val funFacts: List<String>,
    val sources: List<HistoricalSource>
)

/**
 * Single guided step inside a Preset's interactive tutorial walkthrough.
 */
data class TutorialStep(
    val stepNumber: Int,
    val title: String,
    val headline: String,
    val explanation: String,
    val exampleScenario: String,
    val coachTip: String,
    val practicePrompt: String? = null
)

/**
 * Complete step-by-step tutorial walkthrough for a Preset, including recommended Learner Overlays
 * and common beginner mistakes to watch out for.
 */
data class GameTutorialWalkthrough(
    val presetId: String,
    val estimatedMinutes: Int,
    val difficultyLabel: String,
    val deckAndSetupOverview: String,
    val steps: List<TutorialStep>,
    val commonMistakes: List<String>,
    val recommendedLearnerOverlay: LearnerOverlayConfig
)

/**
 * Reusable, P2P-synced, exportable Ruleset configuration within a Game Family.
 */
data class Ruleset(
    val id: String,
    val familyId: String,
    val presetId: String,
    val displayName: String,
    val deckSystemId: String,
    val deckCopiesOverride: Int? = null,
    val matchMode: MatchMode = MatchMode.STRUCTURED,
    val ruleLockEnabled: Boolean = (matchMode == MatchMode.STRUCTURED),
    val turnTimer: TurnTimerConfig = TurnTimerConfig(),
    val startingPlayChips: Long = 0L,
    val houseRules: Map<String, String> = emptyMap(),
    val customTags: Set<String> = emptySet()
) {
    fun boolRule(key: String, default: Boolean): Boolean =
        houseRules[key]?.lowercase()?.toBooleanStrictOrNull() ?: default

    fun intRule(key: String, default: Int): Int =
        houseRules[key]?.toIntOrNull() ?: default

    fun stringRule(key: String, default: String): String =
        houseRules[key] ?: default

    fun withHouseRule(key: String, value: String): Ruleset =
        copy(houseRules = houseRules + (key to value))
}

/**
 * Canonical deterministic codec for syncing and sharing Rulesets via compact codes or QR.
 */
object RulesetCodec {
    private const val PREFIX = "MCG1:"

    fun encodeCanonical(ruleset: Ruleset): String {
        val sb = StringBuilder()
        sb.append("id=").append(escape(ruleset.id)).append('\n')
        sb.append("familyId=").append(escape(ruleset.familyId)).append('\n')
        sb.append("presetId=").append(escape(ruleset.presetId)).append('\n')
        sb.append("displayName=").append(escape(ruleset.displayName)).append('\n')
        sb.append("deckSystemId=").append(escape(ruleset.deckSystemId)).append('\n')
        sb.append("deckCopiesOverride=").append(ruleset.deckCopiesOverride?.toString() ?: "").append('\n')
        sb.append("matchMode=").append(ruleset.matchMode.name).append('\n')
        sb.append("ruleLockEnabled=").append(ruleset.ruleLockEnabled).append('\n')
        sb.append("timerEnabled=").append(ruleset.turnTimer.enabled).append('\n')
        sb.append("timerSeconds=").append(ruleset.turnTimer.secondsPerTurn).append('\n')
        sb.append("timerEscalation=").append(ruleset.turnTimer.blindEscalationMinutes?.toString() ?: "").append('\n')
        sb.append("startingPlayChips=").append(ruleset.startingPlayChips).append('\n')
        for ((k, v) in ruleset.houseRules.toSortedLinkedMap()) {
            sb.append("hr.").append(escape(k)).append('=').append(escape(v)).append('\n')
        }
        for (tag in ruleset.customTags.sorted()) {
            sb.append("tag=").append(escape(tag)).append('\n')
        }
        return sb.toString()
    }

    /** Limit on the decoded canonical payload. */
    private const val MAX_CANONICAL_CHARS = 16 * 1024
    /** Limit on the Base64 share code: room for the canonical limit after 4/3 Base64 expansion plus the prefix. */
    private const val MAX_SHARE_CODE_CHARS = (MAX_CANONICAL_CHARS * 4 + 2) / 3 + 64
    private const val MAX_CANONICAL_LINES = 256
    private const val MAX_HOUSE_RULES = 128
    private const val MAX_HOUSE_RULE_VALUE_CHARS = 256
    private const val MAX_CUSTOM_TAGS = 32

    fun decodeCanonical(raw: String): Ruleset {
        require(raw.length <= MAX_CANONICAL_CHARS) { "Ruleset payload exceeds max allowed size" }
        val fields = mutableMapOf<String, String>()
        val houseRules = linkedMapOf<String, String>()
        val tags = linkedSetOf<String>()
        var lineCount = 0
        for (line in raw.lineSequence()) {
            if (line.isBlank()) continue
            require(++lineCount <= MAX_CANONICAL_LINES) { "Ruleset exceeds max allowed lines" }
            val idx = line.indexOf('=')
            require(idx > 0) { "Malformed Ruleset line: $line" }
            val key = line.substring(0, idx)
            val value = unescape(line.substring(idx + 1))
            when {
                key.startsWith("hr.") -> {
                    require(houseRules.size < MAX_HOUSE_RULES) { "Too many house rules in share code" }
                    // 256 keeps long list-valued rules (e.g. all 17 customSuits IDs, 136 chars) intact.
                    houseRules[unescape(key.removePrefix("hr.")).take(64)] = value.take(MAX_HOUSE_RULE_VALUE_CHARS)
                }
                key == "tag" -> if (value.isNotEmpty() && tags.size < MAX_CUSTOM_TAGS) {
                    tags += value.filter { !it.isISOControl() }.take(48)
                }
                else -> fields[key] = value
            }
        }
        val matchMode = MatchMode.valueOf(fields.getValue("matchMode"))
        val deckCopies = fields["deckCopiesOverride"]?.takeIf { it.isNotEmpty() }?.toInt()?.also {
            require(it in 1..16) { "deckCopiesOverride out of safe range (1..16): $it" }
        }
        houseRules["deckCopies"]?.takeIf { it.isNotEmpty() }?.let { rawCopies ->
            val parsedCopies = rawCopies.toIntOrNull()
            require(parsedCopies != null && parsedCopies in 1..16) {
                "hr.deckCopies out of safe range (1..16): $rawCopies"
            }
        }
        val secondsPerTurn = (fields["timerSeconds"]?.toInt() ?: 30).coerceIn(5, 3600)
        val blindEscalation = fields["timerEscalation"]?.takeIf { it.isNotEmpty() }?.toInt()?.coerceIn(1, 240)
        val startingChips = (fields["startingPlayChips"]?.toLong() ?: 0L).coerceIn(0L, 10_000_000L)
        return Ruleset(
            id = fields.getValue("id").take(64),
            familyId = fields.getValue("familyId").take(64),
            presetId = fields.getValue("presetId").take(64),
            displayName = fields.getValue("displayName").filter { !it.isISOControl() }.take(80),
            deckSystemId = fields.getValue("deckSystemId").take(64),
            deckCopiesOverride = deckCopies,
            matchMode = matchMode,
            ruleLockEnabled = fields["ruleLockEnabled"]?.toBooleanStrict() ?: (matchMode == MatchMode.STRUCTURED),
            turnTimer = TurnTimerConfig(
                enabled = fields["timerEnabled"]?.toBooleanStrict() ?: false,
                secondsPerTurn = secondsPerTurn,
                blindEscalationMinutes = blindEscalation
            ),
            startingPlayChips = startingChips,
            houseRules = houseRules,
            customTags = tags
        )
    }

    fun toShareCode(ruleset: Ruleset): String {
        val bytes = encodeCanonical(ruleset).encodeToByteArray()
        return PREFIX + Base64Url.encode(bytes)
    }

    fun fromShareCode(code: String): Ruleset {
        val trimmed = code.trim()
        require(trimmed.length <= MAX_SHARE_CODE_CHARS) { "Ruleset share code exceeds max allowed size" }
        require(trimmed.startsWith(PREFIX)) { "Unsupported Ruleset share code prefix" }
        val raw = Base64Url.decode(trimmed.removePrefix(PREFIX)).decodeToString()
        return decodeCanonical(raw)
    }

    private fun escape(s: String): String =
        s.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("=", "\\e")

    private fun unescape(s: String): String {
        val out = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\\' && i + 1 < s.length) {
                when (s[i + 1]) {
                    'n' -> out.append('\n')
                    'r' -> out.append('\r')
                    'e' -> out.append('=')
                    '\\' -> out.append('\\')
                    else -> out.append(s[i + 1])
                }
                i += 2
            } else {
                out.append(s[i])
                i++
            }
        }
        return out.toString()
    }
}
