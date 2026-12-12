package com.cardgames.app.network

import com.cardgames.core.protocol.PeerTransport
import com.cardgames.core.protocol.TableMessage
import java.util.concurrent.ConcurrentHashMap

/**
 * One [PeerTransport] made of several live member transports running at once, so a Hub can seat one
 * Player over Same Wi-Fi, another over Nearby and a third over a relay room code in the same Match.
 *
 * - A message to one peer goes out on the member that peer was last heard on (or that lists it as
 *   connected).
 * - A broadcast goes out on every member.
 * - The Hub doesn't pass moves on: each Guest learns them from its next Seat View. (A peer on
 *   Nearby can't reach a peer on the relay, and on a star member (Wi-Fi, USB, Nearby, a star relay
 *   room) guests only reach the Hub.)
 *
 * Members can be added or removed mid-Match when a Player switches connection.
 */
class CompositePeerTransport(override val localPeerId: String) : PeerTransport {
    private val members = ConcurrentHashMap<TransportChannelKind, PeerTransport>()
    private val heardOn = ConcurrentHashMap<String, TransportChannelKind>()
    /** Members whose guests only reach the Hub. */
    private val starMembers = ConcurrentHashMap.newKeySet<TransportChannelKind>()

    /** Guards route changes and disconnect decisions together. */
    private val routeLock = Any()

    @Volatile private var messageListener: (String, TableMessage) -> Unit = { _, _ -> }
    @Volatile private var onPeerDisconnected: (String) -> Unit = {}
    @Volatile private var onReconnected: () -> Unit = {}

    /**
     * Adds (or replaces) the member for [kind]. A replaced member is returned so the caller can stop it.
     * [star] says the member's guests reach only the Hub (true for every local radio; a relay room
     * is star only when hosted that way).
     */
    fun addMember(
        kind: TransportChannelKind,
        member: PeerTransport,
        star: Boolean = kind != TransportChannelKind.INTERNET_WEBRTC
    ): PeerTransport? {
        if (star) starMembers += kind else starMembers -= kind
        val previous = members.put(kind, member)
        member.setMessageListener { from, msg ->
            if (members[kind] !== member) return@setMessageListener
            if (from.isNotBlank()) synchronized(routeLock) { heardOn[from] = kind }
            messageListener(from, msg)
        }
        member.setConnectionLifecycleListener(
            onPeerDisconnected = { peer ->
                if (members[kind] !== member) return@setConnectionLifecycleListener
                // Route changes and this decision happen under one lock, so a message that just moved the
                // peer to another member can't be undone by the old link closing.
                val gone = synchronized(routeLock) {
                    val lastKind = heardOn[peer]
                    // A peer that moved to another member already speaks there; ignore the old link closing.
                    if (lastKind != null && lastKind != kind) return@synchronized false
                    val stillReached = members.entries.firstOrNull { (k, m) -> k != kind && peer in m.connectedPeerIds() }?.key
                    if (stillReached != null) {
                        heardOn[peer] = stillReached
                        false
                    } else {
                        heardOn.remove(peer)
                        true
                    }
                }
                if (gone) onPeerDisconnected(peer)
            },
            onReconnected = {
                if (members[kind] !== member) return@setConnectionLifecycleListener
                onReconnected()
            }
        )
        if (previous != null && previous !== member) {
            heardOn.entries.removeIf { it.value == kind }
        }
        return previous?.takeIf { it !== member }
    }

    fun removeMember(kind: TransportChannelKind): PeerTransport? {
        val removed = members.remove(kind) ?: return null
        starMembers -= kind
        heardOn.entries.removeIf { it.value == kind }
        return removed
    }

    fun member(kind: TransportChannelKind): PeerTransport? = members[kind]

    /**
     * Whether [peerId] has a live route right now. A disconnect reported for a peer that is routed
     * again was overtaken by a newer link (its greeting got in first) and is stale.
     */
    fun isRouted(peerId: String): Boolean = synchronized(routeLock) {
        heardOn[peerId]?.let { members.containsKey(it) } == true
    }

    fun memberKinds(): Set<TransportChannelKind> = members.keys.toSet()

    /** The member [peerId] is reachable on, if any. */
    fun kindOf(peerId: String): TransportChannelKind? =
        heardOn[peerId]?.takeIf { members.containsKey(it) }
            ?: members.entries.firstOrNull { peerId in it.value.connectedPeerIds() }?.key

    override fun sendToPeer(targetPeerId: String, message: TableMessage) {
        val kind = kindOf(targetPeerId) ?: return
        members[kind]?.sendToPeer(targetPeerId, message)
    }

    override fun broadcast(message: TableMessage) {
        for (member in members.values) member.broadcast(message)
    }

    override fun setMessageListener(listener: (fromPeerId: String, message: TableMessage) -> Unit) {
        messageListener = listener
    }

    override fun connectedPeerIds(): Set<String> = members.values.flatMapTo(linkedSetOf()) { it.connectedPeerIds() }

    override fun setConnectionLifecycleListener(onPeerDisconnected: (peerId: String) -> Unit, onReconnected: () -> Unit) {
        this.onPeerDisconnected = onPeerDisconnected
        this.onReconnected = onReconnected
    }
}
