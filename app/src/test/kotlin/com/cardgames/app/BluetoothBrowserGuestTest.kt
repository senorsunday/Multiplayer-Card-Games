package com.cardgames.app

import com.cardgames.app.network.AuthenticatedStreamPeers
import com.cardgames.app.network.AuthenticatedStreamPeers.End
import com.cardgames.app.network.PacketLink
import com.cardgames.app.network.PeerChannelCrypto
import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.protocol.BluetoothPackets
import com.cardgames.core.protocol.PacketJoiner
import com.cardgames.core.protocol.PacketSplitter
import com.cardgames.core.protocol.StreamGuest
import com.cardgames.core.protocol.StreamGuestCrypto
import com.cardgames.core.protocol.TableMessage
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyPair
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKey

/** A browser at a Bluetooth table: the browser's side of the connection against the app's, without the radio. */
class BluetoothBrowserGuestTest {
    private val pool = Executors.newCachedThreadPool()
    private val opened = mutableListOf<AuthenticatedStreamPeers>()

    @After
    fun cleanUp() {
        opened.forEach { it.stop() }
        pool.shutdownNow()
    }

    /** What WebCrypto does in the browser. Like there, answers come later, on the page's one thread. */
    private class Crypto(private val page: ExecutorService) : StreamGuestCrypto {
        private lateinit var pair: KeyPair
        private lateinit var key: SecretKey

        private fun later(task: () -> Unit) { page.execute(task) }

        override fun newKeyPair(onPublicKey: (String?) -> Unit) = later {
            pair = PeerChannelCrypto.generateEphemeralKeyPair()
            onPublicKey(PeerChannelCrypto.encodePublicKey(pair))
        }

        override fun derive(remotePublicKey: String, peerA: String, peerB: String, onDone: (Boolean) -> Unit) = later {
            onDone(runCatching { key = PeerChannelCrypto.deriveSharedAesKey(pair.private, remotePublicKey, peerA, peerB) }.isSuccess)
        }

        override fun encrypt(plain: ByteArray, aad: String, onSealed: (ByteArray?) -> Unit) = later {
            onSealed(runCatching { PeerChannelCrypto.encrypt(key, plain, aad.toByteArray()) }.getOrNull())
        }

        override fun decrypt(sealed: ByteArray, aad: String, onPlain: (ByteArray?) -> Unit) = later {
            onPlain(runCatching { PeerChannelCrypto.decrypt(key, sealed, aad.toByteArray()) }.getOrNull())
        }

        override fun forget() = Unit
    }

    /** A browser connected to [host], with packets of up to [maxPacket] bytes; [damage] may alter the Hub's packets. */
    private inner class Browser(
        host: AuthenticatedStreamPeers,
        val profile: PlayerProfile = Ed25519.createProfile("Bea"),
        maxPacket: Int = 185,
        domain: String = BluetoothPackets.DOMAIN,
        expectedHost: String? = null,
        damage: (ByteArray) -> ByteArray? = { it }
    ) {
        private val page = Executors.newSingleThreadExecutor()
        val joined = CompletableFuture<String>()
        val received = LinkedBlockingQueue<TableMessage>()
        val failed = CompletableFuture<Unit>()
        val largestPacket = java.util.concurrent.atomic.AtomicInteger()

        val link: PacketLink = PacketLink(
            maxPacket = { maxPacket },
            transmit = { packet ->
                largestPacket.accumulateAndGet(packet.size, ::maxOf)
                damage(packet)?.let { page.execute { arrive(it) } }
                true
            },
            onClose = {}
        )
        private val joiner = PacketJoiner()
        private val splitter = PacketSplitter()
        private val guest: StreamGuest = StreamGuest(
            profile.publicKeyHex, profile.privateKeyHex, domain, Crypto(page), expectedHost,
            write = { bytes -> splitter.split(bytes, maxPacket).forEach(link::receive) },
            onConnected = { joined.complete(it) },
            onMessage = { received += it },
            onFailed = { leave() }
        )
        val hostEnd: Future<End> = pool.submit<End> { host.serve(link) }

        init {
            page.execute { guest.start() }
        }

        private fun arrive(packet: ByteArray) {
            val bytes = joiner.accept(packet)
            if (bytes == null) leave() else guest.receive(bytes)
        }

        private fun leave() {
            guest.close()
            link.close()
            failed.complete(Unit)
        }

        fun send(message: TableMessage) = page.execute { guest.send(message) }
    }

    private val hostProfile = Ed25519.createProfile("Host")
    private fun host(profile: PlayerProfile = hostProfile, maxPeers: Int = 7) =
        AuthenticatedStreamPeers(profile.publicKeyHex, profile.privateKeyHex, BluetoothPackets.DOMAIN, maxPeers).also { opened += it }

