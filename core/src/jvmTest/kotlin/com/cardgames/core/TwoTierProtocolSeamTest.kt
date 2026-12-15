package com.cardgames.core

import com.cardgames.core.crypto.*
import com.cardgames.core.deck.DeckSystemIds
import com.cardgames.core.model.*
import com.cardgames.core.protocol.*
import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom

class TwoTierProtocolSeamTest {

    private fun makeSeededRandom(seed: Long): SecureRandom =
        SecureRandom.getInstance("SHA1PRNG").apply { setSeed(seed) }

    @Test
    fun privateShufflingFourPeersWithSpectatorPublicRevealPassingFoldAndCommitReveal() {
        val rng = makeSeededRandom(42L)
        val hub = InMemoryTransportHub(starHostPeerId = null) // Full mesh
        val profiles = (0..3).map { Ed25519.createProfile("Player $it", random = rng) }
        val spectatorProfile = Ed25519.createProfile("Spectator", random = rng)

        val sessions = profiles.map { p ->
            CardTableSession(p, hub.createTransport(p.publicKeyHex), isSpectator = false, rng = rng)
        }
        val spectator = CardTableSession(
            spectatorProfile,
            hub.createTransport(spectatorProfile.publicKeyHex),
            isSpectator = true,
            rng = rng
        )

        val seats = profiles.mapIndexed { idx, p -> Seat(idx, p.publicKeyHex, p.displayName) }
        val ruleset = Ruleset(
            id = "rs-poker",
            familyId = "poker-vying",
            presetId = "texas-holdem",
            displayName = "Texas Hold'em",
            deckSystemId = DeckSystemIds.FRENCH_52,
            matchMode = MatchMode.STRUCTURED
        )

        sessions[0].hostSetupLobby(
            matchId = "match-1",
            ruleset = ruleset,
            playTempo = PlayTempo.TURN_BASED,
            seats = seats,
            spectators = listOf(Spectator(spectatorProfile.publicKeyHex, spectatorProfile.displayName))
        )

        // Automatic Fair-Play Mode for 4 turn-based seats must be PRIVATE_SHUFFLING
        sessions.forEach { assertEquals(FairPlayMode.PRIVATE_SHUFFLING, it.fairPlayMode) }
        assertEquals(FairPlayMode.PRIVATE_SHUFFLING, spectator.fairPlayMode)

        // Joint multi-peer shuffle & per-slot locking over a 16-card mini-deck
        sessions[0].hostStartDeal(dealId = "deal-1", totalCards = 16, cardsPerSeat = 2)

        // Private draw of slot 0 and slot 1 to Seat 0
        for (slot in listOf(0, 1)) {
            sessions.drop(1).forEach { it.releaseSlotPrivatelyTo(slot, profiles[0].publicKeyHex) }
        }
        assertEquals(2, sessions[0].myPrivateHandSlotToCard.size)
        val card0 = sessions[0].myPrivateHandSlotToCard.getValue(0)
        val card1 = sessions[0].myPrivateHandSlotToCard.getValue(1)
        assertNotEquals(card0, card1)
        // Other peers and Spectator MUST NOT have decrypted Seat 0's private cards
        sessions.drop(1).forEach { assertTrue(it.myPrivateHandSlotToCard.isEmpty()) }
        assertTrue(spectator.myPrivateHandSlotToCard.isEmpty())

        // Public reveal of community slot 2 -> ALL peers AND Spectator see the exact same card
        sessions.forEach { it.revealSlotPublicly(2) }
        val communityCard = sessions[0].publicRevealedSlotToCard[2]
        assertNotNull(communityCard)
        sessions.forEach { assertEquals(communityCard, it.publicRevealedSlotToCard[2]) }
        assertEquals(communityCard, spectator.publicRevealedSlotToCard[2])

        // Private Card Passing is disabled with passSlotPrivately (see TwoTierSession); restore this
        // check when it comes back with delivery confirmation.
        // sessions[0].passSlotPrivately(0, profiles[1].publicKeyHex)
        // sessions[2].releaseSlotPrivatelyTo(0, profiles[1].publicKeyHex)
        // sessions[3].releaseSlotPrivatelyTo(0, profiles[1].publicKeyHex)
        // assertEquals(card0, sessions[1].myPrivateHandSlotToCard[0])
        // assertNull(sessions[0].myPrivateHandSlotToCard[0])
        assertTrue(spectator.myPrivateHandSlotToCard.isEmpty())

        // Unshown Folded Hand secrecy: Seat 0 folds slot 1 -> refuses public key release
        sessions[0].foldPrivateSlot(1)
        var refused = false
        try {
            sessions[0].revealSlotPublicly(1)
        } catch (_: IllegalStateException) {
            refused = true
        }
        assertTrue("Folded slot must refuse public key release", refused)

        // Signed Commit-Reveal for simultaneous hidden bids
        val reveals = sessions.mapIndexed { idx, s -> s.submitCommitReveal("bid-round", "BID_${idx + 1}") }
        assertEquals(4, sessions[0].verifiedCommits["bid-round"]?.size)
        reveals.forEachIndexed { idx, rev -> sessions[idx].broadcastReveal(rev) }
        assertEquals(4, sessions[0].verifiedReveals["bid-round"]?.size)
        assertEquals("BID_3", sessions[0].verifiedReveals["bid-round"]?.get(profiles[2].publicKeyHex)?.choice)

        // Tampered reveal must fail Commit-Reveal verification
        val forgedReveal = reveals[0].copy(choice = "BID_99")
        val commit0 = sessions[0].verifiedCommits["bid-round"]!!.getValue(profiles[0].publicKeyHex)
        assertFalse(CommitReveal.verifyRevealAgainstCommit(commit0, forgedReveal))
    }

