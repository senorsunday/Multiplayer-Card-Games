package com.cardgames.web

import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme
import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.games.AiSkill
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.model.Ruleset
import com.cardgames.core.model.RulesetCodec
import com.cardgames.web.net.RelayLink

/** Everything the browser keeps between visits lives in localStorage under these keys. */
object WebPrefs {
    private const val PROFILE = "mcg.profile.v1"
    private const val FAVORITES = "mcg.favorites.v1"
    private const val RECENTS = "mcg.recents.v1"
    private const val RELAY_URL = "mcg.relayUrl.v1"
    private const val AI_PACE = "mcg.aiPace.v1"
    private const val AI_SKILL = "mcg.aiSkill.v1"
    private const val SOUND = "mcg.sound.v1"
    private const val TURN_ALERTS = "mcg.turnAlerts.v1"
    private const val BUILT_GAMES = "mcg.builtGames.v1"
    private const val DISPLAY = "mcg.display.v1"
    /** index.html and download/index.html read this one too, for their own texts. */
    private const val LANGUAGE = "mcg.language.v1"

    /**
     * False when this browser wouldn't store the identity: it lasts only until the page reloads, so a
     * Seat it joined can't be reclaimed after a reload.
     */
    var profileStored: Boolean = true
        private set

    fun loadOrCreateProfile(): PlayerProfile {
        Browser.storageGet(PROFILE)?.split('|')?.takeIf { it.size == 4 }?.let { (name, color, pub, priv) ->
            val c = color.toLongOrNull()
            if (c != null && pub.length == 64 && priv.length == 64) return PlayerProfile(name, c, pub, priv)
        }
        val created = Ed25519.createProfile("Player")
        saveProfile(created)
        return created
    }

    /** Returns false (and [profileStored] turns false) when the browser refuses to store it. */
    fun saveProfile(p: PlayerProfile): Boolean {
        val safeName = p.displayName.replace('|', ' ').take(24)
        profileStored = Browser.storageTrySet(PROFILE, "$safeName|${p.avatarColorHex}|${p.publicKeyHex}|${p.privateKeyHex}")
        return profileStored
    }

    fun favorites(): Set<String> = Browser.storageGet(FAVORITES)?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    fun saveFavorites(ids: Set<String>) = Browser.storageSet(FAVORITES, ids.joinToString(","))

    fun recents(): List<String> = Browser.storageGet(RECENTS)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
    fun pushRecent(id: String) = Browser.storageSet(RECENTS, (listOf(id) + recents().filter { it != id }).take(12).joinToString(","))

    /** The Player's own games from the Game Builder, as share codes. One that can't be read is left out. */
    fun builtGames(): List<Ruleset> = Browser.storageGet(BUILT_GAMES)?.split('\n').orEmpty()
        .mapNotNull { code -> runCatching { RulesetCodec.fromShareCode(code) }.getOrNull()?.let(GameBuilder::clean) }
    /** False when this browser refuses to store them. */
    fun saveBuiltGames(games: List<Ruleset>): Boolean = Browser.storageTrySet(BUILT_GAMES, games.joinToString("\n") { RulesetCodec.toShareCode(it) })

    val relayUrl: String
        get() = Browser.storageGet(RELAY_URL)?.takeIf { it.isNotBlank() } ?: RelayLink.DEFAULT_URL

    /** Saves the relay address (blank: back to the default). False when the browser refuses. */
    fun saveRelayUrl(v: String): Boolean =
        if (v.isBlank()) Browser.storageTryRemove(RELAY_URL) else Browser.storageTrySet(RELAY_URL, v.trim())

    var aiPaceMs: Long
        get() = Browser.storageGet(AI_PACE)?.toLongOrNull()?.coerceIn(0L, 3000L) ?: 380L
        set(v) = Browser.storageSet(AI_PACE, v.toString())

    /** The skill the player last picked for AI Players; starts where the Android app does. */
    var aiSkill: Int
        get() = Browser.storageGet(AI_SKILL)?.toIntOrNull()?.takeIf { it in AiSkill.LEVELS } ?: 6
        set(v) = Browser.storageSet(AI_SKILL, v.toString())

