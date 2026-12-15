package com.cardgames.app.network

// Platform-free, shared with the web build (:web compiles this file).

/** Tracks an in-flight Drop-In between-deal house-rule proposal and peer votes (Issue #55). */
data class ActiveRuleProposal(
    val proposalId: String,
    val key: String,
    val value: String,
    val proposedByPeerId: String,
    val proposedByName: String,
    val votes: Map<String, Boolean> = emptyMap(),
    val approved: Boolean? = null,
    val matchId: String = "",
    val digestHex: String = "",
    val voteRevisions: Map<String, Int> = emptyMap()
)
