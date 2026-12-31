package com.cardgames.core.engine

import com.cardgames.core.catalog.CodedText
import com.cardgames.core.catalog.GameplayLocalization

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
    matchWinnerHeadline = matchWinnerHeadline?.let(change),
    tablePiles = tablePiles.map { it.copy(label = it.label?.let(change)) }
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
    }.withEnglishNotesIn(localeTag)
}

/**
 * This view with the popups, trick labels and notes beside a Seat that a table writes in English shown in
 * the language [localeTag]. They are lines of the catalog's `status` section.
 */
internal fun TableUiSnapshot.withEnglishNotesIn(localeTag: String): TableUiSnapshot {
    if (localeTag == CodedText.LOCALE) return this
    fun line(text: String) = GameplayLocalization.status(text, localeTag)
    fun note(text: String) = text.split(NOTE_SEPARATOR).joinToString(NOTE_SEPARATOR) { part ->
        part.split(HAND_SEPARATOR).joinToString(HAND_SEPARATOR, transform = ::line)
    }
    return copy(
        latestPopup = latestPopup?.let { it.copy(title = line(it.title), detail = line(it.detail)) },
        lastCompletedTrickLabel = lastCompletedTrickLabel?.let(::line),
        visibleSeatCards = visibleSeatCards.map {
            it.copy(displayName = it.displayName.meldLabel(::line), statusNote = it.statusNote?.let(::note))
        },
        lastDealSummary = lastDealSummary?.let { summary ->
            summary.copy(rows = summary.rows.map { it.copy(handDescription = it.handDescription?.let(::note)) })
        }
    )
}

/** "Ana • Meld #2" with only the meld translated: the name is the Player's own. */
private fun String.meldLabel(line: (String) -> String): String {
    val at = lastIndexOf("${NOTE_SEPARATOR}Meld #")
    return if (at < 0) this else substring(0, at) + NOTE_SEPARATOR + line(substring(at + NOTE_SEPARATOR.length))
}

private const val NOTE_SEPARATOR = " • "
private const val HAND_SEPARATOR = " | "
