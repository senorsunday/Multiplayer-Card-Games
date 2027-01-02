package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.TableHandoverPort
import com.cardgames.app.network.WireCodec
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.multiplayer.HubHandover
import com.cardgames.core.protocol.HostHandoffAuth
import com.cardgames.core.protocol.TableMessage
import java.io.File
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

/** Passing a Match in progress, with its cards, to another Player's device (issue #23, docs/adr/0001). */
class MatchHandoverTest {
    private val dirs = mutableListOf<File>()
    private var room: RelayRoom? = null

    private inner class Device {
        val vm = AppViewModel(LocalPersistenceRepository(Files.createTempDirectory("mcg-handover").toFile().also { dirs += it }))
        val peer = RelayPeer(vm.uiState.value.profile, vm.sessionCoordinator)
        val id get() = peer.id
        val table: TableMatchController get() = (vm.uiState.value.screen as AppScreen.ActiveTable).controller
        val isHub get() = !table.isSeatViewMirror
        val view: TableUiSnapshot get() = table.snapshot(defaultViewerSeat = vm.localSeatIndexFor(table), localeTag = "en")
    }

    @After
    fun cleanUp() {
        room?.peers?.forEach { it.transport.closeAll() }
        dirs.forEach { it.deleteRecursively() }
    }

    /** A Match of Spades between three devices and one AI Player, at the first hub's table. */
    private fun startMatch(topology: String = "mesh", bystander: Device? = null): Triple<Device, Device, Device> {
        val devices = List(3) { Device() }
        val room = RelayRoom((devices + listOfNotNull(bystander)).map { it.peer }, topology).also { room = it }
        devices.forEach { room.join(it.peer) }
        val (hub, a, b) = devices
        val preset = hub.vm.registry.getPreset("spades")!!
        hub.vm.startMatch(
            preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P,
            listOf(Seat(0, hub.id, "Hub"), Seat(1, a.id, "Ana"), Seat(2, b.id, "Bo"), Seat(3, "ai-3", "Bot", isAi = true))
        )
        room.deliver()
        devices.forEach { assertEquals(4, it.view.seats.size) }
        return Triple(hub, a, b)
    }

    /** Plays [moves] moves, each made on the device whose turn it is. */
    private fun play(moves: Int, vararg devices: Device) {
        repeat(moves) {
            val hub = devices.first { it.isHub }
            val turn = hub.table.snapshot().activeSeatIndex
            val seat = hub.table.seats[turn]
            val before = hub.table.currentActionCount()
            if (seat.isAi || turn in hub.table.botHeldSeats) {
                assertTrue("The Hub runs the AI Players", hub.vm.stepAiTurnIfNeeded())
            } else {
                val mover = devices.first { it.id == seat.peerId }
                val view = mover.view
                if (view.canPlayCardsNow && view.legalCardIds.isNotEmpty()) {
                    mover.vm.toggleCardSelection(view.handCards.first { it.id in view.legalCardIds })
                    assertTrue(mover.vm.playSelectedCards())
                } else {
                    assertTrue(mover.vm.triggerTableAction(view.actionButtons.first().id))
                }
            }
            room!!.deliver()
            assertTrue("The Hub took the move from seat $turn", hub.table.currentActionCount() > before)
        }
    }

    private fun Device.handTo(other: Device) {
        assertTrue(other.id in vm.hostTransferTargets())
        vm.transferHost(other.id)
        room!!.deliver()
    }

    private fun assertHub(hub: Device, vararg guests: Device) {
        assertTrue("The new Hub holds the table", hub.isHub)
        room!!.assertHost(hub.peer)
        for (guest in guests) {
            assertFalse("Nobody else holds the deal", guest.isHub)
            val seat = guest.vm.localSeatIndexFor(guest.table)
            assertEquals(guest.id, hub.table.seats[seat].peerId)
            assertEquals(hub.table.snapshot(seat, "en", forceViewerSeat = true).handCards, guest.view.handCards)
            assertEquals(hub.table.currentActionCount(), guest.table.seatViewPosition)
        }
    }

