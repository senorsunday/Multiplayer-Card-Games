package com.cardgames.app

import com.cardgames.app.data.LocalPersistenceRepository
import com.cardgames.app.network.LocalWebHostServer
import com.cardgames.app.network.TransportChannelKind
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.Seat
import com.cardgames.core.protocol.InMemoryTransportHub
import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import com.cardgames.core.table.QuickCallout
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/** Quick callouts reach everyone at the table through the Hub, each under the Seat of whoever made it. */
class CalloutsTest {
    private val dirs = mutableListOf<java.io.File>()

    @After
    fun tearDown() = dirs.forEach { it.deleteRecursively() }

    private fun newViewModel(name: String): AppViewModel {
        val repo = LocalPersistenceRepository(Files.createTempDirectory("mcg_callouts_test").toFile().also { dirs += it })
        repo.saveProfile(repo.loadOrCreateProfile().copy(displayName = name))
        return AppViewModel(repository = repo)
    }

    private fun AppViewModel.id(): String = uiState.value.profile.publicKeyHex
    private fun AppViewModel.table(): TableMatchController = (uiState.value.screen as AppScreen.ActiveTable).controller
    private fun AppViewModel.heard(): List<Pair<Int, QuickCallout>> =
        uiState.value.callouts.at(table().matchId).map { it.seatIndex to it.callout }

    /** Alice hosts, Bob and Cy have Seats 1 and 2, Seat 3 is a browser guest's, and Dee watches. Guests reach only the host. */
    private class Party(val alice: AppViewModel, val bob: AppViewModel, val cy: AppViewModel, val dee: AppViewModel, val bobsLink: PeerTransport)

    private fun party(): Party {
        val (alice, bob, cy, dee) = listOf("Alice", "Bob", "Cy", "Dee").map(::newViewModel)
        val room = InMemoryTransportHub(starHostPeerId = alice.id())
        val links = listOf(alice, bob, cy, dee).associateWith { room.createTransport(it.id()) }
        links.forEach { (vm, link) -> vm.sessionCoordinator.attachTransport(link, TransportChannelKind.LOCAL_LAN) }
        val spades = alice.registry.getPreset("spades")!!
        val code = alice.sessionCoordinator.hostRoom(spades, spades.defaultRuleset, expectedSeatCount = 4, transportKind = TransportChannelKind.LOCAL_LAN)
        for (vm in listOf(bob, cy)) vm.sessionCoordinator.joinRoom(code, hostPeerId = alice.id(), transportKind = TransportChannelKind.LOCAL_LAN)
        dee.sessionCoordinator.joinRoom(code, hostPeerId = alice.id(), transportKind = TransportChannelKind.LOCAL_LAN, asSpectator = true)
        val seats = listOf(
            Seat(0, alice.id(), "Alice"), Seat(1, bob.id(), "Bob"), Seat(2, cy.id(), "Cy"), Seat(3, "web-seat-3", "Open")
        )
        alice.startMatch(spades, spades.defaultRuleset, PlayMode.LAN_TCP_P2P, seats)
        return Party(alice, bob, cy, dee, links.getValue(bob))
    }

    @Test
    fun aGuestsCalloutReachesEveryoneElse() = with(party()) {
        bob.emitCallout(QuickCallout.NICE_PLAY)
        for (vm in listOf(alice, bob, cy, dee)) assertEquals(listOf(1 to QuickCallout.NICE_PLAY), vm.heard())
    }

    @Test
    fun theHostsCalloutReachesEveryGuest() = with(party()) {
        alice.emitCallout(QuickCallout.GOOD_GAME)
        for (vm in listOf(alice, bob, cy, dee)) assertEquals(listOf(0 to QuickCallout.GOOD_GAME), vm.heard())
    }

    @Test
    fun nobodySpeaksForAnotherSeat() = with(party()) {
        val matchId = alice.table().matchId
        bobsLink.sendToPeer(alice.id(), TableMessage.Callout(matchId, 2, QuickCallout.THINKING))
        assertEquals("The host goes by who sent it", listOf(1 to QuickCallout.THINKING), cy.heard())
        bobsLink.sendToPeer(cy.id(), TableMessage.Callout(matchId, 0, QuickCallout.GOOD_GAME))
        assertEquals("A guest only listens to the host", listOf(1 to QuickCallout.THINKING), cy.heard())
        bobsLink.sendToPeer(alice.id(), TableMessage.Callout("another match", 1, QuickCallout.GOOD_GAME))
        assertEquals(listOf(1 to QuickCallout.THINKING), alice.heard())
    }

