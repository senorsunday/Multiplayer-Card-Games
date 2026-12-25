package com.cardgames.core

import com.cardgames.core.catalog.CatalogLocalizationRegistry
import com.cardgames.core.catalog.CodedText
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.TextCodes
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import com.cardgames.core.platform.CRC32
import com.cardgames.core.protocol.SeatViewCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

class TextCodesTest {
    private val registry = DefaultFamilyRegistry.create()

    private fun hubFor(presetId: String, seed: Int): TableMatchController {
        val preset = registry.getPreset(presetId)!!
        val n = (preset.recommendedPlayers.firstOrNull() ?: preset.minPlayers).coerceAtLeast(2).coerceAtMost(preset.maxPlayers)
        val seats = (0 until n).map { Seat(it, "p$it", "Player$it", isAi = it > 1) }
        return TableMatchController("m-$presetId", preset, preset.defaultRuleset, PlayMode.LAN_TCP_P2P, seats, Random(seed))
    }

    private fun TableUiSnapshot.texts(): List<String> = buildList {
        add(statusBanner); add(playActionLabel); cardPlayDisabledHint?.let(::add)
        actionButtons.forEach { add(it.label) }
        addAll(recentLog)
        latestPopup?.let { add(it.title); add(it.detail) }
        visibleSeatCards.forEach { add(it.displayName); it.statusNote?.let(::add) }
        lastCompletedTrickCards.forEach { add(it.first) }
        lastCompletedTrickLabel?.let(::add)
        partnershipScores.forEach { add(it.first) }
        matchWinnerHeadline?.let(::add)
        lastDealSummary?.let { s ->
            add(s.headline); add(s.unitLabel); s.boardLabel?.let(::add); s.extraCardsLabel?.let(::add)
            s.rows.forEach { add(it.displayName); it.handDescription?.let(::add) }
        }
    }

    private fun messagesIn(parts: List<*>): List<CodedText.Part.Message> = parts.flatMap { part ->
        when (part) {
            is CodedText.Part.Message -> listOf(part) + messagesIn(part.args.filterIsInstance<List<*>>().flatten())
            else -> emptyList()
        }
    }

    @Test
    fun everyTableMessageHasANumber() {
        val missing = listOf("banners", "actions", "hints", "logs", "events", "suits", "games").mapNotNull { section ->
            GameplayLocalization.loadedSections("en").getValue(section).keys
                .filter { TextCodes.codeOf(section, it) == null }
                .takeIf { it.isNotEmpty() }?.let { "$section: ${it.joinToString(" ")}" }
        }
        assertTrue("Add these lines at the END of the list in TextCodes.kt:\n${missing.joinToString("\n")}", missing.isEmpty())
        val all = (0 until TextCodes.size).map { TextCodes.messageOf(it)!! }
        assertEquals("a message is listed twice", all.size, all.toSet().size)
    }

    @Test
    fun numbersNeverChange() {
        // Devices with different versions rely on them. If this fails, a line was changed or put in the middle:
        // undo that and add new messages at the end instead. Never update these two numbers.
        val first = (0 until FIRST_COUNT).joinToString(" ") { TextCodes.messageOf(it)!!.let { (s, k) -> "$s.$k" } }
        val crc = CRC32().apply { update(first.encodeToByteArray()) }.value
        assertEquals(FIRST_CRC, crc)
    }

    @Test
    fun aGuestReadsTheTableInTheirOwnLanguage() {
        val longForm = ConcurrentHashMap.newKeySet<String>()
        registry.allPresets().parallelStream().forEach { preset ->
            for (seed in 1..2) {
                val hub = hubFor(preset.id, seed)
                var moves = 0
                fun check() {
                    for (seat in listOf(1, SeatViews.SPECTATOR)) {
                        val view = SeatViews.forSeat(hub, seat).view
                        SeatViewCodec.decodeCoded(view).texts().flatMap { messagesIn(CodedText.parse(it)) }
                            .filter { TextCodes.codeOf(it.section, it.key) == null }.forEach { longForm += "${it.section}.${it.key}" }
                        if (seat == 1) for (lang in listOf("en", "es", "ar")) {
                            val expected = hub.snapshot(defaultViewerSeat = 1, localeTag = lang, forceViewerSeat = true)
                            assertEquals("${preset.id} move $moves in $lang", expected.texts(), SeatViewCodec.decode(view, lang).texts())
                        }
                    }
                }
                check()
                while (!hub.isDealComplete() && moves < 200) {
                    val before = hub.currentActionCount()
                    if (!hub.stepAiTurnIfNeeded()) hub.autoPlayForTimeout(hub.snapshot().activeSeatIndex)
                    if (hub.currentActionCount() == before) break
                    if (++moves % 10 == 0) check()
                }
                check()
            }
        }
        assertEquals("messages sent by name because they have no number", emptySet<String>(), longForm.toSet())
    }

    @Test
    fun theHubsLanguageChangesNothingAGuestGets() {
        val hub = hubFor("hearts", 3)
        repeat(12) { if (!hub.stepAiTurnIfNeeded()) hub.autoPlayForTimeout(hub.snapshot().activeSeatIndex) }
        val fromEnglish = SeatViews.forSeat(hub, 1)
        hub.localeTag = "de"
        assertEquals(fromEnglish, SeatViews.forSeat(hub, 1))

        val guest = SeatViews.guestTable(null, fromEnglish, PlayMode.LAN_TCP_P2P)
        val spanish = guest.snapshot(localeTag = "es")
        val japanese = guest.snapshot(localeTag = "ja")
        assertNotEquals(spanish.recentLog, japanese.recentLog)
        assertNotEquals(spanish.statusBanner, japanese.statusBanner)
        assertTrue(guest.showsSeatView(SeatViewCodec.decodeCoded(fromEnglish.view), fromEnglish.position))
    }

    @Test
    fun aNameCannotPassForACode() {
        val name = "Eve${CodedText.seat(0)}"
        assertEquals(name, CodedText.render(CodedText.seat(1), "en") { if (it == 1) name else "Alice" })
        assertFalse(CodedText.isCoded(CodedText.clean(name)))
        // A damaged code is read as far as it goes.
        for (cut in CodedText.message("logs", "playedCardFormat", arrayOf(CodedText.seat(1), "Q♠")).let { s -> s.indices.map { s.take(it) } }) {
            CodedText.render(cut, "en") { "Bob" }
        }
    }

    @Test
    fun aMessageFromANewerVersionLeavesTheRestReadable() {
        val text = "Deal • ${CodedText.message("logs", "fromTheFuture", arrayOf(3))}"
        assertEquals("Deal • …", CodedText.render(text, "en") { "Bob" })
    }

    @Test
    fun theTableShowsNoMessageKeysInAnyLanguage() {
        for (locale in CatalogLocalizationRegistry.supportedLocales) {
            assertNotEquals("useButtons", GameplayLocalization.hint("useButtons", locale.code))
        }
    }

    private companion object {
        const val FIRST_COUNT = 1948
        const val FIRST_CRC = 2769495509L
    }
}
