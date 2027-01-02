package com.cardgames.app

import com.cardgames.app.ui.TurnPicture
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.SeatViews
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picture that goes to an opponent together with a turn code. */
class TurnPictureTest {
    private fun table(presetId: String): TableMatchController {
        val preset = DefaultFamilyRegistry.create().getPreset(presetId)!!
        return TableMatchController(
            "picture", preset, preset.defaultRuleset, PlayMode.SMS_MMS_RCS,
            listOf(Seat(0, "a", "Ann"), Seat(1, "b", "Bob")), explicitInitialSeed = 7
        )
    }

    @Test
    fun itTellsNothingAboutTheSendersHand() {
        for (presetId in listOf("yaniv", "gin-rummy", "oklahoma-gin")) {
            val table = table(presetId)
            val private = (0..1).map { seat -> table.snapshot(defaultViewerSeat = seat, forceViewerSeat = true).statusBanner }
            assertFalse("$presetId: each Player reads about their own hand", private[0] == private[1])
            val picture = TurnPicture.of(table, "en")
            assertFalse("$presetId: ${picture.status}", picture.status in private)
            assertTrue(picture.status, picture.status.isNotBlank())
        }
    }

    @Test
    fun aGuestsPictureLeavesOutWhatOnlyTheirViewShows() {
        val guest = SeatViews.guestTable(null, SeatViews.forSeat(table("yaniv"), 1), PlayMode.SMS_MMS_RCS)
        val picture = TurnPicture.of(guest, "en")
        assertEquals("", picture.status)
        assertTrue(picture.cards.isEmpty())
        assertEquals("Ann: 0  •  Bob: 0", picture.scores)
    }

    @Test
    fun theGameIsNamedInTheSendersLanguage() {
        val title = TurnPicture.of(table("war-battle"), "de").title
        assertTrue(title, title.startsWith("Krieg"))
    }

    @Test
    fun anEndedDealSaysHowItEnded() {
        val table = table("war-battle")
        while (!table.isDealComplete() && (0..1).any { table.autoPlayForTimeout(it) }) Unit
        val picture = TurnPicture.of(table, "en")
        assertEquals(table.snapshot(isSpectator = true).lastDealSummary!!.headline, picture.status)
    }

    @Test
    fun aGuestsPictureOfAnEndedDealSaysHowItEndedToo() {
        val table = table("gin-rummy")
        while (!table.isDealComplete() && (0..1).any { table.autoPlayForTimeout(it) }) Unit
        val guest = SeatViews.guestTable(null, SeatViews.forSeat(table, 1), PlayMode.SMS_MMS_RCS)
        assertEquals(TurnPicture.of(table, "en").status, TurnPicture.of(guest, "en").status)
        assertTrue(TurnPicture.of(guest, "en").status.isNotBlank())
    }
}
