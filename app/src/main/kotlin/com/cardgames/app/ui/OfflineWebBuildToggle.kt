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
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        AccessibleSwitchRow(
            title = "Keep the full web version on this phone",
            subtitle = "Off: guests who open the full version are sent to the website, which needs internet. " +
                "Turn on to download it once.",
            status = when {
                status.downloading -> "Downloading…"
                status.kept -> "Guests load it from this phone, no internet needed (${formatMegabytes(status.keptBytes)})."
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
                    text = "${formatMegabytes(status.downloadedBytes)} of ${formatMegabytes(status.totalBytes)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        status.error?.let {
            Text(text = it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        val base = webHostUrl.substringBefore('?').trimEnd('/')
        if (base.isNotBlank()) {
            Text(
                text = "Full version: $base${LocalWebHostServer.PLAY_PATH}" +
                    if (status.kept) " (served from this phone)" else " (opens the website)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatMegabytes(bytes: Long): String = "%.1f MB".format(bytes / (1024.0 * 1024.0))