    @Test
    fun hostDealtStarRelay14PlayersSpectatorPrivacyAndPostDealAudit() {
        val rng = makeSeededRandom(99L)
        val profiles = (0 until 14).map { Ed25519.createProfile("Seat $it", random = rng) }
        val spectatorProfile = Ed25519.createProfile("Watcher", random = rng)

        // Star topology routed through Host (profiles[0]) for >10 players
        val hub = InMemoryTransportHub(starHostPeerId = profiles[0].publicKeyHex)
        // Each device works out the deck size from the synced rules on its own, as an app would.
        val fullPack: (Ruleset, List<Seat>) -> Int? = { _, _ -> 52 }
        val sessions = profiles.map { p ->
            CardTableSession(p, hub.createTransport(p.publicKeyHex), isSpectator = false, rng = rng, deckSizeFor = fullPack)
        }
        val spectator = CardTableSession(
            spectatorProfile,
            hub.createTransport(spectatorProfile.publicKeyHex),
            isSpectator = true,
            rng = rng,
            deckSizeFor = fullPack
        )

        val seats = profiles.mapIndexed { idx, p -> Seat(idx, p.publicKeyHex, p.displayName) }
        val ruleset = Ruleset(
            id = "rs-big-table",
            familyId = "real-time-reflex",
            presetId = "egyptian-ratscrew",
            displayName = "14-Player Party Table",
            deckSystemId = DeckSystemIds.FRENCH_52,
            matchMode = MatchMode.DROP_IN,
            ruleLockEnabled = false
        )

        sessions[0].hostSetupLobby(
            matchId = "match-big",
            ruleset = ruleset,
            playTempo = PlayTempo.TURN_BASED, // Even turn-based >10 players auto-selects HOST_DEALT!
            seats = seats,
            spectators = listOf(Spectator(spectatorProfile.publicKeyHex, spectatorProfile.displayName))
        )

        sessions.forEach { assertEquals(FairPlayMode.HOST_DEALT, it.fairPlayMode) }

        // Deal 3 cards to each of 14 seats (42 cards) + 4 public cards from a 52-card deck
        sessions[0].hostStartDeal(dealId = "deal-big-1", totalCards = 52, cardsPerSeat = 3, publicPoolCount = 4)

        val allDealtCards = mutableSetOf<Int>()
        for (s in sessions) {
            assertEquals(3, s.myPrivateHandSlotToCard.size)
            assertEquals(4, s.publicRevealedSlotToCard.size)
            allDealtCards.addAll(s.myPrivateHandSlotToCard.values)
        }
        assertEquals(42, allDealtCards.size) // Strictly distinct cards across all 14 players

        // Spectator sees public cards only, zero private cards
        assertTrue(spectator.myPrivateHandSlotToCard.isEmpty())
        assertEquals(4, spectator.publicRevealedSlotToCard.size)

        // Post-Deal signed audit passes on every Seat and Spectator that knows the table's deck
        sessions[0].hostPublishPostDealAudit()
        sessions.forEach { assertEquals(true, it.lastAuditPassed) }
        assertEquals(true, spectator.lastAuditPassed)

        // Tampering with deck order fails HostDealtAudit verification
        val (commit, reveal) = HostDealtAudit.createCommitment(profiles[0], "audit-test", listOf(0, 1, 2, 3), rng)
        assertTrue(HostDealtAudit.verifyPostDealAudit(commit, reveal, mapOf(0 to 0, 2 to 2)))
        assertFalse(HostDealtAudit.verifyPostDealAudit(commit, reveal, mapOf(0 to 99)))
    }