    @Test
    fun someoneWatchingCannotCallOut() = with(party()) {
        dee.emitCallout(QuickCallout.NICE_PLAY)
        dee.sessionCoordinator.sendCallout(TableMessage.Callout(alice.table().matchId, 1, QuickCallout.NICE_PLAY))
        for (vm in listOf(alice, bob, cy, dee)) assertTrue(vm.heard().isEmpty())
    }

    @Test
    fun repeatedCalloutsAreHeardOnce() = with(party()) {
        val matchId = alice.table().matchId
        repeat(20) { bobsLink.sendToPeer(alice.id(), TableMessage.Callout(matchId, 1, QuickCallout.entries[it % 4])) }
        for (vm in listOf(alice, cy)) assertEquals(listOf(1 to QuickCallout.entries[0]), vm.heard())
        // The others can still speak.
        cy.emitCallout(QuickCallout.GOOD_GAME)
        assertEquals(listOf(1 to QuickCallout.entries[0], 2 to QuickCallout.GOOD_GAME), alice.heard())
    }

    @Test
    fun leavingTheTableForgetsItsCallouts() = with(party()) {
        val matchId = alice.table().matchId
        alice.emitCallout(QuickCallout.GOOD_GAME)
        alice.pauseAndExitTable()
        assertTrue(alice.uiState.value.callouts.at(matchId).isEmpty())
    }

    @Test
    fun browserGuestsHearAndMakeCallouts() = with(party()) {
        val bridge = alice.browserHostBridgeForTest()
        val token = bridge.joinBrowserPlayer("Web", null).let { assertEquals(3, it.seatIndex); it.token!! }
        val server = LocalWebHostServer(indexHtmlProvider = { ByteArray(0) }, bridge = bridge, joinPin = "4829")
        val port = CompletableFuture<Int>()
        server.start(preferredPort = 0, bindAddress = InetAddress.getByName("127.0.0.1"),
            onStarted = { p, _ -> port.complete(p) }, onError = { port.completeExceptionally(IllegalStateException(it)) })
        try {
            val base = "http://127.0.0.1:${port.get(5, TimeUnit.SECONDS)}/api"
            fun state(query: String = "", as_: String? = token): JSONObject {
                val conn = URL("$base/state?$query").openConnection() as HttpURLConnection
                as_?.let { conn.setRequestProperty("X-MCG-Token", it) }
                return JSONObject(conn.inputStream.bufferedReader().readText())
            }
            fun callOut(body: String, as_: String = token): Int {
                val conn = URL("$base/callout").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.setRequestProperty("X-MCG-Token", as_)
                conn.outputStream.use { it.write(body.toByteArray()) }
                return conn.responseCode
            }
            fun JSONObject.said() = getJSONObject("match").getJSONArray("callouts").let { a -> (0 until a.length()).map { a.getJSONObject(it).getString("text") } }

            val before = state()
            assertEquals(4, before.getJSONObject("match").getJSONArray("calloutButtons").getJSONObject(2).getInt("number"))
            assertEquals(400, callOut("""{"number":99}"""))
            assertEquals(400, callOut("""{"number":"hello"}"""))
            assertEquals(400, callOut("""{"number":1}""", as_ = "someone"))
            assertEquals(200, callOut("""{"number":1}"""))
            for (vm in listOf(alice, bob, cy)) assertEquals(listOf(3 to QuickCallout.NICE_PLAY), vm.heard())

            // A waiting page is answered at once when Bob speaks, though the table itself hasn't changed.
            val heard = state().getLong("heard")
            val poll = CompletableFuture.supplyAsync { state("since=${before.getLong("version")}&heard=$heard&waitMs=20000") }
            Thread.sleep(200)
            assertFalse(poll.isDone)
            bob.emitCallout(QuickCallout.GOOD_GAME)
            server.notifyStateChanged() // The app does this for the server that it started itself.
            val answer = poll.get(5, TimeUnit.SECONDS)
            assertEquals(before.getLong("version"), answer.getLong("version"))
            assertEquals("Bob: \"Good Game!\"", answer.said().last())
            assertTrue(answer.getLong("heard") > heard)

            // Without the PIN there is nothing to hear.
            val stranger = state(as_ = null).getJSONObject("match")
            assertEquals(0, stranger.getJSONArray("callouts").length() + stranger.getJSONArray("calloutButtons").length())
        } finally {
            server.stop()
        }
    }
}