    @Test
    fun matchContinuesUnderEachNewHub() {
        for (topology in listOf("mesh", "star")) {
            val (hub, a, b) = startMatch(topology)
            play(6, hub, a, b)
            val table = HubHandover.fingerprint(hub.table)
            val matchId = hub.table.matchId

            hub.handTo(b)
            assertHub(b, hub, a)
            assertEquals("The same cards, turn and scores", table, HubHandover.fingerprint(b.table))
            assertEquals("The AI Player runs on the new Hub", b.id, b.table.seats[3].aiRunnerPeerId)
            assertEquals(setOf(hub.id, a.id), b.vm.hostTransferTargets().keys)
            play(9, hub, a, b)

            // And on to someone who never held it, then back to the first.
            b.handTo(a)
            assertHub(a, hub, b)
            play(3, hub, a, b)
            a.handTo(hub)
            assertHub(hub, a, b)
            play(3, hub, a, b)
            assertEquals(matchId, hub.table.matchId)
            assertTrue(room!!.peers.all { it.state.disconnectedPeerIds.isEmpty() })
            cleanUp()
        }
    }

    @Test
    fun aSeatLeftToTheAiStaysWithItUnderTheNewHub() {
        val (hub, a, b) = startMatch()
        for (away in listOf(a, hub)) away.vm.toggleAfkBotTakeover()
        room!!.deliver()
        assertEquals(setOf(0, 1), hub.table.botHeldSeats)
        hub.handTo(b)
        for (device in listOf(hub, a, b)) assertEquals(setOf(0, 1), device.table.botHeldSeats)

        a.vm.toggleAfkBotTakeover()
        room!!.deliver()
        b.handTo(hub)
        for (device in listOf(hub, a, b)) assertEquals("Only Ana is back", setOf(0), device.table.botHeldSeats)
    }

    @Test
    fun onlyTheChosenPlayerIsSentTheTable() {
        val (hub, a, b) = startMatch()
        val received = mutableMapOf<String, MutableList<TableMessage>>()
        for (d in listOf(a, b)) {
            val port = d.vm.sessionCoordinator.tableHandover!!
            d.vm.sessionCoordinator.tableHandover = object : TableHandoverPort by port {
                override fun fingerprintOf(message: TableMessage.TableHandover): String? {
                    received.getOrPut(d.id) { mutableListOf() } += message
                    return port.fingerprintOf(message)
                }
            }
        }
        hub.handTo(b)
        assertEquals(setOf(b.id), received.keys)
        assertHub(b, hub, a)
    }

    @Test
    fun hostKeepsTheTableWhenTheOtherDeviceWouldRunItDifferently() {
        val (hub, a, b) = startMatch()
        val port = b.vm.sessionCoordinator.tableHandover!!
        for (answer in listOf("another table", null)) {
            b.vm.sessionCoordinator.tableHandover = object : TableHandoverPort by port {
                override fun fingerprintOf(message: TableMessage.TableHandover): String? = answer
            }
            hub.handTo(b)
            assertHub(hub, a, b)
            assertTrue(hub.vm.uiState.value.roomState.lastError.orEmpty().contains("can't take over"))
        }
        play(5, hub, a, b)
    }

    @Test
    fun hostKeepsTheTableWhenTheOtherDeviceNeverAnswers() {
        val (hub, a, b) = startMatch()
        hub.vm.transferHost(b.id)
        room!!.drop(b.peer) // before the offer arrives
        room!!.runTimers()
        assertTrue(hub.isHub)
        room!!.assertHost(hub.peer)
        assertFalse(a.isHub)
    }

    @Test
    fun noHandoverWhileAnyoneAtTheTableCouldNotFollow() {
        val bystander = Device()
        val (hub, a, b) = startMatch(bystander = bystander)
        assertEquals(setOf(a.id, b.id), hub.vm.hostTransferTargets().keys)
        // Connected to the Hub, but it never greets, so nothing says it can follow the table.
        room!!.enter(bystander.peer)
        room!!.deliver()
        assertTrue(hub.vm.hostTransferTargets().isEmpty())
        hub.vm.transferHost(b.id)
        room!!.deliver()
        room!!.drop(bystander.peer)
        assertHub(hub, a, b)
    }

    @Test
    fun playerWhoWasAwayFindsTheirSeatAtTheNewHub() {
        for (topology in listOf("mesh", "star")) {
            val (hub, a, b) = startMatch(topology)
            play(5, hub, a, b)
            room!!.drop(a.peer)
            room!!.runTimers() // the grace runs out: an AI holds the Seat
            assertTrue(1 in hub.table.botHeldSeats)
            hub.handTo(b)
            assertHub(b, hub)
            assertTrue("The AI keeps holding it", 1 in b.table.botHeldSeats)
            play(4, hub, a, b)

            room!!.enter(a.peer)
            room!!.deliver()
            assertHub(b, hub, a)
            assertTrue(b.table.botHeldSeats.isEmpty())
            play(4, hub, a, b)
            cleanUp()
        }
    }

