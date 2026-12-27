package com.cardgames.core

import com.cardgames.core.engine.TableCalloutCatalog
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.PlayMode
import com.cardgames.core.protocol.ProtoWriter
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.protocol.TableMessageProtobufCodec
import com.cardgames.core.table.QuickCallout
import com.cardgames.core.table.TableCallouts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quick callouts between devices: a fixed list of phrases, sent as numbers, and not too many at once. */
class TableCalloutsTest {
    @Test
    fun everyCalloutArrivesAsItWasSent() {
        for (callout in QuickCallout.entries) for (seat in listOf(0, 5)) {
            val message = TableMessage.Callout("m-1", seat, callout)
            assertEquals(message, TableMessageProtobufCodec.decode(TableMessageProtobufCodec.encode(message)))
        }
    }

    /** Other versions of the app know callouts by these numbers. */
    @Test
    fun numbersStayTheSame() = assertEquals(
        "1 Nice Play!, 2 Thinking..., 3 Nice Hand!, 4 Good Game!, 5 Koi-Koi!, 6 Go!, 7 Stop!, 8 Gin!, 9 Truco!, " +
            "10 Envido!, 11 Scopa!, 12 Last Card!, 13 I Doubt It!, 14 Yaniv!",
        QuickCallout.entries.joinToString { "${it.number} ${it.label}" }
    )

    /** What this app tells Google Play: Players can't write to each other, whatever another device sends. */
    @Test
    fun textAndUnknownNumbersAreRefused() {
        fun envelope(write: ProtoWriter.() -> Unit) = ProtoWriter().apply { writeMessage(30, write) }.toByteArray()
        fun read(bytes: ByteArray) = runCatching { TableMessageProtobufCodec.decode(bytes) }.getOrNull()
        assertNull(read(envelope { writeString(1, "m-1"); writeInt32(3, 999) }))
        assertNull(read(envelope { writeString(1, "m-1"); writeString(3, "hello there") }))
        assertEquals(
            TableMessage.Callout("m-1", 0, QuickCallout.GIN),
            read(envelope { writeString(1, "m-1"); writeInt32(3, 8); writeString(4, "hello there") })
        )
    }

    @Test
    fun everyGameOffersCalloutsAtATableWithOtherPeople() {
        for (preset in DefaultFamilyRegistry.create().allPresets()) {
            val offered = TableCalloutCatalog.calloutsFor(preset, PlayMode.WEBRTC_P2P)
            assertTrue(preset.id, QuickCallout.NICE_PLAY in offered && offered.distinct() == offered)
        }
    }

    @Test
    fun repeatedTapsAreLeftOutForEachSeatAlone() {
        val first = TableCallouts().plus("m", 0, QuickCallout.NICE_PLAY, nowMs = 10_000)!!
        assertNull(first.plus("m", 0, QuickCallout.GOOD_GAME, nowMs = 10_000 + TableCallouts.OWN_GAP_MS - 1))
        assertNotNull(first.plus("m", 1, QuickCallout.NICE_PLAY, nowMs = 10_001))
        assertNotNull(first.plus("m", 0, QuickCallout.GOOD_GAME, nowMs = 10_000 + TableCallouts.OWN_GAP_MS))
        // A clock that was set back doesn't silence anyone.
        assertNotNull(first.plus("m", 0, QuickCallout.GOOD_GAME, nowMs = 5_000))
        // Nor does what a Player said at another table.
        assertNotNull(first.plus("m2", 0, QuickCallout.GOOD_GAME, nowMs = 10_001))
    }

    @Test
    fun theLatestOfEachSeatIsShownAndNoMoreThanThree() {
        var callouts = TableCallouts()
        fun say(seat: Int, callout: QuickCallout, at: Long) { callouts = callouts.plus("m", seat, callout, at, gapMs = 0)!! }
        fun shown(match: String = "m") = callouts.at(match).map { it.seatIndex to it.callout }
        say(0, QuickCallout.THINKING, 100)
        say(1, QuickCallout.NICE_PLAY, 100)
        say(0, QuickCallout.GOOD_GAME, 100)
        assertEquals(listOf(1 to QuickCallout.NICE_PLAY, 0 to QuickCallout.GOOD_GAME), shown())
        say(2, QuickCallout.GOOD_GAME, 100)
        say(3, QuickCallout.GOOD_GAME, 50)
        assertEquals(listOf(0, 2, 3), shown().map { it.first })
        // Even in the same moment, a later one has a higher id: the screens go by that.
        val ids = callouts.at("m").map { it.id }
        assertEquals(ids.sorted().distinct(), ids)
        assertTrue("Another table's callouts aren't shown", shown("other").isEmpty())
    }
}
