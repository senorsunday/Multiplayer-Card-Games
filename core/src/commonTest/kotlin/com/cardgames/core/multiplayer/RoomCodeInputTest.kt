package com.cardgames.core.multiplayer

import com.cardgames.core.model.InviteLinkCodec
import com.cardgames.core.model.InviteLinkPayload
import com.cardgames.core.model.JoinInviteCodec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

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
        assertEquals("A7K9P2", codeFrom(androidInvite(JoinInviteCodec.JoinChannel.INTERNET_WEBRTC)))
        assertEquals("", codeFrom(androidInvite(JoinInviteCodec.JoinChannel.LOCAL_LAN)))
    }

    /** What the Android app's Share invite button puts after its label. */
    private fun androidInvite(channel: JoinInviteCodec.JoinChannel) = JoinInviteCodec.buildDeepLink(
        JoinInviteCodec.encode(JoinInviteCodec.JoinInvite(channel = channel, hostName = "Ann", roomCode = "A7K9P2", presetId = "spades"))
    )

    @Test
    fun eitherAppsInviteNamesItsRoom() {
        val web = InviteLinkCodec.webJoinLink("https://example.org/cards/", "a7k9p2")
        assertEquals("https://example.org/cards/#join=A7K9P2", web)
        assertEquals("A7K9P2", InviteLinkCodec.roomCodeFromInvite(web))
        assertEquals("A7K9P2", InviteLinkCodec.roomCodeFromWebLink("Spades\n$web\nAndroid app: mcg://join"))
        val android = androidInvite(JoinInviteCodec.JoinChannel.INTERNET_WEBRTC)
        assertEquals("A7K9P2", InviteLinkCodec.roomCodeFromInvite(android))
        assertEquals("A7K9P2", InviteLinkCodec.roomCodeFromInvite("Spades\n$web\nAndroid app: $android"))
        assertEquals("A7K9P2", InviteLinkCodec.roomCodeFromInvite("mcg://join?room=A7K9P2"))
    }

    @Test
    fun textThatInvitesNobodyToARoomNamesNone() {
        assertNull(InviteLinkCodec.roomCodeFromInvite("A7K9P2"))
        assertNull(InviteLinkCodec.roomCodeFromInvite("https://example.org/cards/#party=A7K9P2"))
        assertNull(InviteLinkCodec.roomCodeFromInvite("MCGJ2:notarealinvite"))
        assertNull(InviteLinkCodec.roomCodeFromInvite(androidInvite(JoinInviteCodec.JoinChannel.LOCAL_LAN)))
        assertNull(InviteLinkCodec.roomCodeFromWebLink(androidInvite(JoinInviteCodec.JoinChannel.INTERNET_WEBRTC)))
    }
}
