package com.cardgames.app.network

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.multiplayer.TvParty
import com.cardgames.core.multiplayer.TvPartyLink
import com.cardgames.core.protocol.HostHandoffAuth
import com.cardgames.core.protocol.TableMessage

/**
 * Runs [TvParty] for the Android TV app over two relay connections: the party room it opens, and the
 * table it watches (docs/adr/0004). The transport reconnects by itself after a short drop; this class
 * steps in only when it gives up.
 *
 * Call everything here on one thread. [post] brings the transport's callbacks onto it.
 */
class RelayTvLink(
    private val settings: NetworkSettings,
    private val post: (() -> Unit) -> Unit,
    private val nowMs: () -> Long,
    onChange: () -> Unit
) : TvPartyLink {
    /** A key of its own, so a phone app signed in on the same device is never mistaken for the TV. */
    private val profile = Ed25519.createProfile("TV")
    val party = TvParty(this, onChange)
    private var room: Connection? = null
    private var table: Connection? = null

    override fun openRoom() {
        room?.close()
        val c = Connection()
        room = c
        c.transport.setMessageListener { peerId, message ->
            c.whileOpen { party.onPhoneMessage(peerId, message, nowMs()) }
        }
        // Reports phones that left, but not the TV's own drops: it can't tell then who is still there.
        c.transport.setConnectionLifecycleListener(
            onPeerDisconnected = { peerId -> c.whileOpen { party.onPhoneDisconnected(peerId, nowMs()) } },
            onReconnected = {}
        )
        c.transport.createRoomViaSignaling(
            starTopology = true,
            maxPeers = TvParty.MAX_PLAYERS + 1,
            onRoomCreated = { code ->
                c.whileOpen {
                    c.joined = true
                    party.onRoomOpen(code, nowMs())
                }
            },
            onError = { error -> c.whileOpen { if (endsConnection(error, c.joined)) party.onRoomFailed(error, nowMs()) } }
        )
    }

    override fun send(peerId: String, message: TableMessage) {
        room?.transport?.sendToPeer(peerId, message)
    }

    override fun watchTable(roomCode: String) {
        table?.close()
        val c = Connection()
        table = c
        val hub = HubFollower(roomCode)
        fun greet(peerId: String) = party.greetings(roomCode, profile.publicKeyHex, profile.displayName)
            .forEach { c.transport.sendToPeer(peerId, it) }
        c.transport.setMessageListener { peerId, message ->
            c.whileOpen {
                if (message is TableMessage.HostMigration) {
                    if (hub.follow(peerId, message, c.transport.roomMemberIds(), matchStarted = party.table != null)) greet(hub.peerId)
                } else if (peerId == hub.peerId) {
                    party.onTableMessage(message)
                }
            }
        }
        // Everyone reached is greeted: after a drop, only the new Hub itself can say that the table moved.
        c.transport.setConnectionListener { peerId, connected ->
            c.whileOpen {
                if (connected) greet(peerId) else if (peerId == hub.peerId) party.onTableHostLost()
            }
        }
        c.transport.joinRoomViaSignaling(
            roomCode = roomCode,
            onJoined = { _, hostId, _ ->
                c.whileOpen {
                    c.joined = true
                    hub.peerId = hostId
                }
            },
            onError = { error -> c.whileOpen { if (endsConnection(error, c.joined)) party.onTableFailed(error, nowMs()) } }
        )
    }

    override fun stopWatching() {
        table?.close()
        table = null
    }

    fun close() {
        stopWatching()
        room?.close()
        room = null
    }

    private inner class Connection {
        val transport = RemoteRelayTransport(profile.publicKeyHex, settings, localPrivateKeyHex = profile.privateKeyHex)
        var joined = false
        private var closed = false

        fun close() {
            closed = true
            transport.closeAll()
        }

        /** Runs [block] on the caller's thread, unless this connection has been replaced by then. */
        fun whileOpen(block: () -> Unit) = post { if (!closed) block() }
    }

    internal companion object {
        /** The answers after which the transport stops trying to get back into a room. */
        private val PERMANENT = listOf("not found", "expired", "hostToken", "room full")

        /** Whether [error] ends a connection, rather than being one the transport already retries. */
        fun endsConnection(error: String, joined: Boolean): Boolean = when {
            !joined || error.startsWith("Lost connection") -> true
            error.startsWith("Relay reconnect failed") -> PERMANENT.any { error.contains(it, ignoreCase = true) }
            else -> false
        }
    }
}

/** Which peer in [roomCode] is the table's Hub, as it is handed on. Only the Hub's views are shown. */
internal class HubFollower(private val roomCode: String, var peerId: String = "") {
    private var term = 0

    /**
     * Takes the Hub's own word or its signed handoff. In a lobby whose Host has left, also takes the word
     * of whoever the others chose. Returns true if the Hub is now someone else.
     */
    fun follow(from: String, message: TableMessage.HostMigration, members: Set<String>, matchStarted: Boolean): Boolean {
        val next = message.newHostPeerId
        if (message.term <= term || message.term.toLong() > term.toLong() + MAX_TERM_JUMP) return false
        val signed = message.grantedByPeerId == peerId && HostHandoffAuth.verify(message, roomCode)
        val inLobby = !matchStarted && (from == peerId || (from == next && peerId !in members))
        if (!signed && !inLobby) return false
        term = message.term
        if (next == peerId) return false
        peerId = next
        return true
    }

    private companion object {
        const val MAX_TERM_JUMP = 1024
    }
}
