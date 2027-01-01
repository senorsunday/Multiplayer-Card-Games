package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.CompositePeerTransport
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.RelayLinkState
import com.cardgames.app.network.RemoteRelayTransport
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.app.ui.roomStatusText
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.JoinInviteCodec
import com.cardgames.core.model.PlayMode
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.PeerTransport
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

/** Losing an online table, by leaving it or by losing the connection, and getting it back. */
class LostAndFoundTableTest {
    private fun withViewModel(name: String, check: (AppViewModel) -> Unit) {
        val dir = Files.createTempDirectory("mcg-lost").toFile()
        try {
            check(AppViewModel(LocalPersistenceRepository(dir)).also { it.updateProfileName(name) })
        } finally {
            dir.deleteRecursively()
        }
    }

    private val AppViewModel.table: TableMatchController get() = (uiState.value.screen as AppScreen.ActiveTable).controller
    private val AppViewModel.id: String get() = uiState.value.profile.publicKeyHex
    private val AppViewModel.room get() = sessionCoordinator.roomState.value

    private class Online(val hub: InMemoryTransportHub, val host: AppViewModel, val guest: AppViewModel, val code: String)

    private fun Online.connect(vm: AppViewModel) =
        vm.sessionCoordinator.attachTransport(hub.createTransport(vm.id), TransportChannelKind.INTERNET_WEBRTC)

    private fun Online.join(who: AppViewModel = guest, asSpectator: Boolean = false) {
        hub.simulateReconnect(who.id)
        connect(who)
        who.sessionCoordinator.joinRoom(code, hostPeerId = host.id, asSpectator = asSpectator)
    }

    /** Ann hosts a room for Gin Rummy, which Bob has joined. */
    private fun inOneRoom(check: Online.() -> Unit) = withViewModel("Ann") { host ->
        withViewModel("Bob") { guest ->
            val hub = InMemoryTransportHub()
            host.sessionCoordinator.attachTransport(hub.createTransport(host.id), TransportChannelKind.INTERNET_WEBRTC)
            val gin = host.registry.getPreset("gin-rummy")!!
            val code = host.sessionCoordinator.hostRoom(gin, gin.defaultRuleset, expectedSeatCount = 2)
            Online(hub, host, guest, code).apply { join() }.check()
        }
    }

    /** Ann hosts a table of Gin Rummy, and it's Bob's turn. */
    private fun onBobsTurn(check: Online.() -> Unit) = inOneRoom {
        val gin = host.registry.getPreset("gin-rummy")!!
        host.startMatch(gin, gin.defaultRuleset, PlayMode.WEBRTC_P2P, listOf(Seat(0, host.id, "Ann"), Seat(1, guest.id, "Bob")))
        assertEquals(1, host.table.snapshot().activeSeatIndex)
        check()
    }

    private fun Online.bobLeaves() {
        guest.requestLeaveTable()
        guest.confirmLeaveTable()
        hub.simulateDisconnect(guest.id)
        assertEquals(AppScreen.Home, guest.uiState.value.screen)
    }

    @Test
    fun aPlayerWhoRejoinsOnTheirOwnTurnIsBackAtTheTable() = onBobsTurn {
        bobLeaves()
        join()
        assertTrue("The table, not the lobby", guest.table.isSeatViewMirror)
        val card = guest.table.snapshot(defaultViewerSeat = 1)
        assertEquals(1, card.viewingSeatIndex)
        assertEquals(host.table.snapshot(defaultViewerSeat = 1).handCards.map { it.id }, card.handCards.map { it.id })
    }

    @Test
    fun aPlayerWhoRejoinsLateTakesTheirSeatBackFromTheAi() = onBobsTurn {
        bobLeaves()
        host.table.setSeatBotTakeover(1, true)
        join()
        assertEquals(emptySet<Int>(), host.table.botHeldSeats)
        assertEquals(emptySet<Int>(), guest.table.botHeldSeats)
    }

    @Test
    fun aSpectatorWhoComesDuringTheGameSeesIt() = onBobsTurn {
        withViewModel("Cleo") { cleo ->
            join(cleo, asSpectator = true)
            assertTrue(cleo.table.snapshot().isSpectatorView)
        }
    }

