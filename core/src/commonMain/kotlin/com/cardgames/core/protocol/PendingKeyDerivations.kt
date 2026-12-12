package com.cardgames.core.protocol

/**
 * Key derivations in flight, per peer, and the frames that peer sent before its key was ready.
 * Each derivation gets a generation, and only the latest one for a peer may settle it: a callback
 * from an older derivation (the peer left and rejoined meanwhile) leaves the newer one's state alone.
 */
class PendingKeyDerivations<F>(private val maxFrames: Int, private val ttlMs: Double) {
    private var nextGeneration = 0L
    private val inFlight = HashMap<String, Long>()
    private val early = HashMap<String, MutableList<Pair<F, Double>>>()

    /** Starts a derivation for [peer]; pass the generation back to [finish]. */
    fun start(peer: String): Long {
        val generation = ++nextGeneration
        inFlight[peer] = generation
        return generation
    }

    fun isDeriving(peer: String): Boolean = peer in inFlight

    /** Holds [frame] for a peer whose key is still being derived. False when it was not held. */
    fun hold(peer: String, frame: F, nowMs: Double): Boolean {
        if (peer !in inFlight) return false
        val queue = early.getOrPut(peer) { mutableListOf() }
        if (queue.size >= maxFrames) return false
        queue += frame to nowMs
        return true
    }

    /**
     * Ends derivation [generation] for [peer]. Returns the frames held for it that are still fresh,
     * or null when a newer derivation (or [forget]) superseded it, which keeps that one's frames.
     */
    fun finish(peer: String, generation: Long, nowMs: Double): List<F>? {
        if (inFlight[peer] != generation) return null
        inFlight.remove(peer)
        return early.remove(peer)?.filter { nowMs - it.second <= ttlMs }?.map { it.first }.orEmpty()
    }

    /** The peer left: its derivation and held frames are dropped. */
    fun forget(peer: String) {
        inFlight.remove(peer)
        early.remove(peer)
    }

    fun clear() {
        inFlight.clear()
        early.clear()
    }
}
