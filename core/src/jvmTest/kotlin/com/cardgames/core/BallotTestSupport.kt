package com.cardgames.core

import com.cardgames.core.model.PlayerProfile
import com.cardgames.core.protocol.HouseRuleAuth
import com.cardgames.core.protocol.TableMessage

/** A vote signed by [voter] over the digest of the proposal it answers, as another device would send it. */
internal fun signedVote(
    voter: PlayerProfile,
    matchId: String,
    proposerPeerId: String,
    proposalId: String,
    key: String,
    value: String,
    approve: Boolean = true,
    revision: Int = 1
): TableMessage.HouseRuleVote {
    val digest = HouseRuleAuth.proposalDigestHex(matchId, proposerPeerId, proposalId, key, value)
    return TableMessage.HouseRuleVote(
        proposalId,
        voter.publicKeyHex,
        approve,
        signatureHex = HouseRuleAuth.signVote(voter, proposalId, approve, digest, revision),
        proposalDigestHex = digest,
        revision = revision
    )
}
