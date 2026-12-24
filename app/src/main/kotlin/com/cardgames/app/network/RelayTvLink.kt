package com.cardgames.app.network

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.multiplayer.TvParty
import com.cardgames.core.multiplayer.TvPartyLink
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
        c.transport.setMessageListener { _, message -> c.whileOpen { party.onTableMessage(message) } }
        c.transport.setConnectionListener { hubId, connected ->
            c.whileOpen {
                if (connected) {
                    c.transport.sendToPeer(
                        hubId,
                        TableMessage.PeerHello(roomCode, profile.publicKeyHex, profile.displayName, isSpectator = true)
                    )
                } else {
                    party.onTableHostLost()
                }
            }
        }
        c.transport.joinRoomViaSignaling(
            roomCode = roomCode,
            onJoined = { _, _, _ -> c.whileOpen { c.joined = true } },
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
