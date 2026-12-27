package com.cardgames.app

import android.content.Context
import com.cardgames.app.network.SharedTableService
import com.cardgames.app.network.TurnNotifier
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.multiplayer.TurnWatch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Looks after a table with people on other devices while the app is in the background: it alerts the
 * Player to their turn, keeps the app connected for that, and moves the AI Players, which the table's
 * screen does as long as it shows. All of it runs on the main thread.
 */
class BackgroundTable(
    private val context: Context,
    private val viewModel: AppViewModel,
    private val scope: CoroutineScope
) {
    private val notifier = TurnNotifier(context)
    private val watch = TurnWatch()
    private var following: Job? = null

    /** The app left the screen, or the phone was locked. */
    fun onHidden() {
        if (following != null) return
        watch.update(viewModel.tableWaitsForPlayer(), isAway = false)
        val state = viewModel.uiState.value
        // Hosting for browsers has a service of its own, which keeps the app connected just as well.
        if (alertsAreOn() && viewModel.isAtSharedTable() && !state.webHostRunning) {
            SharedTableService.start(context, state.effectiveLocale.code)
        }
        following = scope.launch { viewModel.uiState.collectLatest { onTableChanged() } }
    }

    /** The app is back on screen, or closing. */
    fun onShown() {
        following?.cancel()
        following = null
        if (watch.update(viewModel.tableWaitsForPlayer(), isAway = false) == TurnWatch.Step.WITHDRAW) notifier.withdraw()
        SharedTableService.stop()
    }

    private suspend fun onTableChanged() {
        when (watch.update(viewModel.tableWaitsForPlayer(), isAway = true)) {
            TurnWatch.Step.ALERT -> if (alertsAreOn()) alert()
            TurnWatch.Step.WITHDRAW -> notifier.withdraw()
            TurnWatch.Step.NOTHING -> Unit
        }
        if (!viewModel.isAtSharedTable()) {
            SharedTableService.stop()
            return
        }
        if (viewModel.isAiOnTurn()) {
            delay(viewModel.uiState.value.uiPrefs.aiPaceMs)
            viewModel.stepAiTurnIfNeeded()
        }
        // The next change starts over from the top. A table that everyone has forgotten mustn't use up the battery.
        delay(FORGOTTEN_AFTER_MS)
        SharedTableService.stop()
    }

    private fun alertsAreOn() = viewModel.uiState.value.uiPrefs.turnAlerts == true && notifier.canNotify()

    private fun alert() {
        val state = viewModel.uiState.value
        val controller = (state.screen as? AppScreen.ActiveTable)?.controller ?: return
        val language = state.effectiveLocale.code
        val name = state.customGameNames[controller.preset.id] ?: GameBuilder.gameName(controller.preset, controller.ruleset, language)
        notifier.show(name, language)
    }

    private companion object {
        /** As long as the relay keeps a room in which nothing happens. */
        const val FORGOTTEN_AFTER_MS = 60 * 60_000L
    }
}
