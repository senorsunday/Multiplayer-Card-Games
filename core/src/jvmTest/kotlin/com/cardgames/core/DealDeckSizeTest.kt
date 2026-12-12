package com.cardgames.core

import com.cardgames.core.crypto.Ed25519
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.families.DefaultFamilyRegistry
import com.cardgames.core.model.*
import com.cardgames.core.protocol.*
import org.junit.Assert.*
import org.junit.Test
import java.security.SecureRandom

/** A Guest sizes a Host-Dealt deck from the synced rules itself, the way the app wires it. */
class DealDeckSizeTest {
    private val registry = DefaultFamilyRegistry.create()

    @Test
    fun aFourSeatHeartsDealUsesOneFrenchPack() {
        val rules = registry.getPreset("hearts")!!.defaultRuleset
        assertEquals(52, TableMatchController.dealDeckSize(registry, rules, 4))
    }

    @Test
    fun anUnknownPresetLeavesTheSizeUnknown() {
        val rules = registry.getPreset("hearts")!!.defaultRuleset.copy(presetId = "no-such-game")
        assertNull(TableMatchController.dealDeckSize(registry, rules, 4))
    }

    @Test
    fun aGuestAuditsAHostDealtDealAgainstTheSizeItWorkedOut() {
        val rng = SecureRandom.getInstance("SHA1PRNG").apply { setSeed(7L) }
        val profiles = (0 until 12).map { Ed25519.createProfile("Seat $it", random = rng) }
        val hub = InMemoryTransportHub(starHostPeerId = profiles[0].publicKeyHex)
        val sizeFromRules: (Ruleset, List<Seat>) -> Int? = { r, s -> TableMatchController.dealDeckSize(registry, r, s.size) }
        val sessions = profiles.map { p ->
            CardTableSession(p, hub.createTransport(p.publicKeyHex), rng = rng, deckSizeFor = sizeFromRules)
        }
        val seats = profiles.mapIndexed { i, p -> Seat(i, p.publicKeyHex, p.displayName) }
        val rules = registry.getPreset("egyptian-ratscrew")!!.defaultRuleset
        val size = TableMatchController.dealDeckSize(registry, rules, seats.size)!!
        sessions[0].hostSetupLobby("match-size", rules, PlayTempo.TURN_BASED, seats, emptyList())
        sessions.forEach { assertEquals(FairPlayMode.HOST_DEALT, it.fairPlayMode) }

        sessions[0].hostStartDeal(dealId = "deal-1", totalCards = size, cardsPerSeat = 2, publicPoolCount = 2)
        sessions[0].hostPublishPostDealAudit()
        sessions.drop(1).forEach { assertEquals(true, it.lastAuditPassed) }

        // A Host that deals from a short deck fails every Guest's audit.
        sessions[0].hostStartDeal(dealId = "deal-2", totalCards = size - 1, cardsPerSeat = 2, publicPoolCount = 2)
        sessions[0].hostPublishPostDealAudit()
        sessions.drop(1).forEach { assertEquals(false, it.lastAuditPassed) }
    }
}
