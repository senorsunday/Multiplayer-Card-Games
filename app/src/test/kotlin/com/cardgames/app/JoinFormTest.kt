package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.*
import com.cardgames.core.model.InviteLinkCodec
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.PeerTransport
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

/** The join form stays open until the join ends, and invites pass between the Android app and the browser. */
class JoinFormTest {
    /** Dials a room and lets the test decide how it ends. */
    private class DialingFactory : LiveTransportFactory {
        val dialed = mutableListOf<Pair<TransportChannelKind, String>>()
        lateinit var joined: (String?) -> Unit
        lateinit var failed: (String) -> Unit

        override fun hostTransport(
            kind: TransportChannelKind, profile: PlayerProfile, settings: NetworkSettings, starTopology: Boolean,
            maxPeers: Int, isPublic: Boolean, presetId: String?, roomCode: String?,
            onRoomReady: (roomCode: String?) -> Unit, onError: (String) -> Unit
        ): PeerTransport? = null

        override fun joinTransport(
            kind: TransportChannelKind, roomCode: String, profile: PlayerProfile, settings: NetworkSettings,
            onJoined: (hostPeerId: String?) -> Unit, onError: (String) -> Unit
        ): PeerTransport {
            dialed += kind to roomCode
            joined = onJoined
            failed = onError
            return InMemoryTransportHub().createTransport(profile.publicKeyHex)
        }

        override fun stopActiveTransport() = Unit
    }

    private fun withViewModel(factory: LiveTransportFactory? = null, check: (AppViewModel) -> Unit) {
        val dir = Files.createTempDirectory("mcg_join_form_test").toFile()
        try {
            check(AppViewModel(repository = LocalPersistenceRepository(dir), transportFactory = factory))
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun AppViewModel.submit(code: String) {
        openJoinDialog()
        updateJoinInput(code)
        assertTrue(submitJoinDialog())
    }

    @Test
    fun aFailedJoinKeepsTheFormOpenAndSaysWhy() {
        val factory = DialingFactory()
        withViewModel(factory) { vm ->
            vm.submit("ABC123")
            assertTrue("Still connecting", vm.uiState.value.showJoinDialog)
            assertNotNull(vm.uiState.value.joiningAttempt)

            factory.failed("No such room")
            val failed = vm.uiState.value
            assertTrue(failed.showJoinDialog)
            assertNull(failed.joiningAttempt)
            assertEquals("No such room", failed.joinError)
            assertEquals("The code is kept to fix a typo", "ABC123", failed.joinInput)
        }
    }

    @Test
    fun aJoinThatConnectsClosesTheForm() {
        val factory = DialingFactory()
        withViewModel(factory) { vm ->
            vm.submit("ABC123")
            factory.joined("host")
            val st = vm.uiState.value
            assertFalse(st.showJoinDialog)
            assertNull(st.joiningAttempt)
            assertEquals("", st.joinInput)
            assertTrue(st.screen is AppScreen.Lobby)
        }
    }

    @Test
    fun closingTheFormCallsTheJoinOff() {
        val factory = DialingFactory()
        withViewModel(factory) { vm ->
            vm.submit("ABC123")
            vm.dismissJoinDialog()
            assertNull(vm.uiState.value.joiningAttempt)
            factory.joined("host")
            assertEquals("A late answer opens nothing", AppScreen.Home, vm.uiState.value.screen)
            assertFalse(vm.uiState.value.roomState.isActive)
        }
    }

    /** Same-Wi-Fi games can be found at any of these, so the form has to take them back. */
    @Test
    fun aHostFoundByItsAddressCanBeJoinedAgainFromTheForm() {
        for ((address, typed) in listOf(
            "192.168.1.5" to "192.168.1.5:4000", "fd00::12" to "[fd00::12]:4000",
            "fe80::1%wlan0" to "[fe80::1%wlan0]:4000"
        )) withViewModel { vm ->
            assertTrue(address, vm.joinLanDirectHost(address, 4000))
            repeat(2) {
                vm.openJoinDialogForLostRoom()
                assertEquals(typed, vm.uiState.value.joinInput)
                assertTrue(address, vm.submitJoinDialog())
                assertEquals(TransportChannelKind.LOCAL_LAN, vm.uiState.value.roomState.transportKind)
            }
        }
    }

    @Test
    fun aCodeThatCannotBeReadOpensTheFormWhereItWouldGoUnseen() = withViewModel { vm ->
        vm.updateJoinInput("AB")
        assertFalse(vm.submitJoinDialog())
        vm.showJoinProblem()
        assertTrue(vm.uiState.value.showJoinDialog)
        assertNotNull(vm.uiState.value.joinError)
    }

    @Test
    fun aBrowserLinkJoinsItsInternetRoomWhateverConnectionIsPicked() {
        val factory = DialingFactory()
        withViewModel(factory) { vm ->
            vm.selectJoinTransport(TransportChannelKind.OFFLINE_NEARBY)
            vm.submit("${PUBLISHED_WEB_BUILD_URL}#join=ABC123")
            assertEquals(listOf(TransportChannelKind.INTERNET_WEBRTC to "ABC123"), factory.dialed)
            assertNotNull(vm.handleIncomingRawPayload("Join me: https://example.org/cards/#join=XYZ789"))
            assertEquals(TransportChannelKind.INTERNET_WEBRTC to "XYZ789", factory.dialed.last())
        }
    }

    @Test
    fun anInternetRoomSharesALinkBrowsersCanOpen() = withViewModel { vm ->
        assertNull("No room, no link", vm.buildWebInviteLink())
        val spades = vm.registry.getPreset("spades")!!
        assertTrue(vm.hostP2pRoom(spades, spades.defaultRuleset, PlayMode.WEBRTC_P2P, expectedSeats = 4))
        val code = vm.uiState.value.roomState.roomCode
        assertEquals(code, InviteLinkCodec.roomCodeFromInvite(vm.buildWebInviteLink()!!))

        vm.updateNetworkSettings(vm.uiState.value.networkSettings.copy(signalingServerUrl = "wss://relay.example.org/ws"))
        assertNull("The website doesn't use this relay", vm.buildWebInviteLink())
    }

    @Test
    fun aSameRoomTableSharesNoBrowserLink() = withViewModel { vm ->
        val spades = vm.registry.getPreset("spades")!!
        assertTrue(vm.hostP2pRoom(spades, spades.defaultRuleset, PlayMode.LAN_TCP_P2P, expectedSeats = 4))
        assertNull(vm.buildWebInviteLink())
    }
}
