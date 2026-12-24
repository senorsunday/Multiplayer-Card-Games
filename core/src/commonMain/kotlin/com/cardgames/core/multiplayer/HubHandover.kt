package com.cardgames.core.multiplayer

import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.crypto.toHex
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.model.PlayMode
import com.cardgames.core.model.RulesetCodec
import com.cardgames.core.model.Spectator
import com.cardgames.core.platform.Digests
import com.cardgames.core.protocol.TableMessage

/**
 * How a Hub passes a Match in progress to another Player's device (docs/adr/0001): what it sends, and how the
 * two devices make sure they hold the same table. See [TableMessage.TableHandover] for the exchange.
 */
object HubHandover {
    /** A table ready to send, and the [fingerprint] the new Hub's copy must have. */
    class PackedTable(val state: TableMessage.ResyncState, val pendingRulesetCode: String, val fingerprint: String)

    /**
     * [controller]'s whole table for [newHubPeerId], whose device then runs the AI Players. Null when a copy
     * wouldn't match the table here, so it can't move now.
     */
    fun pack(controller: TableMatchController, newHubPeerId: String, spectators: List<Spectator>): PackedTable? = runCatching {
        val base = controller.exportResyncState(spectators)
        val state = base.copy(seats = base.seats.map { if (it.isAi) it.copy(aiRunnerPeerId = newHubPeerId) else it })
        val here = fingerprint(controller)
        val copy = TableMatchController.fromResyncState(state, controller.preset, controller.playMode)
        if (fingerprint(copy) != here) return null
        PackedTable(state, controller.pendingRuleset?.let(RulesetCodec::toShareCode).orEmpty(), here)
    }.getOrNull()

    /** The table in [message], or null if this app can't rebuild it. */
    fun unpack(message: TableMessage.TableHandover, registry: FamilyRegistry, playMode: PlayMode): TableMatchController? = runCatching {
        val state = message.state ?: return null
        val preset = registry.getPreset(state.presetId) ?: return null
        TableMatchController.fromResyncState(state, preset, playMode).also { table ->
            if (message.pendingRulesetCode.isNotBlank()) {
                table.applyUpdatedRulesetForNextDeal(RulesetCodec.fromShareCode(message.pendingRulesetCode))
            }
        }
    }.getOrNull()

    /**
     * Digest of what every Seat of [controller] sees. Another app version may shuffle or score differently, and
     * would then turn the same seed and moves into another table: this is how the Hub notices before letting go.
     */
    fun fingerprint(controller: TableMatchController): String {
        val seen = controller.seats.joinToString("\n") { seat ->
            val s = controller.snapshot(defaultViewerSeat = seat.seatIndex, localeTag = "en", forceViewerSeat = true)
            listOf(
                seat.seatIndex, seat.peerId, s.dealNumber, s.activeSeatIndex, s.phase, s.dealComplete,
                s.handCards.map { it.id }, s.tableCards.map { it.id }, s.legalCardIds.sorted(),
                s.visibleSeatCards.map { shown -> shown.seatIndex to shown.cards.map { it.id } },
                s.cumulativeScores.toSortedList(), s.seatChipStacks.toSortedList(), s.eliminatedSeats.sorted(),
                controller.botHeldSeats.sorted(), controller.matchTargetWinnerHeadline, controller.matchChampionSeat
            ).joinToString("|")
        }
        return Digests.sha256(seen.encodeToByteArray()).toHex()
    }

    private fun <V> Map<Int, V>.toSortedList() = entries.sortedBy { it.key }.map { it.key to it.value }
}
