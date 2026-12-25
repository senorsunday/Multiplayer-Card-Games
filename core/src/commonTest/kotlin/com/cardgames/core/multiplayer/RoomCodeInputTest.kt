package com.cardgames.core.multiplayer

import com.cardgames.core.model.InviteLinkCodec
import com.cardgames.core.model.InviteLinkPayload
import kotlin.test.Test
import kotlin.test.assertEquals

class RoomCodeInputTest {
    private fun codeFrom(typed: String) = InviteLinkCodec.roomCodeFromInput(typed)

    @Test
    fun typedCodesAreTidied() {
        assertEquals("ABC123", codeFrom("abc123"))
        assertEquals("ABC123", codeFrom(" abc-123\n"))
        assertEquals("ABCDEFGH", codeFrom("abcdefghijk"))
        assertEquals("", codeFrom(""))
    }

    @Test
    fun pastedInviteLinksGiveTheirCode() {
        assertEquals("ABC123", codeFrom("https://example.org/cards/#join=ABC123"))
        assertEquals("ABC123", codeFrom("Join my table: https://example.org/cards/#party=abc123 see you there"))
        assertEquals("ABC123", codeFrom("https://example.org/cards/#tv=ABC123"))
        assertEquals("ABC123", codeFrom("https://example.org/cards/join/#ABC123"))
        assertEquals("ABC123", codeFrom("https://example.org/cards/join/?c=ABC123"))
    }

    @Test
    fun pastedAppInvitesGiveTheirCode() {
        val invite = InviteLinkPayload(roomCode = "A7K9P2", presetId = "spades")
        assertEquals("A7K9P2", codeFrom(InviteLinkCodec.encode(invite)))
        assertEquals("A7K9P2", codeFrom(InviteLinkCodec.encodeCompact(invite)))
    }
}
