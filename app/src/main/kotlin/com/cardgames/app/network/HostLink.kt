package com.cardgames.app.network

/** A guest's connection straight to its host (same Wi-Fi, Bluetooth, USB or Nearby), which can be lost for good. */
interface HostLink {
    /** Runs [listener] once this device has lost its host and stopped trying to get back; at once if it already has. */
    fun setLostListener(listener: () -> Unit)
}

/** Remembers that a [HostLink] is lost, so a listener that comes late still hears it. */
internal class LostSignal {
    private var lost = false
    private var listener: () -> Unit = {}

    fun listen(next: () -> Unit) {
        val already = synchronized(this) { listener = next; lost }
        if (already) next()
    }

    fun lost() {
        val tell = synchronized(this) { if (lost) return; lost = true; listener }
        tell()
    }

    fun reset() = synchronized(this) { lost = false }
}

/**
 * Which connection each Player with a proven key is on. A phone that lost its connection can be back on a
 * new one before the old one is known to be gone, so a Player's newest connection takes over.
 */
internal class ProvenPlayers {
    private val playerOn = HashMap<String, String>()
    private val connectionOf = HashMap<String, String>()

    /** [taken] is false when [bind] refused; [replaced] is the Player's older connection, to be closed. */
    data class Bound(val taken: Boolean, val replaced: String? = null)

    /** Puts [playerId] on [connection]. A connection stays with the Player who first proved a key on it. */
    fun bind(connection: String, playerId: String): Bound = synchronized(this) {
        playerOn[connection]?.let { return Bound(taken = it == playerId) }
        val older = connectionOf.put(playerId, connection)
        if (older != null) playerOn.remove(older)
        playerOn[connection] = playerId
        Bound(taken = true, replaced = older)
    }

    /** Forgets [connection]. Returns the Player who was on it, or null if nobody was, or they moved on. */
    fun remove(connection: String): String? = synchronized(this) {
        playerOn.remove(connection)?.also { connectionOf.remove(it) }
    }

    fun playerOn(connection: String): String? = synchronized(this) { playerOn[connection] }

    fun connectionOf(playerId: String): String? = synchronized(this) { connectionOf[playerId] }

    fun players(): Set<String> = synchronized(this) { connectionOf.keys.toSet() }

    fun connections(): List<String> = synchronized(this) { connectionOf.values.toList() }

    fun clear() = synchronized(this) {
        playerOn.clear()
        connectionOf.clear()
    }
}

/** A host's address as the join form takes it. IPv6 goes in brackets, to tell its colons from the port's. */
internal fun hostAndPort(host: String, port: Int): String = if (':' in host) "[$host]:$port" else "$host:$port"

private val HOST_AND_PORT = Regex("""^([0-9]{1,3}(?:\.[0-9]{1,3}){3}|\[[^]\s]+])(?::([0-9]{2,5}))?$""")

/** The host and port (if given) in what [hostAndPort] writes or a Player types; null when it is no address. */
internal fun readHostAndPort(text: String): Pair<String, Int?>? =
    HOST_AND_PORT.matchEntire(text)?.let { it.groupValues[1].removeSurrounding("[", "]") to it.groupValues[2].toIntOrNull() }
