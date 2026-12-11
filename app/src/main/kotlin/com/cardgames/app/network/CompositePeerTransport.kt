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
 * - [forwardToOtherMembers] lets the Hub pass a peer's move on to every other Player: a peer on
 *   Nearby can't reach a peer on the relay, and on a star member (Wi-Fi, USB, Nearby, a star relay
 *   room) guests only reach the Hub.
 *
 * Members can be added or removed mid-Match when a Player switches connection.
 */
class CompositePeerTransport(override val localPeerId: String) : PeerTransport {
    private val members = ConcurrentHashMap<TransportChannelKind, PeerTransport>()
    private val heardOn = ConcurrentHashMap<String, TransportChannelKind>()
    /** Members whose guests only reach the Hub, so the Hub passes moves between them too. */
    private val starMembers = ConcurrentHashMap.newKeySet<TransportChannelKind>()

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
            if (from.isNotBlank()) heardOn[from] = kind
            messageListener(from, msg)
        }
        member.setConnectionLifecycleListener(
            onPeerDisconnected = { peer ->
                if (members[kind] !== member) return@setConnectionLifecycleListener
                // A peer that moved to another member already speaks there; ignore the old link closing.
                val lastKind = heardOn[peer]
                if (lastKind != null && lastKind != kind) return@setConnectionLifecycleListener
                heardOn.remove(peer)
                onPeerDisconnected(peer)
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

    /**
     * Passes [message] from [fromPeerId] on to every other peer that didn't get it directly: all of
     * the other members, plus the sender's own member when that member is a star. On a mesh member
     * the other guests already have it.
     */
    fun forwardToOtherMembers(fromPeerId: String, message: TableMessage) {
        val source = kindOf(fromPeerId)
        for ((kind, member) in members) {
            when {
                kind != source -> member.broadcast(message)
                kind in starMembers -> member.connectedPeerIds()
                    .filter { it != fromPeerId && it != localPeerId }
                    .forEach { member.sendToPeer(it, message) }
            }
        }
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
