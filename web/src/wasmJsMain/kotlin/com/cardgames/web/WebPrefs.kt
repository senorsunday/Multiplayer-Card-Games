package com.cardgames.web

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.model.PlayerProfile
import com.cardgames.web.net.RelayLink

/** Everything the browser keeps between visits lives in localStorage under these keys. */
object WebPrefs {
    private const val PROFILE = "mcg.profile.v1"
    private const val FAVORITES = "mcg.favorites.v1"
    private const val RECENTS = "mcg.recents.v1"
    private const val RELAY_URL = "mcg.relayUrl.v1"
    private const val AI_PACE = "mcg.aiPace.v1"
    private const val SOUND = "mcg.sound.v1"

    fun loadOrCreateProfile(): PlayerProfile {
        Browser.storageGet(PROFILE)?.split('|')?.takeIf { it.size == 4 }?.let { (name, color, pub, priv) ->
            val c = color.toLongOrNull()
            if (c != null && pub.length == 64 && priv.length == 64) return PlayerProfile(name, c, pub, priv)
        }
        val created = Ed25519.createProfile("Player")
        saveProfile(created)
        return created
    }

    fun saveProfile(p: PlayerProfile) {
        val safeName = p.displayName.replace('|', ' ').take(24)
        Browser.storageSet(PROFILE, "$safeName|${p.avatarColorHex}|${p.publicKeyHex}|${p.privateKeyHex}")
    }

    fun favorites(): Set<String> = Browser.storageGet(FAVORITES)?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet()
    fun saveFavorites(ids: Set<String>) = Browser.storageSet(FAVORITES, ids.joinToString(","))

    fun recents(): List<String> = Browser.storageGet(RECENTS)?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
    fun pushRecent(id: String) = Browser.storageSet(RECENTS, (listOf(id) + recents().filter { it != id }).take(12).joinToString(","))

    var relayUrl: String
        get() = Browser.storageGet(RELAY_URL)?.takeIf { it.isNotBlank() } ?: RelayLink.DEFAULT_URL
        set(v) = if (v.isBlank()) Browser.storageRemove(RELAY_URL) else Browser.storageSet(RELAY_URL, v.trim())

    var aiPaceMs: Long
        get() = Browser.storageGet(AI_PACE)?.toLongOrNull()?.coerceIn(0L, 3000L) ?: 380L
        set(v) = Browser.storageSet(AI_PACE, v.toString())

    var soundEnabled: Boolean
        get() = Browser.storageGet(SOUND) != "0"
        set(v) = Browser.storageSet(SOUND, if (v) "1" else "0")
}
