package com.cardgames.core.engine

import com.cardgames.core.catalog.CodedText

/** This view with each of its texts replaced by what [change] makes of it. */
internal fun TableUiSnapshot.mapText(change: (String) -> String): TableUiSnapshot = copy(
    statusBanner = change(statusBanner),
    actionButtons = actionButtons.map { it.copy(label = change(it.label)) },
    recentLog = recentLog.map(change),
    playActionLabel = change(playActionLabel),
    cardPlayDisabledHint = cardPlayDisabledHint?.let(change),
    lastDealSummary = lastDealSummary?.mapText(change),
    latestPopup = latestPopup?.let { it.copy(title = change(it.title), detail = change(it.detail)) },
    visibleSeatCards = visibleSeatCards.map {
        it.copy(displayName = change(it.displayName), statusNote = it.statusNote?.let(change))
    },
    lastCompletedTrickCards = lastCompletedTrickCards.map { (label, card) -> change(label) to card },
    lastCompletedTrickLabel = lastCompletedTrickLabel?.let(change),
    partnershipScores = partnershipScores.map { (name, score) -> change(name) to score },
    matchWinnerHeadline = matchWinnerHeadline?.let(change)
)

internal fun DealSummary.mapText(change: (String) -> String): DealSummary = copy(
    headline = change(headline),
    unitLabel = change(unitLabel),
    rows = rows.map { it.copy(displayName = change(it.displayName), handDescription = it.handDescription?.let(change)) },
    boardLabel = boardLabel?.let(change),
    extraCardsLabel = extraCardsLabel?.let(change)
)

/** A view whose texts are [CodedText], in the language [localeTag]. */
fun TableUiSnapshot.inLanguage(localeTag: String): TableUiSnapshot {
    if (localeTag == CodedText.LOCALE) return this
    return mapText { text ->
        CodedText.render(text, localeTag) { seat ->
            seats.firstOrNull { it.seatIndex == seat }?.displayName ?: "Seat $seat"
        }
    }
}
