package com.cardgames.app

import com.cardgames.app.network.AuthenticatedStreamPeers
import com.cardgames.app.network.AuthenticatedStreamPeers.End
import com.cardgames.app.network.BluetoothBeacon
import com.cardgames.app.network.LanSignedHandshake
import com.cardgames.app.network.StreamLink
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.protocol.TableMessage
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** Everything about Bluetooth play except the radio; loopback sockets stand in for its channels. */
class BluetoothPlayTest {
    private val pool = Executors.newCachedThreadPool()
    private val opened = mutableListOf<AuthenticatedStreamPeers>()

    private class SocketLink(val socket: Socket) : StreamLink {
        override val input get() = socket.getInputStream()
        override val output get() = socket.getOutputStream()
        override fun close() = socket.close()
    }

    @After
    fun cleanUp() {
        opened.forEach { it.stop() }
        pool.shutdownNow()
    }

    private fun peers(who: PlayerProfile, maxPeers: Int = 7, domain: String = "BLUETOOTH", timeoutMs: Long = 10_000) =
        AuthenticatedStreamPeers(who.publicKeyHex, who.privateKeyHex, domain, maxPeers, timeoutMs).also { opened += it }

    private fun link(): Pair<SocketLink, SocketLink> =
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            val near = Socket(server.inetAddress, server.localPort)
            SocketLink(near) to SocketLink(server.accept())
        }

    private class Connection(val hostEnd: Future<End>, val guestEnd: Future<End>, val guestJoined: CompletableFuture<String>, val guestLink: SocketLink)

    private fun connect(host: AuthenticatedStreamPeers, guest: AuthenticatedStreamPeers, expectedHost: String? = null): Connection {
        val (near, far) = link()
        val joined = CompletableFuture<String>()
        val hostEnd = pool.submit<End> { host.serve(far) }
        val guestEnd = pool.submit<End> { guest.serve(near, expectedHost) { joined.complete(it) } }
        return Connection(hostEnd, guestEnd, joined, near)
    }

    private fun card(id: Int): TableMessage = TableMessage.HostPublicCardReveal("deal", slotId = id, cardId = id)
    private fun <T> Future<T>.soon(): T = get(10, TimeUnit.SECONDS)
    private fun <T> LinkedBlockingQueue<T>.soon(): T = poll(10, TimeUnit.SECONDS) ?: throw AssertionError("nothing arrived")

    private fun waitFor(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue("timed out", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    @Test
    fun aHostAndTwoGuestsExchangeMessagesAndALeaverIsReported() {
        val (h, a, b) = listOf("Host", "Ann", "Bo").map { Ed25519.createProfile(it) }
        val host = peers(h); val ann = peers(a); val bo = peers(b)
        val atHost = LinkedBlockingQueue<Pair<String, TableMessage>>()
        val atAnn = LinkedBlockingQueue<Pair<String, TableMessage>>()
        val atBo = LinkedBlockingQueue<Pair<String, TableMessage>>()
        val left = LinkedBlockingQueue<String>()
        host.onMessage = { from, m -> atHost += from to m }
        host.onDisconnected = { left += it }
        ann.onMessage = { from, m -> atAnn += from to m }
        bo.onMessage = { from, m -> atBo += from to m }

        val annConnection = connect(host, ann)
        val boConnection = connect(host, bo)
        assertEquals(h.publicKeyHex, annConnection.guestJoined.soon())
        assertEquals(h.publicKeyHex, boConnection.guestJoined.soon())
        waitFor { host.size == 2 }

        val cards = (1..50).map { card(it) }
        cards.forEach { ann.send(h.publicKeyHex, it) }
        cards.forEach { assertEquals(a.publicKeyHex to it, atHost.soon()) }
        host.broadcast(card(7))
        assertEquals(h.publicKeyHex to card(7), atAnn.soon())
        assertEquals(h.publicKeyHex to card(7), atBo.soon())
        host.send(b.publicKeyHex, card(8))
        assertEquals(h.publicKeyHex to card(8), atBo.soon())
        assertTrue(atAnn.isEmpty())

        annConnection.guestLink.close()
        assertEquals(a.publicKeyHex, left.soon())
        assertEquals(End.DISCONNECTED, annConnection.hostEnd.soon())
        assertEquals(setOf(b.publicKeyHex), host.peerIds())

        // The same guest can come back, and only the host it first met is accepted.
        assertEquals(h.publicKeyHex, connect(host, peers(a), expectedHost = h.publicKeyHex).guestJoined.soon())
        val impostor = peers(Ed25519.createProfile("Host"))
        assertEquals(End.HANDSHAKE_FAILED, connect(impostor, peers(a), expectedHost = h.publicKeyHex).guestEnd.soon())
    }

    @Test
    fun aGuestWhoseOldLinkNeverClosedGetsBackIn() {
        val a = Ed25519.createProfile("Ann")
        val host = peers(Ed25519.createProfile("Host"), maxPeers = 1)
        val reported = LinkedBlockingQueue<String>()
        val atHost = LinkedBlockingQueue<Pair<String, TableMessage>>()
        host.onDisconnected = { reported += it }
        host.onMessage = { from, m -> atHost += from to m }
        val before = connect(host, peers(a))
        before.guestJoined.soon()
        waitFor { host.size == 1 }

        val again = peers(a)
        val after = connect(host, again)
        val hostId = after.guestJoined.soon()
        assertEquals("The old link is closed", End.DISCONNECTED, before.hostEnd.soon())
        again.send(hostId, card(3))
        assertEquals(a.publicKeyHex to card(3), atHost.soon())
        assertEquals(setOf(a.publicKeyHex), host.peerIds())
        assertTrue("They never left", reported.isEmpty())
    }

    @Test
    fun aFullTableRefusesAnotherGuest() {
        val host = peers(Ed25519.createProfile("Host"), maxPeers = 1)
        connect(host, peers(Ed25519.createProfile("Ann"))).guestJoined.soon()
        waitFor { host.size == 1 }
        assertEquals(End.REFUSED, connect(host, peers(Ed25519.createProfile("Bo"))).hostEnd.soon())
        assertEquals(1, host.size)
    }

    @Test
    fun aHandshakeSignedForWifiIsRefused() {
        val connection = connect(peers(Ed25519.createProfile("Host")), peers(Ed25519.createProfile("Ann"), domain = "LAN"))
        assertEquals(End.HANDSHAKE_FAILED, connection.hostEnd.soon())
        assertEquals(End.HANDSHAKE_FAILED, connection.guestEnd.soon())
    }

    @Test
    fun aSilentDeviceIsDroppedAndStoppingEndsEveryLinkQuietly() {
        val host = peers(Ed25519.createProfile("Host"), timeoutMs = 200)
        val (_, silent) = link()
        assertEquals(End.HANDSHAKE_FAILED, pool.submit<End> { host.serve(silent) }.soon())

        val reported = LinkedBlockingQueue<String>()
        val table = peers(Ed25519.createProfile("Host"))
        table.onDisconnected = { reported += it }
        val connection = connect(table, peers(Ed25519.createProfile("Ann")))
        connection.guestJoined.soon()
        waitFor { table.size == 1 }
        table.stop()
        assertEquals(End.DISCONNECTED, connection.hostEnd.soon())
        assertEquals(End.DISCONNECTED, connection.guestEnd.soon())
        assertTrue(reported.isEmpty())
        assertEquals(End.REFUSED, connect(table, peers(Ed25519.createProfile("Bo"))).hostEnd.soon())
    }

    @Test
    fun anUnsealedFrameEndsTheLink() {
        val guest = Ed25519.createProfile("Ann")
        val host = peers(Ed25519.createProfile("Host"))
        val received = LinkedBlockingQueue<TableMessage>()
        host.onMessage = { _, m -> received += m }
        val (near, far) = link()
        val hostEnd = pool.submit<End> { host.serve(far) }
        val output = DataOutputStream(near.output)
        assertNotNull(
            LanSignedHandshake.perform(DataInputStream(near.input), output, guest.publicKeyHex, guest.privateKeyHex, domain = "BLUETOOTH")
        )
        output.writeInt(64)
        output.write(ByteArray(64))
        output.flush()
        assertEquals(End.DISCONNECTED, hostEnd.soon())
        assertTrue(received.isEmpty())
    }

    @Test
    fun theAnnouncementFitsAndIsReadBack() {
        val table = BluetoothBeacon.encodeTable(channel = 0xFFFE, roomCode = " abc-234 ")!!
        assertTrue(table.size <= BluetoothBeacon.MAX_TABLE_BYTES)
        assertEquals(BluetoothBeacon.Table(0xFFFE, "ABC234"), BluetoothBeacon.decodeTable(table))
        assertNull(BluetoothBeacon.encodeTable(channel = 128, roomCode = "TOOLONG"))
        assertNull(BluetoothBeacon.encodeTable(channel = 128, roomCode = ""))
        assertNull(BluetoothBeacon.encodeTable(channel = 0, roomCode = "ABC234"))

        for (bad in listOf(null, ByteArray(0), ByteArray(3), ByteArray(9), table + 65, table.copyOf().also { it[0] = 2 }, table.copyOf().also { it[4] = '\n'.code.toByte() })) {
            assertNull(BluetoothBeacon.decodeTable(bad))
        }
    }

    @Test
    fun theScanAnswerNamesTheHostAndEveryGame() {
        val ids = DefaultFamilyRegistry.create().allPresets().map { it.id }
        assertEquals("two games share a fingerprint", ids.size, ids.map { BluetoothBeacon.fingerprint(it).toList() }.toSet().size)

        val long = BluetoothBeacon.encodeDetails("Ωmega🂡🂡🂡", "spades")
        assertTrue(long.size <= BluetoothBeacon.MAX_DETAILS_BYTES)
        assertEquals(BluetoothBeacon.Details("Ωmega🂡", "spades"), BluetoothBeacon.decodeDetails(long, ids))
        assertEquals(BluetoothBeacon.Details("Host", null), BluetoothBeacon.decodeDetails(BluetoothBeacon.encodeDetails(" \n", null), ids))
        assertEquals(BluetoothBeacon.Details("Host", null), BluetoothBeacon.decodeDetails(null, ids))
    }
}
