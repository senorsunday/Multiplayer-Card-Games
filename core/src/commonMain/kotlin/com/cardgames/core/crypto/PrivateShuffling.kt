package com.cardgames.core.crypto

import com.cardgames.core.platform.Digests
import com.cardgames.core.platform.constantTimeEquals
import com.cardgames.core.platform.SecureRandom
import com.cardgames.core.platform.bigIntegerOf
import com.cardgames.core.platform.BigInteger
import com.cardgames.core.platform.randomBigInteger
import com.cardgames.core.model.PlayerProfile

/**
 * Private Shuffling cryptographic primitives for card games.
 *
 * Uses commutative exponentiation over the prime-order quadratic-residue subgroup QR_p
 * of the RFC 2409 1024-bit MODP safe prime (p = 2q + 1), supporting:
 *  - Joint multi-peer shuffle & per-slot locking (2..10 peers)
 *  - Private draws (no other peer can decrypt the drawn card)
 *  - Public Reveals (Flop/Turn/River, table pool, turned-up trump, played trick)
 *  - Private Card Passing (Hearts pass, President/Scum card tax: keys sent solely to recipient)
 *  - Unshown Folded Hands (folded Poker slots never publish keys)
 *  - Voluntary Resignation undrawn-slot key release
 *  - Ed25519-signed Commit-Reveal for simultaneous hidden bids/choices
 */
object CardCryptoGroup {
    val P: BigInteger = BigInteger(
        "FFFFFFFFFFFFFFFFC90FDAA22168C234C4C6628B80DC1CD1" +
            "29024E088A67CC74020BBEA63B139B22514A08798E3404DD" +
            "EF9519B3CD3A431B302B0A6DF25F14374FE1356D6D51C245" +
            "E485B576625E7EC6F44C42E9A637ED6B0BFF5CB6F406B7ED" +
            "EE386BFB5A899FA5AE9F24117C4B1FE649286651ECE65381" +
            "FFFFFFFFFFFFFFFF",
        16
    )

    val Q: BigInteger = P.subtract(bigIntegerOf(1)).shiftRight(1)

    private val TWO: BigInteger = bigIntegerOf(2)

    fun mapCardIdToGroupElement(dealId: String, cardId: Int): BigInteger {
        val digest = Digests.sha256("MCG-CARD-v1:$dealId:$cardId".encodeToByteArray())
        val h = BigInteger(1, digest).mod(P.subtract(TWO)).add(TWO)
        return h.multiply(h).mod(P)
    }

    fun randomExponent(rng: SecureRandom = SecureRandom()): BigInteger {
        while (true) {
            val candidate = randomBigInteger(256, rng)
            if (candidate >= TWO && candidate < Q) return candidate
        }
    }

    fun isValidGroupElement(element: BigInteger): Boolean =
        element >= TWO && element < P.subtract(bigIntegerOf(1)) && element.modPow(Q, P) == bigIntegerOf(1)

    fun isValidExponent(exponent: BigInteger): Boolean =
        exponent >= TWO && exponent < Q

    fun encrypt(element: BigInteger, exponent: BigInteger): BigInteger = element.modPow(exponent, P)

    fun invertExponent(exponent: BigInteger): BigInteger = exponent.modInverse(Q)
}