    @Test
    fun playerWhoDropsDuringTheHandoverIsWaitedFor() {
        val (hub, a, b) = startMatch("star")
        hub.vm.transferHost(b.id)
        room!!.drop(a.peer)
        assertTrue(b.isHub)
        assertTrue(a.id in b.peer.state.disconnectedPeerIds)
        assertTrue("Not before the grace runs out", b.table.botHeldSeats.isEmpty())
        room!!.runTimers()
        assertEquals(setOf(1), b.table.botHeldSeats)
        play(5, hub, a, b)
    }

    @Test
    fun newHubThatMissedTheTableGetsItOnReturn() {
        val (hub, a, b) = startMatch()
        play(3, hub, a, b)
        val table = HubHandover.fingerprint(hub.table)
        // The table goes out, and B's link drops before it lands.
        val port = b.vm.sessionCoordinator.tableHandover!!
        b.vm.sessionCoordinator.tableHandover = object : TableHandoverPort by port {
            override fun becomeHub(message: TableMessage.TableHandover): Boolean = false
        }
        hub.handTo(b)
        assertFalse(hub.isHub || b.isHub)
        b.vm.sessionCoordinator.tableHandover = port
        room!!.drop(b.peer)
        room!!.enter(b.peer)
        room!!.deliver()
        assertHub(b, hub, a)
        assertEquals(table, HubHandover.fingerprint(b.table))
        play(5, hub, a, b)
    }

    @Test
    fun forgedOrBareHandoffMovesNothing() {
        val (hub, a, b) = startMatch()
        val term = hub.peer.state.hostTerm + 1
        // Bo names himself, then uses a real handoff he has no table for.
        val packed = HubHandover.pack(hub.table, b.id, emptyList())!!
        val forged = HostHandoffAuth.grant(b.peer.profile, room!!.code, b.id, term)
        b.peer.transport.broadcast(forged)
        b.peer.transport.broadcast(forged.copy(grantedByPeerId = hub.id))
        a.peer.transport.sendToPeer(b.id, TableMessage.TableHandover(hub.table.matchId, "x", packed.state, handoff = HostHandoffAuth.grant(hub.peer.profile, room!!.code, b.id, term)))
        room!!.deliver()
        assertHub(hub, a, b)
    }

    @Test
    fun agreedRuleChangeStillStartsWithTheNextDeal() {
        val (hub, a, b) = startMatch()
        play(2, hub, a, b)
        hub.table.applyUpdatedRulesetForNextDeal(hub.table.ruleset.withHouseRule("targetScore", "250"))
        hub.handTo(b)
        assertHub(b, hub, a)
        assertEquals(hub.table.ruleset, b.table.ruleset)
        assertEquals("250", b.table.pendingRuleset?.houseRules?.get("targetScore"))
    }

    @Test
    fun leavingAMatchNeverSendsItsCardsAnywhere() {
        val (hub, a, b) = startMatch("star")
        hub.vm.sessionCoordinator.handOffBeforeLeaving()
        room!!.deliver()
        assertHub(hub, a, b)
    }

    @Test
    fun handoverSurvivesTheWire() {
        val p = Ed25519.createProfile("P")
        val preset = roomPreset
        val table = TableMatchController(
            "m-1", preset, preset.defaultRuleset, PlayMode.WEBRTC_P2P,
            List(4) { Seat(it, "p$it", "P$it") }, explicitInitialSeed = 7L
        )
        val packed = HubHandover.pack(table, "p1", emptyList())!!
        val full = TableMessage.TableHandover("m-1", "h", packed.state, "rules", handoff = HostHandoffAuth.grant(p, "ROOM01", "p1", 2))
        assertEquals(full, WireCodec.decode(WireCodec.encode(full)))
        val answer = TableMessage.TableHandover("m-1", "h", fingerprint = packed.fingerprint)
        assertEquals(answer, WireCodec.decode(WireCodec.encode(answer)))
        val hello = TableMessage.PeerHello("ROOM01", p.publicKeyHex, "P")
        assertEquals(hello, WireCodec.decode(WireCodec.encode(hello)))
    }
}
