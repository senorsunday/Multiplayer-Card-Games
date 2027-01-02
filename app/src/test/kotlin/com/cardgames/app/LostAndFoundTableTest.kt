package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.CompositePeerTransport
import com.cardgames.app.network.HostLink
import com.cardgames.app.network.LostSignal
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
import com.cardgames.core.protocol.TableMessage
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

    /** Bob's connection is lost and comes back by itself. */
    private fun Online.blink() {
        hub.simulateDisconnect(guest.id)
        hub.simulateReconnect(guest.id)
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
    private class DirectLink(private val link: PeerTransport) : PeerTransport by link, HostLink {
        private val lost = LostSignal()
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

        override fun setLostListener(listener: () -> Unit) = lost.listen(listener)

        fun giveUp() = lost.lost()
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
    fun aGuestWhoseConnectionIsGoneForGoodCanJoinAgainFromTheTable() = inOneRoom {
        val link = DirectLink(hub.createTransport(guest.id))
        guest.sessionCoordinator.attachTransport(link, TransportChannelKind.BLUETOOTH)
        val gin = host.registry.getPreset("gin-rummy")!!
        host.startMatch(gin, gin.defaultRuleset, PlayMode.BLUETOOTH_P2P, listOf(Seat(0, host.id, "Ann"), Seat(1, guest.id, "Bob")))
        link.drop(host.id)
        assertEquals("It may still come back", TableTrouble.HOST_AWAY, guest.tableTrouble())
        link.giveUp()
        assertEquals(TableTrouble.LINK_LOST, guest.tableTrouble())

        guest.openJoinDialogForLostRoom()
        val form = guest.uiState.value
        assertTrue(form.showJoinDialog)
        assertEquals(code, form.joinInput)
        assertEquals(TransportChannelKind.BLUETOOTH, form.joinTransportKind)
    }

    @Test
    fun aConnectionThatEndsBeforeTheRoomIsJoinedIsShownAsLost() = inOneRoom {
        withViewModel("Cleo") { cleo ->
            val link = DirectLink(hub.createTransport(cleo.id))
            cleo.sessionCoordinator.attachTransport(link, TransportChannelKind.USB_DIRECT)
            link.giveUp()
            cleo.sessionCoordinator.joinRoom("USBDIR", host.id, TransportChannelKind.USB_DIRECT)
            assertEquals(RelayLinkState.LOST, cleo.room.link)

            cleo.sessionCoordinator.attachTransport(DirectLink(hub.createTransport(cleo.id)), TransportChannelKind.USB_DIRECT)
            cleo.sessionCoordinator.joinRoom("USBDIR", host.id, TransportChannelKind.USB_DIRECT)
            assertEquals("A new connection starts afresh", RelayLinkState.UP, cleo.room.link)
        }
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
    fun aGuestWhoStepsAwayLeavesTheirSeatToTheHostsAi() = onBobsTurn {
        guest.toggleAfkBotTakeover()
        assertEquals(setOf(1), host.table.botHeldSeats.toSet())

        // A lost connection meanwhile isn't Bob coming back to the phone.
        blink()
        for (vm in listOf(host, guest)) assertEquals(setOf(1), vm.table.botHeldSeats)

        guest.toggleAfkBotTakeover()
        for (vm in listOf(host, guest)) assertEquals(emptySet<Int>(), vm.table.botHeldSeats)
        blink()
        for (vm in listOf(host, guest)) assertEquals(emptySet<Int>(), vm.table.botHeldSeats)
    }

    @Test
    fun aSeatThatTheHostGaveBackStaysWithItsPlayer() = onBobsTurn {
        guest.toggleAfkBotTakeover()
        blink()
        assertEquals("Not given back: the AI stays", setOf(1), host.table.botHeldSeats)
        for (vm in listOf(host, guest)) vm.table.setSeatBotTakeover(1, false)
        blink()
        for (vm in listOf(host, guest)) assertEquals(emptySet<Int>(), vm.table.botHeldSeats)
    }

    @Test
    fun whatThePlayerChoseLastIsWhatTheHostHearsLast() = onBobsTurn {
        // Bob taps twice while his device asks for the AI again: once as it asks, once as it corrects that.
        val taps = mutableListOf<() -> Unit>()
        val link = hub.createTransport(guest.id)
        guest.sessionCoordinator.attachTransport(object : PeerTransport by link {
            override fun sendToPeer(targetPeerId: String, message: TableMessage) {
                if (message is TableMessage.SeatBotTakeover) taps.removeFirstOrNull()?.invoke()
                link.sendToPeer(targetPeerId, message)
            }
        }, TransportChannelKind.INTERNET_WEBRTC)
        val matchId = host.table.matchId
        fun choose(ai: Boolean) = taps.add(0) { }.also { guest.sessionCoordinator.leaveSeatToAi(matchId, 1, ai) }
        choose(ai = true)
        taps += { choose(ai = false) }
        taps += { choose(ai = true) }
        guest.requestMidGameResync()
        assertTrue(taps.isEmpty())
        assertEquals(setOf(1), host.table.botHeldSeats)
    }

    @Test
    fun aPlayerWhoMovesIsBackFromTheAi() = onBobsTurn {
        guest.toggleAfkBotTakeover()
        assertEquals(setOf(1), host.table.botHeldSeats)
        val moves = host.table.currentActionCount()
        assertTrue(guest.triggerTableAction(guest.table.snapshot(defaultViewerSeat = 1).actionButtons.first().id))
        assertEquals("The host takes the move", moves + 1, host.table.currentActionCount())
        blink()
        for (vm in listOf(host, guest)) assertEquals(emptySet<Int>(), vm.table.botHeldSeats)
    }

    @Test
    fun joiningAgainTakesTheSeatBackFromTheAiForGood() = onBobsTurn {
        guest.toggleAfkBotTakeover()
        hub.simulateDisconnect(guest.id)
        join()
        assertEquals(emptySet<Int>(), host.table.botHeldSeats)
        blink()
        assertEquals(emptySet<Int>(), host.table.botHeldSeats)
    }

    @Test
    fun aGuestCantLeaveSomeoneElsesSeatToTheAi() = onBobsTurn {
        val matchId = host.table.matchId
        guest.sessionCoordinator.broadcastBotTakeover(matchId, 0, botHolding = true)
        guest.sessionCoordinator.broadcastBotTakeover("another-match", 1, botHolding = true)
        assertEquals(emptySet<Int>(), host.table.botHeldSeats.toSet())
        assertEquals(emptySet<Int>(), host.room.botHeldSeats)
    }

    @Test
    fun aGuestWhoseSeatIsGoneLeavesTheTable() = onBobsTurn {
        // What a browser host sends a Player it let go.
        host.sessionCoordinator.activeTransport()!!.sendToPeer(guest.id, TableMessage.SeatBotTakeover(host.table.matchId, -1, false))
        assertEquals(AppScreen.Home, guest.uiState.value.screen)
        assertFalse(guest.room.isActive)
        assertEquals("You no longer have a Seat at the host's table.", guest.uiState.value.pendingInviteNotice)
        assertNull(guest.uiState.value.leftTable)
    }

    /** A Match that [RelayRoom]'s first peer hosts for the second, over a relay room. */
    private fun relayMatch(topology: String, check: (RelayRoom, RelayPeer, RelayPeer) -> Unit) {
        val (host, guest) = listOf("Ann", "Bob").map { RelayPeer(Ed25519.createProfile(it)) }
        val room = RelayRoom(listOf(host, guest), topology)
        room.join(host)
        room.join(guest)
        val seats = listOf(Seat(0, host.id, "Ann"), Seat(1, guest.id, "Bob"))
        host.coordinator.broadcastLobbyStart("m", roomPreset, roomPreset.defaultRuleset, seats)
        room.deliver()
        assertTrue(guest.coordinator.hasActiveMatch())
        check(room, host, guest)
    }

    @Test
    fun aGuestCatchesUpWhenTheHostIsBack() = relayMatch("mesh") { room, host, guest ->
        val asked = mutableListOf<String>()
        val greeted = mutableListOf<String>()
        host.coordinator.onResyncRequested = { from, request -> asked += "$from ${request.matchId}" }
        host.coordinator.onPeerGreeted = { from, _ -> greeted += from }
        room.drop(host)
        assertTrue(guest.state.hostIsAway)
        room.enter(host)
        room.deliver()
        assertFalse(guest.state.hostIsAway)
        assertTrue("The guest asks for the table: $asked", "${guest.id} m" in asked)
        assertTrue("A browser host needs the greeting too", guest.id in greeted)
    }

    @Test
    fun aGuestBackBeforeTheHostIsToldThatTheHostIsGone() {
        for (topology in listOf("mesh", "star")) relayMatch(topology) { room, host, guest ->
            room.drop(guest)
            room.drop(host)
            room.enter(guest)
            room.deliver()
            room.runTimers()
            assertTrue(topology, guest.state.hostIsAway)
            room.enter(host)
            room.deliver()
            assertFalse(topology, guest.state.hostIsAway)
        }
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

    /** A relay that sends one of [answers], a message to a line, for each join it is sent, then hangs up. */
    private class HangingUpRelay(private vararg val answers: String, private val waitMs: Long = 100) : AutoCloseable {
        private val server = ServerSocket(0, 10, java.net.InetAddress.getLoopbackAddress())
        val url = "ws://127.0.0.1:${server.localPort}/ws"

        init {
            Thread {
                runCatching {
                    for (answer in answers) {
                        val socket = server.accept()
                        if (waitMs <= 100) socket.use { serve(it, answer) }
                        else Thread { runCatching { socket.use { serve(it, answer) } } }.apply { isDaemon = true }.start()
                    }
                }
            }.apply { isDaemon = true }.start()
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
            for (line in answer.lines()) out.write(byteArrayOf(0x81.toByte(), line.length.toByte()) + line.toByteArray())
            out.flush()
            Thread.sleep(if ("error" in answer) waitMs else 100)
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

    @Test
    fun aRefusedReturnIsTriedAgainWithoutWaitingForTheRelayToHangUp() {
        val joined = """{"type":"room_joined","room":"ABC234","hostId":"h","topology":"star","peers":["h"]}"""
        val refused = """{"type":"error","error":"peerId already active in room"}"""
        HangingUpRelay(joined, refused, joined, waitMs = 30_000).use { relay ->
            val me = Ed25519.createProfile("Bob")
            val transport = RemoteRelayTransport(me.publicKeyHex, NetworkSettings(signalingServerUrl = relay.url), localPrivateKeyHex = me.privateKeyHex)
            val states = LinkedBlockingQueue<RelayLinkState>()
            val errors = mutableListOf<String>()
            transport.setLinkListener { states += it }
            try {
                transport.joinRoomViaSignaling("ABC234", onJoined = { _, _, _ -> }, onError = { errors += it })
                val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                var link: RelayLinkState? = null
                while (link != RelayLinkState.UP && System.nanoTime() < end) link = states.poll(1, TimeUnit.SECONDS) ?: link
                assertEquals(RelayLinkState.UP, link)
                assertEquals("Trying again is no news", emptyList<String>(), errors)
            } finally {
                transport.closeAll()
            }
        }
    }

    @Test
    fun aRefusedMessageIsNoFailureOfTheRoom() {
        val joined = """{"type":"room_joined","room":"ABC234","hostId":"h","topology":"star","peers":["h"]}"""
        val limited = """{"type":"error","error":"rate limit exceeded"}"""
        // In the first connection to the room, and in one that was opened again.
        for (answers in listOf(arrayOf("$joined\n$limited"), arrayOf(joined, "$joined\n$limited"))) {
            HangingUpRelay(*answers, waitMs = 30_000).use { relay ->
                val me = Ed25519.createProfile("Bob")
                val transport = RemoteRelayTransport(me.publicKeyHex, NetworkSettings(signalingServerUrl = relay.url), localPrivateKeyHex = me.privateKeyHex)
                val composite = CompositePeerTransport(me.publicKeyHex)
                val refusals = LinkedBlockingQueue<String>()
                val failures = LinkedBlockingQueue<String>()
                try {
                    composite.addMember(TransportChannelKind.INTERNET_WEBRTC, transport)
                    composite.setRefusalListener { refusals += it }
                    transport.joinRoomViaSignaling("ABC234", onJoined = { _, _, _ -> }, onError = { failures += it })
                    assertEquals("rate limit exceeded", refusals.poll(10, TimeUnit.SECONDS))
                    assertEquals(emptyList<String>(), failures.toList())
                } finally {
                    transport.closeAll()
                }
            }
        }
    }
}