    @Test
    fun realTimeRaceArbitrationAndDropInBetweenDealHouseRuleVoting() {
        val rng = makeSeededRandom(123L)
        val pHost = Ed25519.createProfile("Host", random = rng)
        val pGuest = Ed25519.createProfile("Guest", random = rng)

        val hub = InMemoryTransportHub(starHostPeerId = pHost.publicKeyHex)
        val host = CardTableSession(pHost, hub.createTransport(pHost.publicKeyHex), rng = rng)
        val guest = CardTableSession(pGuest, hub.createTransport(pGuest.publicKeyHex), rng = rng)

        val seats = listOf(Seat(0, pHost.publicKeyHex, "Host"), Seat(1, pGuest.publicKeyHex, "Guest"))

        // Structured Match: Rule Lock blocks mid-match House Rule changes
        val structuredRuleset = Ruleset(
            id = "rs-struct",
            familyId = "real-time-reflex",
            presetId = "egyptian-ratscrew",
            displayName = "ERS Structured",
            deckSystemId = DeckSystemIds.FRENCH_52,
            matchMode = MatchMode.STRUCTURED,
            ruleLockEnabled = true
        )
        host.hostSetupLobby("m-struct", structuredRuleset, PlayTempo.REAL_TIME_REFLEX, seats)
        assertEquals(FairPlayMode.HOST_DEALT, host.fairPlayMode)
        assertFalse(host.proposeBetweenDealHouseRule("prop-1", "slapTens", "true"))

        // Drop-In Table: Rule Lock disabled -> unanimous vote updates House Rule across all peers
        val dropInRuleset = structuredRuleset.copy(matchMode = MatchMode.DROP_IN, ruleLockEnabled = false)
        host.hostSetupLobby("m-dropin", dropInRuleset, PlayTempo.REAL_TIME_REFLEX, seats)
        assertTrue(host.proposeBetweenDealHouseRule("prop-2", "slapTens", "true"))
        guest.voteOnHouseRule("prop-2", approve = true)
        assertEquals("true", host.ruleset?.houseRules?.get("slapTens"))
        assertEquals("true", guest.ruleset?.houseRules?.get("slapTens"))

        // Real-Time slap race arbitration: guest arrives first, wins signed verdict
        host.hostStartDeal("deal-rt-1", totalCards = 52, cardsPerSeat = 26)
        guest.submitRealTimeRaceClaim("slap-7", timestampMs = 1005L)
        host.submitRealTimeRaceClaim("slap-7", timestampMs = 1020L)
        val verdict = host.hostFinalizeRace("slap-7")
        assertNotNull(verdict)
        assertEquals(pGuest.publicKeyHex, verdict!!.winnerPeerId)
        assertEquals(pGuest.publicKeyHex, guest.verifiedRaceVerdicts["slap-7"]?.winnerPeerId)

        // Ruleset share code round-trip preserves House Rules & custom tags
        val custom = dropInRuleset.withHouseRule("slapMarriage", "true").copy(customTags = setOf("friday-night", "loud"))
        val code = RulesetCodec.toShareCode(custom)
        assertTrue(code.startsWith("MCG1:"))
        assertEquals(custom, RulesetCodec.fromShareCode(code))
    }