class PrivateShufflingPeer(
    val peerId: String,
    val dealId: String,
    val totalCards: Int,
    private val rng: SecureRandom = SecureRandom()
) {
    private val cardIdToElement: Map<Int, BigInteger> =
        (0 until totalCards).associateWith { CardCryptoGroup.mapCardIdToGroupElement(dealId, it) }
    private val elementToCardId: Map<BigInteger, Int> =
        cardIdToElement.entries.associate { (id, elem) -> elem to id }

    private var activeDeckExponent: BigInteger? = null
    private val perSlotExponents: MutableMap<Int, BigInteger> = HashMap()
    private val foldedPrivateSlots: MutableSet<Int> = HashSet()

    fun initialPlaintextDeck(): List<BigInteger> = (0 until totalCards).map { cardIdToElement.getValue(it) }

    fun shuffleAndEncryptDeck(deck: List<BigInteger>): List<BigInteger> {
        require(deck.all { CardCryptoGroup.isValidGroupElement(it) }) {
            "Deck contains invalid ciphertext outside prime-order subgroup QR_p"
        }
        val d = CardCryptoGroup.randomExponent(rng)
        activeDeckExponent = d
        val encrypted = deck.map { CardCryptoGroup.encrypt(it, d) }.toMutableList()
        for (i in encrypted.size - 1 downTo 1) {
            val j = rng.nextInt(i + 1)
            val tmp = encrypted[i]
            encrypted[i] = encrypted[j]
            encrypted[j] = tmp
        }
        return encrypted
    }

    fun applyPerSlotKeys(deck: List<BigInteger>, slotIndices: List<Int> = deck.indices.toList()): List<BigInteger> {
        require(deck.all { CardCryptoGroup.isValidGroupElement(it) }) {
            "Deck contains invalid ciphertext outside prime-order subgroup QR_p"
        }
        require(slotIndices.size == deck.size) { "Need exactly one slot ID per ciphertext (${deck.size}), got ${slotIndices.size}" }
        require(slotIndices.toSet().size == slotIndices.size) { "Slot IDs must be distinct" }
        val d = requireNotNull(activeDeckExponent) { "Call shuffleAndEncryptDeck before applyPerSlotKeys" }
        val dInv = CardCryptoGroup.invertExponent(d)
        activeDeckExponent = null
        return deck.mapIndexed { idx, ciphertext ->
            val slotId = slotIndices[idx]
            val s = CardCryptoGroup.randomExponent(rng)
            perSlotExponents[slotId] = s
            val combined = dInv.multiply(s).mod(CardCryptoGroup.Q)
            CardCryptoGroup.encrypt(ciphertext, combined)
        }
    }

    /**
     * Marks a slot as folded/unshown so this peer will refuse to leak its key publicly.
     */
    fun markSlotFoldedSecret(slotId: Int) {
        foldedPrivateSlots += slotId
    }

    fun isSlotFoldedSecret(slotId: Int): Boolean = slotId in foldedPrivateSlots

    /**
     * Releases s_{peer, slot}^-1 mod Q for a draw, public reveal, or private pass.
     * Refuses to publish a folded own-hand key publicly.
     */
    fun releaseDecryptionKeyForSlot(slotId: Int, allowFolded: Boolean = false): BigInteger {
        if (!allowFolded && slotId in foldedPrivateSlots) {
            error("Refusing to release decryption key for folded private slot $slotId")
        }
        val s = requireNotNull(perSlotExponents[slotId]) { "No key held for slot $slotId" }
        return CardCryptoGroup.invertExponent(s)
    }

    fun releaseAllUndrawnKeys(undrawnSlotIds: Collection<Int>): Map<Int, BigInteger> =
        undrawnSlotIds.associateWith { releaseDecryptionKeyForSlot(it) }

    /**
     * Decrypts a slot owned by this peer (from private draw or private card pass)
     * using all other peers' released inverse keys plus this peer's own private key.
     */
    fun decryptOwnSlot(
        slotId: Int,
        lockedCiphertext: BigInteger,
        otherPeersKeys: Collection<BigInteger>
    ): Int {
        val ownInv = releaseDecryptionKeyForSlot(slotId, allowFolded = true)
        var combined = ownInv
        for (k in otherPeersKeys) combined = combined.multiply(k).mod(CardCryptoGroup.Q)
        val elem = CardCryptoGroup.encrypt(lockedCiphertext, combined)
        return requireNotNull(elementToCardId[elem]) { "Decryption failed for slot $slotId" }
    }

    /**
     * Recovers a publicly revealed card (community card, table pool, played trick, showdown)
     * when ALL participating peers have published their inverse keys for [slotId].
     */
    fun decryptPublicSlot(
        lockedCiphertext: BigInteger,
        allPeersKeys: Collection<BigInteger>
    ): Int? {
        var combined = bigIntegerOf(1)
        for (k in allPeersKeys) combined = combined.multiply(k).mod(CardCryptoGroup.Q)
        val elem = CardCryptoGroup.encrypt(lockedCiphertext, combined)
        return elementToCardId[elem]
    }
}

