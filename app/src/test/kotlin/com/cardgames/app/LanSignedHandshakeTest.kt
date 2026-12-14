package com.cardgames.app

import com.cardgames.app.network.LanFrameCrypto
import com.cardgames.app.network.LanSignedHandshake
import com.cardgames.app.network.PeerChannelCrypto
import com.cardgames.core.crypto.Ed25519
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class LanSignedHandshakeTest {

    private fun runTcpPair(
        serverTask: (DataInputStream, DataOutputStream) -> Any?,
        clientTask: (DataInputStream, DataOutputStream) -> Any?
    ): Pair<Any?, Any?> {
        val pool = Executors.newFixedThreadPool(2)
        ServerSocket(0, 2, InetAddress.getLoopbackAddress()).use { server ->
            val serverFuture = pool.submit<Any?> {
                server.accept().use { sock ->
                    sock.soTimeout = 5_000
                    serverTask(DataInputStream(sock.getInputStream()), DataOutputStream(sock.getOutputStream()))
                }
            }
            val clientFuture = pool.submit<Any?> {
                Socket(InetAddress.getLoopbackAddress(), server.localPort).use { sock ->
                    sock.soTimeout = 5_000
                    clientTask(DataInputStream(sock.getInputStream()), DataOutputStream(sock.getOutputStream()))
                }
            }
            try {
                return serverFuture.get(10, TimeUnit.SECONDS) to clientFuture.get(10, TimeUnit.SECONDS)
            } finally {
                pool.shutdownNow()
            }
        }
    }

    /** Drains the server's greeting and waits for the server to reject & close the socket. */
    private fun drainServerGreetingAndAwaitClose(inp: DataInputStream) {
        runCatching {
            val hIdLen = inp.readInt()
            if (hIdLen in 1..512) inp.readFully(ByteArray(hIdLen))
            val hPubLen = inp.readInt()
            if (hPubLen in 1..1024) inp.readFully(ByteArray(hPubLen))
            // Block until server closes the connection after rejecting the handshake.
            while (inp.read() != -1) {}
        }
    }

    @Test
    fun validEd25519PeersCompleteSignedHandshakeAndExchangeEncryptedFrames() {
        val host = Ed25519.createProfile("Host")
        val guest = Ed25519.createProfile("Guest")

        val (hostResAny, guestResAny) = runTcpPair(
            serverTask = { inp, out ->
                LanSignedHandshake.perform(inp, out, host.publicKeyHex, host.privateKeyHex)
            },
            clientTask = { inp, out ->
                LanSignedHandshake.perform(
                    inp,
                    out,
                    guest.publicKeyHex,
                    guest.privateKeyHex,
                    expectedRemotePeerId = host.publicKeyHex
                )
            }
        )

        val hostRes = hostResAny as? LanSignedHandshake.Result
        val guestRes = guestResAny as? LanSignedHandshake.Result
        assertNotNull("Host handshake should succeed for authenticated Ed25519 peer", hostRes)
        assertNotNull("Guest handshake should succeed for authenticated Ed25519 host", guestRes)
        assertEquals(guest.publicKeyHex, hostRes!!.remotePeerId)
        assertEquals(host.publicKeyHex, guestRes!!.remotePeerId)
        assertArrayEquals(hostRes.sharedKey.encoded, guestRes.sharedKey.encoded)
        assertEquals(hostRes.safetyCode, guestRes.safetyCode)
        assertTrue("Safety code must be XXX-XXX", Regex("^\\d{3}-\\d{3}$").matches(hostRes.safetyCode))

        val payload = "secret-lan-table-move".toByteArray(Charsets.UTF_8)
        val sealed = LanFrameCrypto.sealFrame(hostRes.sharedKey, host.publicKeyHex, 1L, payload)
        assertArrayEquals(payload, LanFrameCrypto.openFrame(guestRes.sharedKey, host.publicKeyHex, 1L, sealed))
    }

    @Test
    fun rejectsNonEd25519PeerIdWithoutSignatureDowngradeAttack() {
        val host = Ed25519.createProfile("Host")
        val attackerKp = PeerChannelCrypto.generateEphemeralKeyPair()
        val attackerPub = PeerChannelCrypto.encodePublicKey(attackerKp)

        val (hostRes, _) = runTcpPair(
            serverTask = { inp, out ->
                LanSignedHandshake.perform(inp, out, host.publicKeyHex, host.privateKeyHex)
            },
            clientTask = { inp, out ->
                // CWE-322 downgrade: non-Ed25519 peerId with unsigned ephemeral ECDH key.
                val fakeId = "attacker-mitm".toByteArray(Charsets.UTF_8)
                val unsignedPub = attackerPub.toByteArray(Charsets.UTF_8)
                out.writeInt(fakeId.size)
                out.write(fakeId)
                out.writeInt(unsignedPub.size)
                out.write(unsignedPub)
                out.flush()
                drainServerGreetingAndAwaitClose(inp)
                null
            }
        )
        assertNull("Non-Ed25519 peer without signature must be rejected", hostRes)
    }

    @Test
    fun rejectsValidHexPeerIdWithoutSignature() {
        val host = Ed25519.createProfile("Host")
        val guest = Ed25519.createProfile("Guest")
        val guestPub = PeerChannelCrypto.encodePublicKey(PeerChannelCrypto.generateEphemeralKeyPair())

        val (hostRes, _) = runTcpPair(
            serverTask = { inp, out ->
                LanSignedHandshake.perform(inp, out, host.publicKeyHex, host.privateKeyHex)
            },
            clientTask = { inp, out ->
                val idBytes = guest.publicKeyHex.toByteArray(Charsets.UTF_8)
                val unsignedPub = guestPub.toByteArray(Charsets.UTF_8)
                out.writeInt(idBytes.size)
                out.write(idBytes)
                out.writeInt(unsignedPub.size)
                out.write(unsignedPub)
                out.flush()
                drainServerGreetingAndAwaitClose(inp)
                null
            }
        )
        assertNull("Unsigned ephemeral key must be rejected even with a valid 64-hex Ed25519 peerId", hostRes)
    }

    @Test
    fun rejectsForgedSignatureFromDifferentEd25519Key() {
        val host = Ed25519.createProfile("Host")
        val victim = Ed25519.createProfile("Victim")
        val eve = Ed25519.createProfile("Eve")
        val evePub = PeerChannelCrypto.encodePublicKey(PeerChannelCrypto.generateEphemeralKeyPair())
        val forgedSig = PeerChannelCrypto.signKeyExchange(
            roomCode = "LAN",
            senderPeerId = victim.publicKeyHex,
            targetPeerId = "LAN",
            senderEphemeralPubEncoded = evePub,
            senderPrivateKeyHex = eve.privateKeyHex
        )!!

        val (hostRes, _) = runTcpPair(
            serverTask = { inp, out ->
                LanSignedHandshake.perform(inp, out, host.publicKeyHex, host.privateKeyHex)
            },
            clientTask = { inp, out ->
                val idBytes = victim.publicKeyHex.toByteArray(Charsets.UTF_8)
                val pubWire = "$evePub|$forgedSig".toByteArray(Charsets.UTF_8)
                out.writeInt(idBytes.size)
                out.write(idBytes)
                out.writeInt(pubWire.size)
                out.write(pubWire)
                out.flush()
                drainServerGreetingAndAwaitClose(inp)
                null
            }
        )
        assertNull("Forged signature signed by another Ed25519 key must be rejected", hostRes)
    }

    @Test
    fun rejectsTamperedEphemeralPublicKeyAfterSigning() {
        val host = Ed25519.createProfile("Host")
        val guest = Ed25519.createProfile("Guest")
        val signedPub = PeerChannelCrypto.encodePublicKey(PeerChannelCrypto.generateEphemeralKeyPair())
        val swappedPub = PeerChannelCrypto.encodePublicKey(PeerChannelCrypto.generateEphemeralKeyPair())
        val sig = PeerChannelCrypto.signKeyExchange(
            roomCode = "LAN",
            senderPeerId = guest.publicKeyHex,
            targetPeerId = "LAN",
            senderEphemeralPubEncoded = signedPub,
            senderPrivateKeyHex = guest.privateKeyHex
        )!!

        val (hostRes, _) = runTcpPair(
            serverTask = { inp, out ->
                LanSignedHandshake.perform(inp, out, host.publicKeyHex, host.privateKeyHex)
            },
            clientTask = { inp, out ->
                val idBytes = guest.publicKeyHex.toByteArray(Charsets.UTF_8)
                val tamperedWire = "$swappedPub|$sig".toByteArray(Charsets.UTF_8)
                out.writeInt(idBytes.size)
                out.write(idBytes)
                out.writeInt(tamperedWire.size)
                out.write(tamperedWire)
                out.flush()
                drainServerGreetingAndAwaitClose(inp)
                null
            }
        )
        assertNull("Swapped ephemeral public key must fail Ed25519 verification", hostRes)
    }

    @Test
    fun rejectsDifferentAuthenticatedPeerWhenExpectedHostPeerIdIsPinned() {
        val realHost = Ed25519.createProfile("RealHost")
        val impostorHost = Ed25519.createProfile("Impostor")
        val guest = Ed25519.createProfile("Guest")

        val (impostorRes, guestRes) = runTcpPair(
            serverTask = { inp, out ->
                // Client closes socket upon rejecting the mismatched pinned peerId, causing IOException on server read.
                runCatching {
                    LanSignedHandshake.perform(inp, out, impostorHost.publicKeyHex, impostorHost.privateKeyHex)
                }.getOrNull()
            },
            clientTask = { inp, out ->
                // Client reconnects expecting the pinned realHost Ed25519 identity.
                LanSignedHandshake.perform(
                    inp,
                    out,
                    guest.publicKeyHex,
                    guest.privateKeyHex,
                    expectedRemotePeerId = realHost.publicKeyHex
                )
            }
        )
        assertNull("Client with pinned host Ed25519 key must reject impostor with different key", guestRes)
        assertNull("Impostor must not complete key confirmation after client rejects", impostorRes)
    }

    @Test
    fun rejectsReplayedSignedGreetingWithoutEphemeralPrivateKey() {
        val host = Ed25519.createProfile("Host")
        val guest = Ed25519.createProfile("Guest")
        val replayedPub = PeerChannelCrypto.encodePublicKey(PeerChannelCrypto.generateEphemeralKeyPair())
        val validSig = PeerChannelCrypto.signKeyExchange(
            roomCode = "LAN",
            senderPeerId = guest.publicKeyHex,
            targetPeerId = "LAN",
            senderEphemeralPubEncoded = replayedPub,
            senderPrivateKeyHex = guest.privateKeyHex
        )!!

        val (hostRes, _) = runTcpPair(
            serverTask = { inp, out ->
                LanSignedHandshake.perform(inp, out, host.publicKeyHex, host.privateKeyHex)
            },
            clientTask = { inp, out ->
                val idBytes = guest.publicKeyHex.toByteArray(Charsets.UTF_8)
                val pubWire = "$replayedPub|$validSig".toByteArray(Charsets.UTF_8)
                out.writeInt(idBytes.size)
                out.write(idBytes)
                out.writeInt(pubWire.size)
                out.write(pubWire)
                out.flush()
                // Read host greeting and key-confirmation frame, then send bogus confirmation (no ephemeral private key).
                val hIdLen = inp.readInt()
                inp.readFully(ByteArray(hIdLen))
                val hPubLen = inp.readInt()
                inp.readFully(ByteArray(hPubLen))
                val hConfLen = inp.readInt()
                inp.readFully(ByteArray(hConfLen))
                val bogusConfirm = ByteArray(48) { 0x5A }
                out.writeInt(bogusConfirm.size)
                out.write(bogusConfirm)
                out.flush()
                runCatching { while (inp.read() != -1) {} }
                null
            }
        )
        assertNull("Replayed signed greeting without valid key confirmation must be rejected", hostRes)
    }

    @Test
    fun rejectsSelfReflectionOfOwnPeerIdAndKey() {
        val host = Ed25519.createProfile("Host")

        val (hostRes, _) = runTcpPair(
            serverTask = { inp, out ->
                LanSignedHandshake.perform(inp, out, host.publicKeyHex, host.privateKeyHex)
            },
            clientTask = { inp, out ->
                // Echo host's own greeting back verbatim and wait for host to close.
                val hIdLen = inp.readInt()
                val hId = ByteArray(hIdLen)
                inp.readFully(hId)
                val hPubLen = inp.readInt()
                val hPub = ByteArray(hPubLen)
                inp.readFully(hPub)
                out.writeInt(hId.size)
                out.write(hId)
                out.writeInt(hPub.size)
                out.write(hPub)
                out.flush()
                runCatching { while (inp.read() != -1) {} }
                null
            }
        )
        assertNull("Reflected self-identity greeting must be rejected", hostRes)
    }

    @Test
    fun rejectsInvalidOrMismatchedLocalIdentityBeforeWritingBytes() {
        val alice = Ed25519.createProfile("Alice")
        val bob = Ed25519.createProfile("Bob")

        assertTrue(LanSignedHandshake.validateLocalIdentity(alice.publicKeyHex, alice.privateKeyHex))
        assertFalse(LanSignedHandshake.validateLocalIdentity(alice.publicKeyHex, ""))
        assertFalse(LanSignedHandshake.validateLocalIdentity(alice.publicKeyHex, bob.privateKeyHex))
        assertFalse(LanSignedHandshake.validateLocalIdentity(alice.publicKeyHex.uppercase(), alice.privateKeyHex))
        assertFalse(LanSignedHandshake.validateLocalIdentity("not-an-ed25519-key", alice.privateKeyHex))

        val outBytes = ByteArrayOutputStream()
        val res = LanSignedHandshake.perform(
            input = DataInputStream(ByteArrayInputStream(ByteArray(0))),
            output = DataOutputStream(outBytes),
            localPeerId = alice.publicKeyHex,
            localPrivateKeyHex = bob.privateKeyHex
        )
        assertNull("Mismatched local identity must fail before handshake", res)
        assertEquals("No wire bytes may be written when local identity is invalid", 0, outBytes.size())
    }
}