    @Test
    fun cardTableSessionRejectsForgedHostMessagesAndMalformedHexWithoutCrashing() {
        val rng = makeSeededRandom(456L)
        val pHost = Ed25519.createProfile("Host", random = rng)
        val pGuest = Ed25519.createProfile("Guest", random = rng)
        val pEve = Ed25519.createProfile("Eve", random = rng)
        val pSpec = Ed25519.createProfile("Spectator", random = rng)

        val hub = InMemoryTransportHub()
        val hostTransport = hub.createTransport(pHost.publicKeyHex)
        val host = CardTableSession(pHost, hostTransport, rng = rng)
        val guest = CardTableSession(pGuest, hub.createTransport(pGuest.publicKeyHex), rng = rng)
        val eveTransport = hub.createTransport(pEve.publicKeyHex)
        val specTransport = hub.createTransport(pSpec.publicKeyHex)
        val seats = listOf(Seat(0, pHost.publicKeyHex, "Host"), Seat(1, pGuest.publicKeyHex, "Guest"), Seat(2, pEve.publicKeyHex, "Eve"))
        val ruleset = Ruleset(
            id = "rs-sec",
            familyId = "real-time-reflex",
            presetId = "egyptian-ratscrew",
            displayName = "ERS Sec",
            deckSystemId = DeckSystemIds.FRENCH_52,
            matchMode = MatchMode.DROP_IN,
            ruleLockEnabled = false
        )
        host.hostSetupLobby("m-sec", ruleset, PlayTempo.REAL_TIME_REFLEX, seats, spectators = listOf(Spectator(pSpec.publicKeyHex, "Spectator")))
        host.hostStartDeal("deal-1", totalCards = 52, cardsPerSeat = 4)

        val originalCommit = guest.hostCommitment
        val originalHand = guest.myPrivateHandSlotToCard.toMap()

        // 1. Non-host Eve cannot forge HostCommitBroadcast, HostPrivateHandGrant, HostPublicCardReveal, or RaceVerdictBroadcast
        val (forgedCommit, _) = HostDealtAudit.createCommitment(pEve, "deal-forged", (0 until 52).toList(), rng)
        eveTransport.broadcast(TableMessage.HostCommitBroadcast(forgedCommit))
        assertEquals("Guest must reject HostCommitBroadcast from non-host", originalCommit, guest.hostCommitment)

        eveTransport.sendToPeer(pGuest.publicKeyHex, TableMessage.HostPrivateHandGrant("deal-1", pGuest.publicKeyHex, mapOf(99 to 51)))
        assertEquals("Guest must reject HostPrivateHandGrant from non-host", originalHand, guest.myPrivateHandSlotToCard)

        eveTransport.broadcast(TableMessage.HostPublicCardReveal("deal-1", slotId = 40, cardId = 12))
        assertNull("Guest must reject HostPublicCardReveal from non-host", guest.publicRevealedSlotToCard[40])

        val eveClaim = HostDealtAudit.signRaceClaim(pEve, "deal-1", "slap-9", 1000L)
        val forgedVerdict = HostDealtAudit.arbitrateRace(pEve, "deal-1", "slap-9", listOf(eveClaim), 1L)!!
        eveTransport.broadcast(TableMessage.RaceVerdictBroadcast(forgedVerdict))
        assertNull("Guest must reject RaceVerdictBroadcast signed by non-host", guest.verifiedRaceVerdicts["slap-9"])

        // 2. Malformed hex in crypto verifiers and Private Shuffling messages must fail closed without throwing
        assertFalse(HostDealtAudit.verifyCommitment(HostDealCommitment("d", "not-hex!", "abc", "zz")))
        assertFalse(HostDealtAudit.verifyRaceClaim(RaceClaim("d", "r", "zz", 1L, "odd")))
        assertFalse(HostDealtAudit.verifyRaceVerdict(RaceVerdict("d", "r", "w", 1L, "zz", "odd")))
        assertFalse(CommitReveal.verifyCommitSignature(SignedCommit("d", "p", "not-hex!", "h", "bad")))
        eveTransport.sendToPeer(pGuest.publicKeyHex, TableMessage.PrivateSlotKeyShare("deal-1", 0, "NOT_VALID_HEX!"))
        val passesSeenByEve = mutableListOf<TableMessage.ShufflePass>()
        eveTransport.setMessageListener { _, msg -> if (msg is TableMessage.ShufflePass) passesSeenByEve += msg }
        // The malformed pass comes from the right sender (Host) with the step Guest expects, so it
        // gets past the routing checks and reaches the hex parser, which must reject it without throwing.
        hostTransport.sendToPeer(pGuest.publicKeyHex, TableMessage.ShufflePass("deal-2", 1, listOf("ZZZZ")))
        assertEquals("Malformed shuffle pass must leave Guest's deal untouched", originalHand, guest.myPrivateHandSlotToCard)
        assertTrue("Malformed shuffle pass must not be forwarded", passesSeenByEve.isEmpty())
        // Control: the same pass with a well-formed deck is accepted and forwarded to the next participant.
        val validDeck = (0 until 4).map { CardCryptoGroup.mapCardIdToGroupElement("deal-2", it).toString(16) }
        hostTransport.sendToPeer(pGuest.publicKeyHex, TableMessage.ShufflePass("deal-2", 1, validDeck))
        assertTrue("A well-formed pass starts Guest's part of the new deal", guest.myPrivateHandSlotToCard.isEmpty())
        assertEquals(listOf("deal-2" to 2), passesSeenByEve.map { it.dealId to it.stepIndex })
        assertEquals(4, passesSeenByEve.single().deckHex.size)

        // 3. Spectator cannot inject a house-rule vote: with Host's and Guest's approvals and a spectator
        // approval there are as many approvals as seats, but Eve has not voted, so the rule must not apply.
        assertTrue(host.proposeBetweenDealHouseRule("prop-spec", "slapTens", "true"))
        guest.voteOnHouseRule("prop-spec", true)
        specTransport.broadcast(signedVote(pSpec, "m-sec", pHost.publicKeyHex, "prop-spec", "slapTens", "true"))
        assertNull("Spectator vote must not approve house rule", host.ruleset?.houseRules?.get("slapTens"))
        assertNull("Spectator vote must not approve house rule", guest.ruleset?.houseRules?.get("slapTens"))
        // Control: the last seated player's approval completes the vote.
        eveTransport.broadcast(signedVote(pEve, "m-sec", pHost.publicKeyHex, "prop-spec", "slapTens", "true"))
        assertEquals("true", host.ruleset?.houseRules?.get("slapTens"))
        assertEquals("true", guest.ruleset?.houseRules?.get("slapTens"))
        // A spectator rejection cannot veto a proposal every seated player approves.
        assertTrue(host.proposeBetweenDealHouseRule("prop-spec-2", "slapSandwich", "true"))
        specTransport.broadcast(signedVote(pSpec, "m-sec", pHost.publicKeyHex, "prop-spec-2", "slapSandwich", "true", approve = false))
        guest.voteOnHouseRule("prop-spec-2", true)
        eveTransport.broadcast(signedVote(pEve, "m-sec", pHost.publicKeyHex, "prop-spec-2", "slapSandwich", "true"))
        assertEquals("true", host.ruleset?.houseRules?.get("slapSandwich"))
    }

