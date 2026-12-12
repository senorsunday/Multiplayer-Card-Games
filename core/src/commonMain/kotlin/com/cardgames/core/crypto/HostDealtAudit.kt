package com.cardgames.core.crypto

import com.cardgames.core.platform.constantTimeEquals
import com.cardgames.core.platform.SecureRandom
import com.cardgames.core.model.PlayerProfile

/**
 * Host-Dealt Star-Arbiter commitment, real-time race resolution, and post-Deal audit.
 * Used automatically for Real-Time reflex games and tables exceeding 10 players.
 */
data class HostDealCommitment(
    val dealId: String,
    val hostPublicKeyHex: String,
    val deckHashHex: String,
    val signatureHex: String
)

data class HostDealAuditReveal(
    val dealId: String,
    val deckOrder: List<Int>,
    val dealNonceHex: String,
    val signatureHex: String
)

data class RaceClaim(
    val dealId: String,
    val raceId: String,
    val peerId: String,
    val clientTimestampMs: Long,
    val signatureHex: String
)

data class RaceVerdict(
    val dealId: String,
    val raceId: String,
    val winnerPeerId: String,
    val hostSequence: Long,
    val hostPublicKeyHex: String,
    val hostSignatureHex: String
)

object HostDealtAudit {
    private fun signWithSeedZeroed(payload: ByteArray, privateKeyHex: String): String {
        val seed = privateKeyHex.hexToBytes()
        return try {
            Ed25519.sign(payload, seed).toHex()
        } finally {
            seed.fill(0)
        }
    }

    fun createCommitment(
        hostProfile: PlayerProfile,
        dealId: String,
        deckOrder: List<Int>,
        rng: SecureRandom = SecureRandom()
    ): Pair<HostDealCommitment, HostDealAuditReveal> {
        // Snapshot the order so later mutation of the caller's list cannot desync the reveal from the hash.
        val deckSnapshot = deckOrder.toList()
        // Never sign a deck the verifier would reject.
        require(deckSnapshot.isNotEmpty() && deckSnapshot.size <= 1024) { "Deck must hold 1–1024 cards" }
        require(deckSnapshot.none { it < 0 }) { "Card IDs must be non-negative" }
        require(deckSnapshot.toSet().size == deckSnapshot.size) { "Card IDs must be unique" }
        val nonce = ByteArray(16).also { rng.nextBytes(it) }.toHex()
        val deckHash = computeDeckHash(dealId, deckSnapshot, nonce)
        val commitPayload = "HOST-COMMIT:$dealId:${hostProfile.publicKeyHex}:$deckHash".encodeToByteArray()
        val commitSig = signWithSeedZeroed(commitPayload, hostProfile.privateKeyHex)

        val revealPayload = "HOST-AUDIT:$dealId:${hostProfile.publicKeyHex}:$deckHash:$nonce".encodeToByteArray()
        val revealSig = signWithSeedZeroed(revealPayload, hostProfile.privateKeyHex)

        return HostDealCommitment(dealId, hostProfile.publicKeyHex, deckHash, commitSig) to
            HostDealAuditReveal(dealId, deckSnapshot, nonce, revealSig)
    }

    fun verifyCommitment(commitment: HostDealCommitment): Boolean = runCatching {
        val payload = "HOST-COMMIT:${commitment.dealId}:${commitment.hostPublicKeyHex}:${commitment.deckHashHex}"
            .encodeToByteArray()
        Ed25519.verify(payload, commitment.signatureHex.hexToBytes(), commitment.hostPublicKeyHex.hexToBytes())
    }.getOrDefault(false)

    private val HEX_32_REGEX = Regex("^[0-9a-f]{32}$")

