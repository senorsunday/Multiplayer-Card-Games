package com.cardgames.app.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cardgames.app.ui.theme.keyboardFocusRing
import com.cardgames.core.catalog.FamilyRegistry
import com.cardgames.core.catalog.GlossaryCategory
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.RegionalSuitSkin
import com.cardgames.core.model.Ruleset

/** A whole screen opened over the one below, which keeps its state; Back calls [onDismiss]. */
@Composable
internal fun FullScreenOverlay(onDismiss: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize().keyboardFocusRing(), content = content)
    }
}

/** The glossary over another screen: Back goes from an entry to the list, then closes it. */
@Composable
internal fun GlossaryOverlay(
    registry: FamilyRegistry,
    customGameNames: Map<String, String>,
    preferredSkin: RegionalSuitSkin,
    onSelectPreset: (PresetMetadata, Ruleset) -> Unit,
    onDismiss: () -> Unit
) {
    var entryId by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var category by remember { mutableStateOf<GlossaryCategory?>(null) }
    val goBack: () -> Unit = { if (entryId != null) entryId = null else onDismiss() }
    FullScreenOverlay(onDismiss = goBack) {
        val shown = entryId
        if (shown == null) {
            GlossaryIndexScreen(
                registry = registry,
                onOpenEntry = { entryId = it },
                onBack = goBack,
                query = query,
                onQueryChange = { query = it },
                selectedCategory = category,
                onCategoryChange = { category = it }
            )
        } else {
            GlossaryDetailScreen(
                entryId = shown,
                registry = registry,
                customGameNames = customGameNames,
                preferredSkin = preferredSkin,
                onSelectPreset = onSelectPreset,
                onOpenRelatedTerm = { entryId = it },
                onBack = goBack
            )
        }
    }
}