    @Test
    fun round7CryptoRejectsEd25519SmallOrderKeysAndMentalPokerSmallSubgroupElements() {
        // 1. Ed25519 identity point (y = 1, x = 0 -> order 1 torsion point) must be rejected in verify()
        val identityPub = ByteArray(32).apply { this[0] = 0x01 }
        val forgedSig = ByteArray(64).apply { this[0] = 0x01 } // R = identity, s = 0 -> 0*B == O + k*O
        assertFalse(
            "Ed25519 must reject small-order/identity public keys",
            Ed25519.verify("forged".toByteArray(Charsets.UTF_8), forgedSig, identityPub)
        )

        // 2. Mental Poker CardCryptoGroup rejects small-subgroup elements (0, 1, P-1, P) and trivial exponents
        assertFalse(CardCryptoGroup.isValidGroupElement(java.math.BigInteger.ZERO))
        assertFalse(CardCryptoGroup.isValidGroupElement(java.math.BigInteger.ONE))
        assertFalse(CardCryptoGroup.isValidGroupElement(CardCryptoGroup.P.subtract(java.math.BigInteger.ONE)))
        assertFalse(CardCryptoGroup.isValidGroupElement(CardCryptoGroup.P))
        assertFalse(CardCryptoGroup.isValidExponent(java.math.BigInteger.ZERO))
        assertFalse(CardCryptoGroup.isValidExponent(java.math.BigInteger.ONE))
        assertFalse(CardCryptoGroup.isValidExponent(CardCryptoGroup.Q))

        // Honest mapped card elements ARE valid QR_p elements
        val honestElem = CardCryptoGroup.mapCardIdToGroupElement("deal-qr", 0)
        assertTrue(CardCryptoGroup.isValidGroupElement(honestElem))

        // PrivateShufflingPeer rejects a deck poisoned with element = 1
        val peer = PrivateShufflingPeer("peer-1", "deal-qr", totalCards = 4, rng = makeSeededRandom(77L))
        try {
            peer.shuffleAndEncryptDeck(listOf(honestElem, java.math.BigInteger.ONE))
            fail("Expected shuffleAndEncryptDeck to reject element=1 outside QR_p")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        // 3. RulesetCodec rejects OOM deckCopiesOverride and oversized share codes
        val baseRuleset = Ruleset(
            id = "rs-oom",
            familyId = "trick-taking",
            presetId = "spades",
            displayName = "Spades",
            deckSystemId = DeckSystemIds.FRENCH_52,
            deckCopiesOverride = 999_999
        )
        val maliciousShareCode = RulesetCodec.toShareCode(baseRuleset)
        try {
            RulesetCodec.fromShareCode(maliciousShareCode)
            fail("Expected RulesetCodec.fromShareCode to reject deckCopiesOverride=999999")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
        try {
            RulesetCodec.fromShareCode("MCG1:" + "A".repeat(20_000))
            fail("Expected RulesetCodec.fromShareCode to reject >16 KB share code")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test
    fun round16BlocksLiveHostTakeoverDuplicateDecksAndSpectatorProposals() {
        val rng = makeSeededRandom(2026L)
        val pHost = Ed25519.createProfile("Host", random = rng)
        val pGuest = Ed25519.createProfile("Guest", random = rng)
        val pEve = Ed25519.createProfile("Eve", random = rng)
        val pSpec = Ed25519.createProfile("Spectator", random = rng)

        val hub = InMemoryTransportHub()
        val host = CardTableSession(pHost, hub.createTransport(pHost.publicKeyHex), rng = rng)
        val guest = CardTableSession(pGuest, hub.createTransport(pGuest.publicKeyHex), rng = rng)
        val eveTransport = hub.createTransport(pEve.publicKeyHex)
        // Eve is a real seated session, so a private-shuffling deal can run through all three seats.
        val eve = CardTableSession(pEve, eveTransport, rng = rng)
        val specTransport = hub.createTransport(pSpec.publicKeyHex)
        val seats = listOf(Seat(0, pHost.publicKeyHex, "Host"), Seat(1, pGuest.publicKeyHex, "Guest"), Seat(2, pEve.publicKeyHex, "Eve"))
        val ruleset = Ruleset(
            id = "rs-r16",
            familyId = "trick-taking",
            presetId = "spades",
            displayName = "Spades R16",
            deckSystemId = DeckSystemIds.FRENCH_52,
            matchMode = MatchMode.DROP_IN,
            ruleLockEnabled = false
        )
        host.hostSetupLobby("m-r16", ruleset, PlayTempo.TURN_BASED, seats, spectators = listOf(Spectator(pSpec.publicKeyHex, "Spectator")))

        // 1. Seated guest Eve CANNOT hijack Host authority via HostMigration while Host is still connected
        eveTransport.broadcast(TableMessage.HostMigration("m-r16", pEve.publicKeyHex, term = 99))
        assertEquals("Live host must not be hijacked at host", pHost.publicKeyHex, host.hostPeerId)
        assertEquals("Live host must not be hijacked at guest", pHost.publicKeyHex, guest.hostPeerId)

        // 2. Spectator CANNOT inject a HouseRuleProposal
        // Every seated player approves, so the rule would change if the spectator's proposal were accepted.
        // Signed, so it is refused for the spectator's eligibility and not for a missing signature.
        specTransport.broadcast(
            TableMessage.HouseRuleProposal(
                "spec-prop", "jokers", "true", pSpec.publicKeyHex,
                signatureHex = HouseRuleAuth.signProposal(pSpec, "spec-prop", "jokers", "true", matchId = "m-r16"),
                matchId = "m-r16"
            )
        )
        host.voteOnHouseRule("spec-prop", true)
        guest.voteOnHouseRule("spec-prop", true)
        eve.voteOnHouseRule("spec-prop", true)
        listOf(host, guest, eve).forEach {
            assertNull("Spectator house-rule proposal must be ignored", it.ruleset?.houseRules?.get("jokers"))
        }
        // Control: the same proposal from a seated player, with the same approvals, does change the rule.
        assertTrue(guest.proposeBetweenDealHouseRule("guest-prop", "jokers", "true"))
        host.voteOnHouseRule("guest-prop", true)
        eve.voteOnHouseRule("guest-prop", true)
        listOf(host, guest, eve).forEach { assertEquals("true", it.ruleset?.houseRules?.get("jokers")) }

        // 3. HostDealtAudit rejects a deck commitment containing duplicate card IDs
        // (the host can't even sign one; verification also rejects a duplicate deck it receives)
        assertThrows(IllegalArgumentException::class.java) {
            HostDealtAudit.createCommitment(pHost, "deal-dup", listOf(0, 1, 1, 3), rng)
        }

        // 4. During a live private-shuffling deal, forged final LockSlotsPass messages must not replace the locked deck.
        assertEquals(FairPlayMode.PRIVATE_SHUFFLING, guest.fairPlayMode)
        val dealId = "deal-r16"
        val totalCards = 8
        host.hostStartDeal(dealId, totalCards = totalCards, cardsPerSeat = 2)
        val finalStep = 3 // Host, Guest, Eve each lock once; Eve publishes the final deck with step 3.
        val plainDeck = (0 until totalCards).map { CardCryptoGroup.mapCardIdToGroupElement(dealId, it).toString(16) }

        fun revealAndCheck(slot: Int, label: String) {
            listOf(host, guest, eve).forEach { it.revealSlotPublicly(slot) }
            val card = host.publicRevealedSlotToCard[slot]
            assertNotNull("$label: host must decrypt public slot $slot", card)
            assertTrue(card!! in 0 until totalCards)
            assertEquals("$label: guest must decrypt the same card as host", card, guest.publicRevealedSlotToCard[slot])
            assertEquals("$label: eve must decrypt the same card as host", card, eve.publicRevealedSlotToCard[slot])
        }
        revealAndCheck(0, "honest deal")

        // 4a. A spectator cannot publish a final locked deck, even a well-formed one for the active deal.
        specTransport.broadcast(TableMessage.LockSlotsPass(dealId, stepIndex = finalStep, lockedHex = plainDeck))
        revealAndCheck(1, "after spectator LockSlotsPass")

        // 4b. Duplicate ciphertexts are rejected even from the final participant.
        val duplicateDeck = plainDeck.take(totalCards - 1) + plainDeck.first()
        eveTransport.broadcast(TableMessage.LockSlotsPass(dealId, stepIndex = finalStep, lockedHex = duplicateDeck))
        revealAndCheck(2, "after duplicate-ciphertext LockSlotsPass")

        // Spectator key shares cannot poison public reveals either.
        specTransport.broadcast(TableMessage.PublicSlotKeyReveal(dealId, 4, CardCryptoGroup.randomExponent(rng).toString(16)))
        assertNull(guest.publicRevealedSlotToCard[4])

        // Control: the same well-formed deck from the final participant IS taken as the locked deck,
        // so later reveals no longer decrypt to a card. This shows 4a was rejected for its sender.
        eveTransport.broadcast(TableMessage.LockSlotsPass(dealId, stepIndex = finalStep, lockedHex = plainDeck))
        listOf(host, guest, eve).forEach { it.revealSlotPublicly(3) }
        assertNull("Replaced locked deck must not decrypt with the deal's keys", guest.publicRevealedSlotToCard[3])
    }
}
