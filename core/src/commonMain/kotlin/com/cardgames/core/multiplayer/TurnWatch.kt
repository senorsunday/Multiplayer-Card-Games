package com.cardgames.core.multiplayer

import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.engine.TableUiSnapshot
import com.cardgames.core.model.PlayTempo

/**
 * Decides when to alert a Player that it's their turn: once, when the turn comes while they look at
 * something else. A turn that came while they were looking isn't news, so leaving then stays quiet.
 */
class TurnWatch {
    enum class Step { NOTHING, ALERT, WITHDRAW }

    private var wasTurn = false
    private var isAlerted = false

    /** Call whenever the table changes or the Player leaves or returns. [isAway] is true while they can't see it. */
    fun update(isTurn: Boolean, isAway: Boolean): Step {
        val turnCame = isTurn && !wasTurn
        wasTurn = isTurn
        return when {
            isAlerted && !(isTurn && isAway) -> {
                isAlerted = false
                Step.WITHDRAW
            }
            turnCame && isAway -> {
                isAlerted = true
                Step.ALERT
            }
            else -> Step.NOTHING
        }
    }

    companion object {
        /** False for games where everyone acts at once, so there is no turn to wait for. */
        fun hasTurns(preset: PresetMetadata): Boolean = preset.playTempo != PlayTempo.REAL_TIME_REFLEX

        /** Whether the table in [snapshot] waits for the Player of one of [seats]. */
        fun waitsFor(snapshot: TableUiSnapshot, seats: Set<Int>): Boolean =
            hasTurns(snapshot.preset) &&
                !snapshot.dealComplete &&
                !snapshot.isSpectatorView &&
                snapshot.activeSeatIndex in seats &&
                snapshot.activeSeatIndex !in snapshot.botHeldSeats &&
                snapshot.seats.none { it.seatIndex == snapshot.activeSeatIndex && it.isAi }
    }
}
