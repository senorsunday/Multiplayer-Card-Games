package com.cardgames.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.cardgames.app.network.LocalWebHostServer
import com.cardgames.app.network.OfflineWebBuildStatus
import com.cardgames.core.catalog.GameplayLocalization

/**
 * The Wi-Fi Browser Host's opt-in to keep a copy of the full browser version on this device. Off by
 * default: guests who open the full version are sent to the published site, which needs internet.
 * On: the copy is downloaded once and served from this device, so it works with no internet.
 */
@Composable
fun OfflineWebBuildToggle(
    status: OfflineWebBuildStatus,
    webHostUrl: String,
    onSetKeep: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val uiLoc = LocalAppLocale.current.code
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AccessibleSwitchRow(
            title = GameplayLocalization.app("keepTheFullWebVersion", uiLoc),
            subtitle = GameplayLocalization.app("offGuestsWhoOpenThe", uiLoc),
            status = when {
                status.downloading -> GameplayLocalization.app("downloading", uiLoc)
                status.kept -> GameplayLocalization.app("guestsLoadItFromThisFormat", uiLoc, formatMegabytes(status.keptBytes))
                else -> null
            },
            checked = status.kept || status.downloading,
            onCheckedChange = onSetKeep
        )
        if (status.downloading) {
            if (status.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { (status.downloadedBytes.toFloat() / status.totalBytes).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = GameplayLocalization.app("downloadedOfTotalFormat", uiLoc, formatMegabytes(status.downloadedBytes), formatMegabytes(status.totalBytes)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        status.error?.let {
            Text(text = GameplayLocalization.status(it, uiLoc), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        val base = webHostUrl.substringBefore('?').trimEnd('/')
        if (base.isNotBlank()) {
            Text(
                text = if (status.kept) {
                    GameplayLocalization.app("fullVersionServedFromThisFormat", uiLoc, base + LocalWebHostServer.PLAY_PATH)
                } else {
                    GameplayLocalization.app("fullVersionOpensTheWebsiteFormat", uiLoc, base + LocalWebHostServer.PLAY_PATH)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatMegabytes(bytes: Long): String = "%.1f MB".format(bytes / (1024.0 * 1024.0))
