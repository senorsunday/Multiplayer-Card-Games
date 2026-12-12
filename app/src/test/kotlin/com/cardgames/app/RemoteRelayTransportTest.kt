package com.cardgames.app

import com.cardgames.app.network.DirectPeerLink
import com.cardgames.app.network.NetworkSettings
import com.cardgames.app.network.PeerChannelCrypto
import com.cardgames.app.network.RemoteRelayTransport
import com.cardgames.core.protocol.TableMessage
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class RemoteRelayTransportTest {

    @Test
    fun peerChannelCryptoDerivesSymmetricKeyAndAuthenticatesCiphertext() {
        val kpA = PeerChannelCrypto.generateEphemeralKeyPair()
        val kpB = PeerChannelCrypto.generateEphemeralKeyPair()

        val keyAB = PeerChannelCrypto.deriveSharedAesKey(
            kpA.private,
            PeerChannelCrypto.encodePublicKey(kpB),
            "peer-alpha",
            "peer-beta"
        )
        val keyBA = PeerChannelCrypto.deriveSharedAesKey(
            kpB.private,
            PeerChannelCrypto.encodePublicKey(kpA),
            "peer-beta",
            "peer-alpha"
        )
        assertArrayEquals(keyAB.encoded, keyBA.encoded)

        val aad = "MCG-TEST-AAD".toByteArray()
        val plaintext = "Encrypted card deal payload".toByteArray()
        val encrypted = PeerChannelCrypto.encrypt(keyAB, plaintext, aad)
        assertArrayEquals(plaintext, PeerChannelCrypto.decrypt(keyBA, encrypted, aad))

        // Tampering with ciphertext or AAD must fail authentication
        val tampered = encrypted.copyOf()
        tampered[tampered.lastIndex] = (tampered[tampered.lastIndex].toInt() xor 0xFF).toByte()
        assertThrows(Exception::class.java) {
            PeerChannelCrypto.decrypt(keyBA, tampered, aad)
        }
    }

    @Test
    fun directPeerLinkConnectsOverLoopbackAndExchangesEncryptedTableMessages() {
        val kpHost = PeerChannelCrypto.generateEphemeralKeyPair()
        val kpGuest = PeerChannelCrypto.generateEphemeralKeyPair()

        val hostConnected = CountDownLatch(1)
        val guestConnected = CountDownLatch(1)
        val hostReceived = AtomicReference<TableMessage?>()
        val guestReceived = AtomicReference<TableMessage?>()
        val hostMsgLatch = CountDownLatch(1)
        val guestMsgLatch = CountDownLatch(1)

        val hostLink = DirectPeerLink(
            localPeerId = "peer-host",
            localKeyPair = kpHost,
            stunUrls = emptyList(),
            onPeerConnected = { if (it == "peer-guest") hostConnected.countDown() },
            onPeerDisconnected = {},
            onMessage = { _, msg ->
                hostReceived.set(msg)
                hostMsgLatch.countDown()
            }
        )
        val guestLink = DirectPeerLink(
            localPeerId = "peer-guest",
            localKeyPair = kpGuest,
            stunUrls = emptyList(),
            onPeerConnected = { if (it == "peer-host") guestConnected.countDown() },
            onPeerDisconnected = {},
            onMessage = { _, msg ->
                guestReceived.set(msg)
                guestMsgLatch.countDown()
            }
        )

        try {
            val offerRef = AtomicReference<String>()
            val offerLatch = CountDownLatch(1)
            hostLink.createOfferToken("pending-guest") { token ->
                offerRef.set(token)
                offerLatch.countDown()
            }
            assertTrue("Offer token timed out", offerLatch.await(5, TimeUnit.SECONDS))
            val offerToken = offerRef.get()
            assertTrue(offerToken.startsWith("MCG2:"))

            val answerRef = AtomicReference<String>()
            val answerPeerRef = AtomicReference<String>()
            val answerLatch = CountDownLatch(1)
            guestLink.acceptOfferAndCreateAnswerToken(offerToken) { answer, remoteId ->
                answerPeerRef.set(remoteId)
                answerRef.set(answer)
                answerLatch.countDown()
            }
            assertTrue("Answer token timed out", answerLatch.await(5, TimeUnit.SECONDS))
            assertEquals("peer-host", answerPeerRef.get())

            hostLink.completeHandshake("pending-guest", answerRef.get())

            assertTrue("Host failed to connect", hostConnected.await(5, TimeUnit.SECONDS))
            assertTrue("Guest failed to connect", guestConnected.await(5, TimeUnit.SECONDS))

            val hello = TableMessage.PeerHello("ABC123", "peer-guest", "GuestPlayer")
            assertTrue(guestLink.sendToPeer("peer-host", com.cardgames.app.network.WireCodec.encode(hello)))
            assertTrue("Host did not receive message", hostMsgLatch.await(5, TimeUnit.SECONDS))
            assertEquals(hello, hostReceived.get())

            val move = TableMessage.SeatMove("m-1", 1, 0, "PLAY:0:42")
            assertTrue(hostLink.sendToPeer("peer-guest", com.cardgames.app.network.WireCodec.encode(move)))
            assertTrue("Guest did not receive message", guestMsgLatch.await(5, TimeUnit.SECONDS))
            assertEquals(move, guestReceived.get())
        } finally {
            hostLink.closeAll()
            guestLink.closeAll()
        }
    }

    @Test
    fun networkSettingsDerivesIceServersUrlAndTransportHandlesLegacyTokenError() {
        val settings = NetworkSettings(signalingServerUrl = "wss://relay.example.org/ws")
        assertEquals("https://relay.example.org/ice-servers", settings.iceServersEndpointUrl())

        val transport = RemoteRelayTransport("peer-local", settings)
        try {
            assertEquals("https://relay.example.org/ice-servers", transport.iceServersEndpointUrl())
            assertTrue(transport.connectedPeerIds().isEmpty())
            assertThrows(IllegalStateException::class.java) {
                transport.acceptZeroServerOfferAndCreateAnswerToken("MCG-SDP1:legacy") { _, _ -> }
            }
        } finally {
            transport.closeAll()
        }
    }
}
