package com.cardgames.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.cardgames.app.network.SafetyCodeToCompare
import com.cardgames.core.catalog.GameplayLocalization

/** One line for each code the people at this table can compare out loud; nothing when there are none. */
@Composable
internal fun SafetyCodeLines(codes: List<SafetyCodeToCompare>) {
    if (codes.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        for (line in codes) SafetyCodeLine(line)
    }
}

@Composable
internal fun SafetyCodeLine(line: SafetyCodeToCompare) {
    val loc = LocalAppLocale.current.code
    Text(
        text = line.name?.let { GameplayLocalization.web("safetyCodeCompareItFormat", loc, line.code, it) }
            ?: GameplayLocalization.web("safetyCodeCompareWithHostFormat", loc, line.code),
        style = MaterialTheme.typography.bodySmall
    )
}