    @Test
    fun aGuestIsToldWhenTheHostIsGoneAndTheirMoveWaits() = onBobsTurn {
        assertNull(guest.tableTrouble())
        hub.simulateDisconnect(host.id)
        assertEquals(TableTrouble.HOST_AWAY, guest.tableTrouble())
        val moves = guest.table.currentActionCount()
        val action = guest.table.snapshot(defaultViewerSeat = 1).actionButtons.first()
        assertFalse(guest.triggerTableAction(action.id))
        assertEquals("The move isn't made only here", moves, guest.table.currentActionCount())
        assertEquals("Reconnecting to the host…", guest.uiState.value.tableValidationMessage)
    }

    /** A link straight to the host, as on the same Wi-Fi, that can go down and come back. */
    private class DirectLink(private val link: PeerTransport) : PeerTransport by link {
        private var up = true
        private var onDrop: (String) -> Unit = {}
        private var onBack: () -> Unit = {}

        override fun connectedPeerIds(): Set<String> = if (up) link.connectedPeerIds() else emptySet()

        override fun setConnectionLifecycleListener(onPeerDisconnected: (peerId: String) -> Unit, onReconnected: () -> Unit) {
            onDrop = onPeerDisconnected
            onBack = onReconnected
        }

        fun drop(hostId: String) {
            up = false
            onDrop(hostId)
        }

        fun comeBack() {
            up = true
            onBack()
        }
    }

    @Test
    fun aGuestOnTheSameWifiPlaysOnAfterALostConnection() = inOneRoom {
        val link = DirectLink(hub.createTransport(guest.id))
        guest.sessionCoordinator.attachTransport(link, TransportChannelKind.LOCAL_LAN)
        val gin = host.registry.getPreset("gin-rummy")!!
        host.startMatch(gin, gin.defaultRuleset, PlayMode.LAN_TCP_P2P, listOf(Seat(0, host.id, "Ann"), Seat(1, guest.id, "Bob")))
        link.drop(host.id)
        assertEquals(TableTrouble.HOST_AWAY, guest.tableTrouble())

        link.comeBack()
        assertNull(guest.tableTrouble())
        val moves = host.table.currentActionCount()
        assertTrue(guest.triggerTableAction(guest.table.snapshot(defaultViewerSeat = 1).actionButtons.first().id))
        assertEquals("The host got the move", moves + 1, host.table.currentActionCount())
    }

    @Test
    fun aTurnCodeGameIsNotHeldUpByARoomFromBefore() = onBobsTurn {
        withViewModel("Cleo") { cleo ->
            val gin = cleo.registry.getPreset("gin-rummy")!!
            cleo.startMatch(gin, gin.defaultRuleset, PlayMode.SMS_MMS_RCS, listOf(Seat(0, cleo.id, "Cleo"), Seat(1, guest.id, "Bob")))
            val code = cleo.exportCurrentTurnCode("Bob's turn")!!
            hub.simulateDisconnect(host.id)
            assertNotNull(guest.importTurnCode(code))
            assertTrue(guest.room.hostIsAway)
            assertNull(guest.tableTrouble())
            assertTrue(guest.triggerTableAction(guest.table.snapshot(defaultViewerSeat = 1).actionButtons.first().id))
        }
    }

    @Test
    fun aSavedOnlineGameSaysThatNobodyIsConnected() = onBobsTurn {
        host.requestLeaveTable()
        host.confirmLeaveTable()
        host.resumePausedMatch(host.uiState.value.pausedMatches.single())
        assertEquals(TableTrouble.NOBODY_CONNECTED, host.tableTrouble())

        host.table.setSeatBotTakeover(1, true)
        assertNull("An AI plays for the one who's missing", host.tableTrouble())
    }

    @Test
    fun aBrowserGameSaysThatItsPageIsNotOnYet() = withViewModel("Ann") { vm ->
        val gin = vm.registry.getPreset("gin-rummy")!!
        vm.startMatch(gin, gin.defaultRuleset, PlayMode.LOCAL_WEB_HOST, listOf(Seat(0, vm.id, "Ann"), Seat(1, "p2", "Bob")))
        assertEquals(TableTrouble.NOBODY_CONNECTED, vm.tableTrouble())
    }