    private fun <T> Future<T>.soon(): T = get(10, TimeUnit.SECONDS)
    private fun <T> LinkedBlockingQueue<T>.soon(): T = poll(10, TimeUnit.SECONDS) ?: throw AssertionError("nothing arrived")
    /** The guest hears that it is in a moment before the Hub has listed it. */
    private fun waitFor(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition()) {
            assertTrue("timed out", System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    private fun card(id: Int): TableMessage = TableMessage.HostPublicCardReveal("deal", slotId = id, cardId = id)
    private fun big(): TableMessage = TableMessage.ShufflePass("deal", 1, List(1_000) { "%064x".format(it) })

    @Test
    fun aBrowserJoinsAndMessagesOfAnySizeArriveInOrder() {
        for (size in listOf(BluetoothPackets.MIN_PACKET, 185, BluetoothPackets.MAX_PACKET)) {
            val host = host()
            val atHost = LinkedBlockingQueue<Pair<String, TableMessage>>()
            host.onMessage = { from, m -> atHost += from to m }
            val browser = Browser(host, maxPacket = size)
            assertEquals(hostProfile.publicKeyHex, browser.joined.soon())

            waitFor { host.size == 1 }
            val sent = (1..30).map(::card) + big() + card(31)
            sent.forEach(browser::send)
            sent.forEach { assertEquals(browser.profile.publicKeyHex to it, atHost.soon()) }
            sent.forEach { host.send(browser.profile.publicKeyHex, it) }
            sent.forEach { assertEquals(it, browser.received.soon()) }
            assertTrue(browser.largestPacket.get() <= size)
        }
    }

    @Test
    fun aBrowserThatLeavesIsReportedAndCanComeBackToTheSameHostOnly() {
        val host = host()
        val left = LinkedBlockingQueue<String>()
        host.onDisconnected = { left += it }
        val first = Browser(host)
        first.joined.soon()
        waitFor { host.size == 1 }
        first.link.close()
        assertEquals(End.DISCONNECTED, first.hostEnd.soon())
        assertEquals(first.profile.publicKeyHex, left.soon())

        assertEquals(hostProfile.publicKeyHex, Browser(host, first.profile, expectedHost = hostProfile.publicKeyHex).joined.soon())
        val impostor = Browser(host(Ed25519.createProfile("Host")), first.profile, expectedHost = hostProfile.publicKeyHex)
        impostor.failed.soon()
        assertEquals(End.HANDSHAKE_FAILED, impostor.hostEnd.soon())
        assertFalse(impostor.joined.isDone)
    }

    @Test
    fun phonesAndBrowsersShareTheTablesPlaces() {
        val host = host(maxPeers = 1)
        val first = Browser(host)
        first.joined.soon()
        waitFor { host.size == 1 }
        assertEquals(End.REFUSED, Browser(host).hostEnd.soon())
    }

    @Test
    fun aSignatureMadeForAnotherConnectionIsRefused() {
        val browser = Browser(host(), domain = "LAN")
        browser.failed.soon()
        assertEquals(End.HANDSHAKE_FAILED, browser.hostEnd.soon())
    }

    @Test
    fun aLostOrChangedPacketEndsTheConnection() {
        val target = java.util.concurrent.atomic.AtomicBoolean(false)
        val damages = listOf<(ByteArray) -> ByteArray?>(
            { if (target.getAndSet(false)) null else it },
            { p -> if (target.getAndSet(false)) p.copyOf().also { it[p.size - 1] = (it[p.size - 1] + 1).toByte() } else p }
        )
        for (damage in damages) {
            val host = host()
            val browser = Browser(host, damage = damage)
            browser.joined.soon()
            waitFor { host.size == 1 }
            host.send(browser.profile.publicKeyHex, card(1))
            assertEquals(card(1), browser.received.soon())
            target.set(true)
            host.send(browser.profile.publicKeyHex, card(2))
            host.send(browser.profile.publicKeyHex, card(3))
            browser.failed.soon()
            assertEquals(End.DISCONNECTED, browser.hostEnd.soon())
            assertTrue(browser.received.isEmpty())
        }
    }

    @Test
    fun theHubNoticesALostPacketToo() {
        val closed = CompletableFuture<Unit>()
        val link = PacketLink({ 100 }, { true }, { closed.complete(Unit) })
        val packets = PacketSplitter().split(ByteArray(300) { it.toByte() }, 100)
        link.receive(packets[0])
        assertArrayEquals(ByteArray(99) { it.toByte() }, ByteArray(99).also { link.input.read(it) })
        link.receive(packets[2])
        closed.soon()
        assertEquals(-1, link.input.read())
    }
}
