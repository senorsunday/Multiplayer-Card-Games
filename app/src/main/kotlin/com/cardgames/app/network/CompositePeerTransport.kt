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
class CompositePeerTransport(override val localPeerId: String) : PeerTransport, SafetyCodeSource {
    private val members = ConcurrentHashMap<TransportChannelKind, PeerTransport>()
    private val heardOn = ConcurrentHashMap<String, TransportChannelKind>()
    /**
     * Seated Players' admitted connections. A pinned key is heard and reached only on its own member:
     * another member claiming the same key (a greeting proves nothing on some links, such as USB) can't
     * move for that Seat or draw its private view.
     */
    private val pinned = ConcurrentHashMap<String, TransportChannelKind>()
    /** Members whose guests only reach the Hub. */
    private val starMembers = ConcurrentHashMap.newKeySet<TransportChannelKind>()

    /** Guards route changes and disconnect decisions together. */
    private val routeLock = Any()

    @Volatile private var messageListener: (String, TableMessage) -> Unit = { _, _ -> }
    @Volatile private var onPeerDisconnected: (String) -> Unit = {}
    @Volatile private var onReconnected: () -> Unit = {}
    @Volatile private var safetyCodesListener: () -> Unit = {}
    @Volatile private var linkListener: (RelayLinkState) -> Unit = {}
    @Volatile private var refusalListener: (String) -> Unit = {}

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
            // A Seat's placeholder is not anyone's key: a link claiming one is never heard.
            if (MixedSeatHub.isPlaceholderPeerId(from)) return@setMessageListener
            if (from.isNotBlank()) {
                var moved = false
                val admitted = synchronized(routeLock) {
                    val pin = pinned[from]
                    (pin == null || pin == kind).also { if (it) moved = heardOn.put(from, kind) != kind }
                }
                if (!admitted) return@setMessageListener
                if (moved) safetyCodesListener()
            }
            messageListener(from, msg)
        }
        member.setConnectionLifecycleListener(
            onPeerDisconnected = { peer ->
                if (members[kind] !== member || !member.confirmDeparture(peer)) return@setConnectionLifecycleListener
                // Route changes and this decision happen under one lock, so a message that just moved the
                // peer to another member can't be undone by the old link closing.
                val gone = synchronized(routeLock) {
                    val lastKind = heardOn[peer]
                    // A peer that moved to another member already speaks there; ignore the old link closing.
                    if (lastKind != null && lastKind != kind) return@synchronized false
                    // A pinned Player reaches the Hub only on its own connection: losing it is a drop.
                    if (pinned[peer] == kind) {
                        heardOn.remove(peer)
                        return@synchronized true
                    }
                    val stillReached = members.entries.firstOrNull { (k, m) -> k != kind && peer in m.connectedPeerIds() }?.key
                    if (stillReached != null) {
                        heardOn[peer] = stillReached
                        false
                    } else {
                        heardOn.remove(peer)
                        true
                    }
                }
                safetyCodesListener()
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
        (member as? SafetyCodeSource)?.setSafetyCodesListener { if (members[kind] === member) safetyCodesListener() }
        if (member is RemoteRelayTransport) {
            member.setLinkListener { link -> if (members[kind] === member) linkListener(link) }
            member.setRefusalListener { error -> if (members[kind] === member) refusalListener(error) }
            // A new room takes the place of one that was lost.
            if (previous !== member) linkListener(RelayLinkState.UP)
        }
        safetyCodesListener()
        return previous?.takeIf { it !== member }
    }

    fun removeMember(kind: TransportChannelKind): PeerTransport? {
        val removed = members.remove(kind) ?: return null
        if (removed is RemoteRelayTransport) linkListener(RelayLinkState.UP)
        starMembers -= kind
        heardOn.entries.removeIf { it.value == kind }
        safetyCodesListener()
        return removed
    }

    fun member(kind: TransportChannelKind): PeerTransport? = members[kind]

    /** Ties [peerId] to [kind], the connection its Seat admitted it on, until [unpinRoute]. */
    fun pinRoute(peerId: String, kind: TransportChannelKind) {
        if (peerId.isBlank()) return
        synchronized(routeLock) {
            pinned[peerId] = kind
            heardOn[peerId] = kind
        }
        safetyCodesListener()
    }

    /**
     * The table is back in its lobby, or a new Match starts: the last Match's Seats no longer tie anyone
     * to a connection. A route a pin forced is forgotten too, so each key is reached where it speaks next.
     */
    fun clearPins() {
        synchronized(routeLock) {
            for ((peer, kind) in pinned) heardOn.remove(peer, kind)
            pinned.clear()
        }
        safetyCodesListener()
    }

    /** [peerId]'s Seat moved on or was handed on: it may be admitted on another connection again. */
    fun unpinRoute(peerId: String) {
        synchronized(routeLock) { pinned.remove(peerId) }
        safetyCodesListener()
    }

    /**
     * Whether [peerId] has a live route right now. A disconnect reported for a peer that is routed
     * again was overtaken by a newer link (its greeting got in first) and is stale.
     */
    fun isRouted(peerId: String): Boolean = synchronized(routeLock) {
        heardOn[peerId]?.let { members.containsKey(it) } == true
    }

    fun memberKinds(): Set<TransportChannelKind> = members.keys.toSet()

    /** The member [peerId] is reachable on, if any. */
    fun kindOf(peerId: String): TransportChannelKind? {
        // Nothing is sent to a placeholder, even if some link claims that name.
        if (MixedSeatHub.isPlaceholderPeerId(peerId)) return null
        pinned[peerId]?.let { return it.takeIf { k -> members.containsKey(k) } }
        return heardOn[peerId]?.takeIf { members.containsKey(it) }
            ?: members.entries.firstOrNull { peerId in it.value.connectedPeerIds() }?.key
    }

    /** Each device's code comes from the connection it plays on, so it matches the one that device shows. */
    override fun safetyCodes(): Map<String, String> = members.entries.flatMap { (kind, member) ->
        (member as? SafetyCodeSource)?.safetyCodes().orEmpty().filterKeys { kindOf(it) == kind }.toList()
    }.toMap()

    override fun setSafetyCodesListener(listener: () -> Unit) {
        safetyCodesListener = listener
    }

    /** Tells [listener] how the link to the relay is doing, when one of the members is a relay room. */
    fun setLinkListener(listener: (RelayLinkState) -> Unit) {
        linkListener = listener
    }

    /** Tells [listener] why the relay refused a message, when one of the members is a relay room. */
    fun setRefusalListener(listener: (String) -> Unit) {
        refusalListener = listener
    }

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

    override val guestsReachOnlyHost: Boolean get() = true

    override fun roomMemberIds(): Set<String> = members.values.flatMapTo(linkedSetOf()) { it.roomMemberIds() }

    override fun connectedPeerIds(): Set<String> = members.values.flatMapTo(linkedSetOf()) { it.connectedPeerIds() }

    override fun setConnectionLifecycleListener(onPeerDisconnected: (peerId: String) -> Unit, onReconnected: () -> Unit) {
        this.onPeerDisconnected = onPeerDisconnected
        this.onReconnected = onReconnected
    }
}