    @Test
    fun aSoloGameNeedsNobodyElse() = withViewModel("Ann") { vm ->
        val gin = vm.registry.getPreset("gin-rummy")!!
        vm.startMatch(gin, gin.defaultRuleset, PlayMode.SOLO_AI, listOf(Seat(0, vm.id, "Ann"), Seat(1, "ai-1", "Bot", isAi = true)))
        assertNull(vm.tableTrouble())
    }

    @Test
    fun playersWhoShareTheScreenDontLeaveASeatToAnAi() = withViewModel("Ann") { vm ->
        val gin = vm.registry.getPreset("gin-rummy")!!
        val two = listOf(Seat(0, vm.id, "Ann"), Seat(1, "p2", "Bob"))
        for (mode in listOf(PlayMode.PASS_AND_PLAY, PlayMode.SPLIT_TABLE)) {
            vm.startMatch(gin, gin.defaultRuleset, mode, two)
            assertFalse("$mode", vm.canLeaveSeatToAi())
            vm.toggleAfkBotTakeover()
            assertEquals("$mode", emptySet<Int>(), vm.table.botHeldSeats.toSet())
        }

        vm.startMatch(gin, gin.defaultRuleset, PlayMode.SOLO_AI, listOf(two[0], Seat(1, "ai-1", "Bot", isAi = true)))
        assertTrue(vm.canLeaveSeatToAi())
        vm.toggleAfkBotTakeover()
        assertEquals(setOf(0), vm.table.botHeldSeats.toSet())
    }

    @Test
    fun theFirstSeatIsTheHostsAndAGuestLearnsTheHostsName() = inOneRoom {
        assertEquals(mapOf(0 to host.id), guest.room.claimedSeats)
        guest.sessionCoordinator.setLocalReady(true, claimedSeatIndex = 0)
        assertEquals(mapOf(0 to host.id), guest.room.claimedSeats)
        guest.sessionCoordinator.setLocalReady(true, claimedSeatIndex = 1)
        assertEquals(mapOf(0 to host.id, 1 to guest.id), host.room.claimedSeats)

        val gin = host.registry.getPreset("gin-rummy")!!
        host.startMatch(gin, gin.defaultRuleset, PlayMode.WEBRTC_P2P, listOf(Seat(0, host.id, "Ann"), Seat(1, guest.id, "Bob")))
        assertEquals("Ann", guest.room.connectedPeers[host.id])
    }

    @Test
    fun theLobbyNamesTheHostsGame() = inOneRoom {
        assertEquals("Host selected Gin Rummy (2 seats)", roomStatusText(guest.room, "en"))
        val french = roomStatusText(guest.room, "fr")
        assertTrue(french, french.contains("Gin") && !french.contains("gin-rummy") && !french.startsWith("Host"))

        // A name with its own brackets, and more seats than any table has.
        val baccarat = host.registry.allPresets().first { it.displayName == "Baccarat (Punto Banco)" }
        host.sessionCoordinator.broadcastRulesPreview(baccarat.id, baccarat.defaultRuleset, 1_000_000)
        assertEquals(32, guest.room.previewSeatCount)
        val named = roomStatusText(guest.room, "fr")
        assertTrue(named, named.contains("(Punto Banco)") && named.contains("32") && !named.startsWith("Host"))
    }

    @Test
    fun anInviteLeadsToTheRoomThatIsOpenWhateverTheLobbyWasOpenedFor() = withViewModel("Ann") { vm ->
        val gin = vm.registry.getPreset("gin-rummy")!!
        vm.openLobby(gin, gin.defaultRuleset, PlayMode.SOLO_AI)
        vm.sessionCoordinator.attachTransport(InMemoryTransportHub().createTransport(vm.id), TransportChannelKind.LOCAL_LAN)
        vm.sessionCoordinator.hostRoom(gin, gin.defaultRuleset, expectedSeatCount = 2, transportKind = TransportChannelKind.LOCAL_LAN)
        vm.sessionCoordinator.roomState.value.let { assertEquals(TransportChannelKind.LOCAL_LAN, it.transportKind) }
        awaitState(vm) { it.roomState.isActive }
        assertEquals(JoinInviteCodec.JoinChannel.LOCAL_LAN, vm.buildJoinInviteForCurrentLobby().channel)
    }

