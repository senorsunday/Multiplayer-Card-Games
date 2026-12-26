package com.cardgames.web

import com.cardgames.core.protocol.PausedMatchProtobufCodec
import com.cardgames.core.storage.PausedMatchSnapshot
import kotlin.io.encoding.Base64

/**
 * Unfinished Matches whose Hub is this browser, kept in localStorage in the format the Android app saves
 * them in. Each has a key of its own, so two tabs with a game each don't overwrite one another.
 */
object SavedMatches {
    private const val PREFIX = "mcg.match.v1."
    /** As many as the Android app keeps. */
    private const val MAX_SAVED = 20

    /** The saved Matches, latest first. One that can't be read is left out. */
    fun all(): List<PausedMatchSnapshot> = keys().mapNotNull(::read).sortedByDescending { it.savedAtEpochMs }

    /** The Match as last saved, by whichever tab played it. */
    fun find(matchId: String): PausedMatchSnapshot? = read(PREFIX + matchId)

    /** False when this browser refuses to store it. When there are too many, the oldest makes room. */
    fun save(match: PausedMatchSnapshot): Boolean {
        val key = PREFIX + match.matchId
        val text = runCatching { Base64.encode(PausedMatchProtobufCodec.encodeList(listOf(match))) }.getOrNull()
        if (text == null || !Browser.storageTrySet(key, text)) {
            // An older copy would offer to go back to moves already played.
            Browser.storageRemove(key)
            return false
        }
        if (keys().size > MAX_SAVED) all().drop(MAX_SAVED).forEach { remove(it.matchId) }
        return true
    }

    fun remove(matchId: String) = Browser.storageRemove(PREFIX + matchId)

    private fun keys(): List<String> = Browser.storageKeys().filter { it.startsWith(PREFIX) }

    private fun read(key: String): PausedMatchSnapshot? = runCatching {
        PausedMatchProtobufCodec.decodeList(Base64.decode(Browser.storageGet(key).orEmpty())).singleOrNull()
    }.getOrNull()
}