/**
 * Ed25519-signed Commit-Reveal for simultaneous hidden bids and pass selections.
 */
data class SignedCommit(
    val dealId: String,
    val phaseId: String,
    val peerId: String,
    val commitHashHex: String,
    val signatureHex: String
)

data class SignedReveal(
    val dealId: String,
    val phaseId: String,
    val peerId: String,
    val choice: String,
    val nonceHex: String,
    val signatureHex: String
)

object CommitReveal {
    fun createCommit(
        profile: PlayerProfile,
        dealId: String,
        phaseId: String,
        choice: String,
        rng: SecureRandom = SecureRandom()
    ): Pair<SignedCommit, SignedReveal> {
        val nonceBytes = ByteArray(16)
        rng.nextBytes(nonceBytes)
        val nonceHex = nonceBytes.toHex()
        val commitHash = sha256Hex("MCG-COMMIT-v1:$dealId:$phaseId:${profile.publicKeyHex}:$choice:$nonceHex")
        val commitPayload = "COMMIT:$dealId:$phaseId:${profile.publicKeyHex}:$commitHash".encodeToByteArray()
        val revealPayload = "REVEAL:$dealId:$phaseId:${profile.publicKeyHex}:$choice:$nonceHex".encodeToByteArray()
        val seed = profile.privateKeyHex.hexToBytes()
        val (commitSig, revealSig) = try {
            Ed25519.sign(commitPayload, seed).toHex() to Ed25519.sign(revealPayload, seed).toHex()
        } finally {
            seed.fill(0)
        }

        val commit = SignedCommit(dealId, phaseId, profile.publicKeyHex, commitHash, commitSig)
        val reveal = SignedReveal(dealId, phaseId, profile.publicKeyHex, choice, nonceHex, revealSig)
        return commit to reveal
    }

    fun verifyCommitSignature(commit: SignedCommit): Boolean = runCatching {
        val payload = "COMMIT:${commit.dealId}:${commit.phaseId}:${commit.peerId}:${commit.commitHashHex}"
            .encodeToByteArray()
        Ed25519.verify(payload, commit.signatureHex.hexToBytes(), commit.peerId.hexToBytes())
    }.getOrDefault(false)

    private val HEX_32_REGEX = Regex("^[0-9a-f]{32}$")

    fun verifyRevealAgainstCommit(commit: SignedCommit, reveal: SignedReveal): Boolean = runCatching {
        if (commit.dealId != reveal.dealId || commit.phaseId != reveal.phaseId || commit.peerId != reveal.peerId) {
            return false
        }
        if (!HEX_32_REGEX.matches(reveal.nonceHex)) {
            return false
        }
        val revealPayload = "REVEAL:${reveal.dealId}:${reveal.phaseId}:${reveal.peerId}:${reveal.choice}:${reveal.nonceHex}"
            .encodeToByteArray()
        if (!Ed25519.verify(revealPayload, reveal.signatureHex.hexToBytes(), reveal.peerId.hexToBytes())) {
            return false
        }
        val expectedHash = sha256Hex("MCG-COMMIT-v1:${reveal.dealId}:${reveal.phaseId}:${reveal.peerId}:${reveal.choice}:${reveal.nonceHex}")
        constantTimeEquals(
            expectedHash.encodeToByteArray(),
            commit.commitHashHex.encodeToByteArray()
        )
    }.getOrDefault(false)
}