    private fun awaitState(vm: AppViewModel, met: (AppUiState) -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
        while (!met(vm.uiState.value) && System.nanoTime() < end) Thread.sleep(10)
        assertTrue(met(vm.uiState.value))
    }

    /** A relay that answers one line to each join it is sent, then hangs up. */
    private class HangingUpRelay(private vararg val answers: String) : AutoCloseable {
        private val server = ServerSocket(0, 10, java.net.InetAddress.getLoopbackAddress())
        val url = "ws://127.0.0.1:${server.localPort}/ws"

        init {
            Thread { runCatching { for (answer in answers) server.accept().use { serve(it, answer) } } }.apply { isDaemon = true }.start()
        }

        private fun serve(socket: Socket, answer: String) {
            val input = socket.getInputStream()
            var key = ""
            while (true) {
                val line = generateSequence { input.read().takeIf { it >= 0 && it != '\n'.code } }.map { it.toChar() }.joinToString("").trim()
                if (line.isEmpty()) break
                if (line.startsWith("Sec-WebSocket-Key:", ignoreCase = true)) key = line.substringAfter(":").trim()
            }
            val accept = Base64.getEncoder().encodeToString(
                MessageDigest.getInstance("SHA-1").digest("${key}258EAFA5-E914-47DA-95CA-C5AB0DC85B11".toByteArray())
            )
            val out = socket.getOutputStream()
            out.write("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: $accept\r\n\r\n".toByteArray())
            input.read() // the join
            out.write(byteArrayOf(0x81.toByte(), answer.length.toByte()) + answer.toByteArray())
            out.flush()
            Thread.sleep(100)
        }

        override fun close() = server.close()
    }

    @Test
    fun aRelayRoomIsAlsoWatchedWhereEachPlayerPicksTheirConnection() {
        val joined = """{"type":"room_joined","room":"ABC234","hostId":"h","topology":"star","peers":["h"]}"""
        val gone = """{"type":"error","error":"room not found"}"""
        HangingUpRelay(joined, gone).use { relay ->
            val me = Ed25519.createProfile("Bob")
            val transport = RemoteRelayTransport(me.publicKeyHex, NetworkSettings(signalingServerUrl = relay.url), localPrivateKeyHex = me.privateKeyHex)
            val states = LinkedBlockingQueue<RelayLinkState>()
            val all = CompositePeerTransport(me.publicKeyHex)
            all.setLinkListener { states += it }
            all.addMember(TransportChannelKind.INTERNET_WEBRTC, transport)
            assertEquals(RelayLinkState.UP, states.poll())
            try {
                transport.joinRoomViaSignaling("ABC234", onJoined = { _, _, _ -> }, onError = {})
                assertEquals(RelayLinkState.RETRYING, states.poll(5, TimeUnit.SECONDS))
                assertEquals(RelayLinkState.LOST, states.poll(5, TimeUnit.SECONDS))
                all.removeMember(TransportChannelKind.INTERNET_WEBRTC)
                assertEquals(RelayLinkState.UP, states.poll())
            } finally {
                transport.closeAll()
            }
        }
    }

    @Test
    fun aLostLinkIsReportedWhileItIsRetriedAndWhenTheRoomIsGone() {
        val joined = """{"type":"room_joined","room":"ABC234","hostId":"h","topology":"star","peers":["h"]}"""
        val gone = """{"type":"error","error":"room not found"}"""
        HangingUpRelay(joined, gone).use { relay ->
            val me = Ed25519.createProfile("Bob")
            val transport = RemoteRelayTransport(me.publicKeyHex, NetworkSettings(signalingServerUrl = relay.url), localPrivateKeyHex = me.privateKeyHex)
            val states = LinkedBlockingQueue<RelayLinkState>()
            transport.setLinkListener { states += it }
            try {
                transport.joinRoomViaSignaling("ABC234", onJoined = { _, _, _ -> }, onError = {})
                assertEquals(RelayLinkState.RETRYING, states.poll(5, TimeUnit.SECONDS))
                assertEquals(RelayLinkState.LOST, states.poll(5, TimeUnit.SECONDS))
            } finally {
                transport.closeAll()
            }
        }
    }
}
