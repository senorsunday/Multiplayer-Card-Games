package com.cardgames.core

import com.cardgames.core.crypto.*
import org.junit.Assert.*
import org.junit.Test

class Ed25519LadderReviewFixesTest {

    @Test
    fun ladderSigningMatchesRfc8032TestVectorOne() {
        val seed = "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60".hexToBytes()
        val expectedPublic = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
        val expectedSignature = "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e065" +
            "224901555fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        assertEquals(expectedPublic, Ed25519.derivePublicKey(seed).toHex())
        val signature = Ed25519.sign(ByteArray(0), seed)
        assertEquals(expectedSignature, signature.toHex())
        assertTrue(Ed25519.verify(ByteArray(0), signature, expectedPublic.hexToBytes()))
    }

    /** signaling-server/server_rejoin_test.go checks the same proof, so that the two sides can't drift apart. */
    @Test
    fun aRelayPlaceProofIsWhatTheRelayExpects() {
        val seed = "9d61b19deffd5a60ba844af492ec2cc44449c5697b326919703bac031cae7f60"
        val peerId = "d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a"
        val proof = "526ab877fb316c0564bebe704a6835a0eb9b27496c2993f2f552a02ed6bbd18b" +
            "4e8bdd7ecb9d60fdfaea23ebbd37f23036dc3b54fd6dbaca95e96ace73558304"
        assertEquals(proof, RelayPlaceProof.create("ABC234", peerId, seed))
        assertNotEquals(RelayPlaceProof.create("ABC234", peerId, seed), RelayPlaceProof.create("ABC235", peerId, seed))
        assertNull(RelayPlaceProof.create("ABC234", peerId, null))
        assertNull(RelayPlaceProof.create("ABC234", peerId, "no key"))
    }
}