    /** This tab's choice, kept in memory too, so it holds where the browser blocks storage. */
    private var soundChoice: Boolean? = null

    var soundEnabled: Boolean
        get() = soundChoice ?: (Browser.storageGet(SOUND) != "0")
        set(v) {
            soundChoice = v
            Browser.storageSet(SOUND, if (v) "1" else "0")
        }

    /** Whether the player wants an alert when it's their turn; null until they have said. */
    var turnAlerts: Boolean?
        get() = Browser.storageGet(TURN_ALERTS)?.let { it == "1" }
        set(v) {
            if (v == null) Browser.storageRemove(TURN_ALERTS) else Browser.storageSet(TURN_ALERTS, if (v) "1" else "0")
        }

    var display: WebDisplayPrefs
        get() = WebDisplayPrefs.decode(Browser.storageGet(DISPLAY))
        set(v) = Browser.storageSet(DISPLAY, v.encode())

    /** The language the player chose, or [CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG] to follow the browser's. */
    var languageTag: String
        get() = Browser.storageGet(LANGUAGE)?.takeIf { tag -> CatalogLocalizationRegistry.supportedLocales.any { it.code == tag } }
            ?: CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG
        set(v) = if (v == CatalogLocalizationRegistry.SYSTEM_LOCALE_TAG) Browser.storageRemove(LANGUAGE) else Browser.storageSet(LANGUAGE, v)
}

/**
 * Display and accessibility choices for this browser, matching the Android Settings screen.
 * [highContrast] is null until the user picks, so the browser's `prefers-contrast: more` decides.
 */
data class WebDisplayPrefs(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val highContrast: Boolean? = null,
    val reduceMotion: Boolean = false,
    val textScale: Float = 1f,
    val skin: RegionalSuitSkin = RegionalSuitSkin.FRENCH_CLASSIC,
    val felt: TableFeltTheme = TableFeltTheme.EMERALD_FELT,
    val cardBack: CardBackPattern = CardBackPattern.CLASSIC_LATTICE,
    /** Explanations are written out under every setting instead of waiting behind an info button. */
    val showDescriptions: Boolean = false
) {
    /**
     * "Maximum accessibility": high contrast, reduced motion and written descriptions, all on.
     * Turning it off hands contrast back to the browser's own setting.
     */
    fun withMaxAccessibility(on: Boolean): WebDisplayPrefs =
        copy(highContrast = if (on) true else null, reduceMotion = on, showDescriptions = on)

    fun encode(): String = listOf(
        "theme=${themeMode.name}",
        "contrast=${highContrast?.toString() ?: ""}",
        "motion=$reduceMotion",
        "text=$textScale",
        "skin=${skin.name}",
        "felt=${felt.name}",
        "back=${cardBack.name}",
        "descriptions=$showDescriptions"
    ).joinToString(";")

    companion object {
        val TEXT_SCALES = listOf(1f, 1.15f, 1.3f, 1.5f, 1.75f, 2f)

        fun decode(raw: String?): WebDisplayPrefs {
            if (raw.isNullOrBlank()) return WebDisplayPrefs()
            val map = raw.split(';').mapNotNull { part ->
                part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] }
            }.toMap()
            val d = WebDisplayPrefs()
            return WebDisplayPrefs(
                themeMode = AppThemeMode.entries.firstOrNull { it.name == map["theme"] } ?: d.themeMode,
                highContrast = map["contrast"]?.toBooleanStrictOrNull(),
                reduceMotion = map["motion"]?.toBooleanStrictOrNull() ?: d.reduceMotion,
                textScale = map["text"]?.toFloatOrNull()?.takeIf { it in TEXT_SCALES } ?: d.textScale,
                skin = RegionalSuitSkin.entries.firstOrNull { it.name == map["skin"] } ?: d.skin,
                felt = TableFeltTheme.entries.firstOrNull { it.name == map["felt"] } ?: d.felt,
                cardBack = CardBackPattern.entries.firstOrNull { it.name == map["back"] } ?: d.cardBack,
                showDescriptions = map["descriptions"]?.toBooleanStrictOrNull() ?: d.showDescriptions
            )
        }
    }
}