    /**
     * Post-Deal verification: checks that the revealed deck permutation is duplicate-free,
     * matches the expected card set (when supplied or `0 until deckOrder.size`), matches the
     * pre-Deal signed commitment, AND matches every observed card slot played or revealed during the Deal.
     */
    fun verifyPostDealAudit(
        commitment: HostDealCommitment,
        auditReveal: HostDealAuditReveal,
        observedSlotCardIds: Map<Int, Int>,
        expectedCardIds: Collection<Int>? = null
    ): Boolean = runCatching {
        if (commitment.dealId != auditReveal.dealId) return false
        if (!HEX_32_REGEX.matches(auditReveal.dealNonceHex)) return false
        if (auditReveal.deckOrder.isEmpty() || auditReveal.deckOrder.size > 1024) return false
        if (auditReveal.deckOrder.any { it < 0 }) return false
        val revealedSet = auditReveal.deckOrder.toSet()
        if (revealedSet.size != auditReveal.deckOrder.size) return false
        if (expectedCardIds != null) {
            val expectedSet = expectedCardIds.toSet()
            if (auditReveal.deckOrder.size != expectedCardIds.size || revealedSet != expectedSet) return false
        } else if (revealedSet != (0 until auditReveal.deckOrder.size).toSet()) {
            // Documented default card set: 0 until deckOrder.size.
            return false
        }
        if (!verifyCommitment(commitment)) return false
        val expectedHash = computeDeckHash(auditReveal.dealId, auditReveal.deckOrder, auditReveal.dealNonceHex)
        if (!constantTimeEquals(
                expectedHash.encodeToByteArray(),
                commitment.deckHashHex.encodeToByteArray()
            )
        ) return false

        val revealPayload = "HOST-AUDIT:${auditReveal.dealId}:${commitment.hostPublicKeyHex}:$expectedHash:${auditReveal.dealNonceHex}"
            .encodeToByteArray()
        if (!Ed25519.verify(revealPayload, auditReveal.signatureHex.hexToBytes(), commitment.hostPublicKeyHex.hexToBytes())) {
            return false
        }

        for ((slotIdx, observedCardId) in observedSlotCardIds) {
            if (slotIdx !in auditReveal.deckOrder.indices) return false
            if (auditReveal.deckOrder[slotIdx] != observedCardId) return false
        }
        true
    }.getOrDefault(false)

    fun signRaceClaim(profile: PlayerProfile, dealId: String, raceId: String, clientTimestampMs: Long): RaceClaim {
        val payload = "RACE-CLAIM:$dealId:$raceId:${profile.publicKeyHex}:$clientTimestampMs".encodeToByteArray()
        val sig = signWithSeedZeroed(payload, profile.privateKeyHex)
        return RaceClaim(dealId, raceId, profile.publicKeyHex, clientTimestampMs, sig)
    }

    fun verifyRaceClaim(claim: RaceClaim): Boolean = runCatching {
        val payload = "RACE-CLAIM:${claim.dealId}:${claim.raceId}:${claim.peerId}:${claim.clientTimestampMs}"
            .encodeToByteArray()
        Ed25519.verify(payload, claim.signatureHex.hexToBytes(), claim.peerId.hexToBytes())
    }.getOrDefault(false)

    fun arbitrateRace(
        hostProfile: PlayerProfile,
        dealId: String,
        raceId: String,
        arrivalOrderedClaims: List<RaceClaim>,
        hostSequence: Long
    ): RaceVerdict? {
        val validWinner = arrivalOrderedClaims.firstOrNull {
            it.dealId == dealId && it.raceId == raceId && verifyRaceClaim(it)
        } ?: return null
        val payload = "RACE-VERDICT:$dealId:$raceId:${validWinner.peerId}:$hostSequence".encodeToByteArray()
        val sig = signWithSeedZeroed(payload, hostProfile.privateKeyHex)
        return RaceVerdict(dealId, raceId, validWinner.peerId, hostSequence, hostProfile.publicKeyHex, sig)
    }

    fun verifyRaceVerdict(verdict: RaceVerdict): Boolean = runCatching {
        val payload = "RACE-VERDICT:${verdict.dealId}:${verdict.raceId}:${verdict.winnerPeerId}:${verdict.hostSequence}"
            .encodeToByteArray()
        Ed25519.verify(payload, verdict.hostSignatureHex.hexToBytes(), verdict.hostPublicKeyHex.hexToBytes())
    }.getOrDefault(false)

    private fun computeDeckHash(dealId: String, deckOrder: List<Int>, nonceHex: String): String =
        sha256Hex("MCG-HOST-DECK-v1:$dealId:${deckOrder.joinToString(",")}:$nonceHex")
}
