package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.model.QrCodeEncoder
import com.cardgames.core.model.QrCodeMatrix
import com.cardgames.core.protocol.MessageTurnCodec

/**
 * Offline Jetpack Compose QR Code renderer supporting both compact [QrCodeMatrix] (Versions 1–6,
 * <= 134 bytes) and high-capacity [QrCodeEncoder] (Versions 1–40, up to 2953 bytes or 4296
 * alphanumeric characters) for Room Invites (`MCGJ2:`), Web Host URLs, House Rules (`MCG1:`), and
 * Turn Transfers. A turn code is drawn in its Base45 form (`MCGT3Q:`), which QR alphanumeric mode
 * stores more densely. Dense codes grow past [sizeDp] so each module stays at least 2dp wide.
 */
@Composable
fun QrCodeView(
    payload: String,
    caption: String = GameplayLocalization.app("scanToJoin", LocalAppLocale.current.code),
    sizeDp: Dp = 180.dp,
    modifier: Modifier = Modifier,
    captionStyle: TextStyle = MaterialTheme.typography.labelMedium
) {
    val uiLoc = LocalAppLocale.current.code
    val qrText = remember(payload) { MessageTurnCodec.qrPayload(payload) }
    val byteLen = remember(qrText) { qrText.encodeToByteArray().size }
    val compactMatrix = remember(qrText, byteLen) {
        if (byteLen <= QrCodeMatrix.MAX_BYTE_CAPACITY) QrCodeMatrix.encode(qrText) else null
    }
    val extendedMatrix = remember(qrText, byteLen) {
        if (byteLen > QrCodeMatrix.MAX_BYTE_CAPACITY) {
            runCatching { QrCodeEncoder.encode(qrText) }.getOrNull()
        } else null
    }
    val extendedDp = extendedMatrix?.let { maxOf(sizeDp, ((it.size + 4) * 2).dp) } ?: sizeDp

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = Color.White,
        tonalElevation = 2.dp,
        modifier = modifier.semantics { contentDescription = GameplayLocalization.app("qrCodeFormat", uiLoc, caption) }
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when {
                compactMatrix != null -> {
                    Canvas(
                        modifier = Modifier
                            .size(sizeDp)
                            .background(Color.White)
                    ) {
                        val quiet = 2
                        val total = compactMatrix.size + quiet * 2
                        val modulePx = size.width / total.toFloat()
                        for (r in 0 until compactMatrix.size) {
                            for (c in 0 until compactMatrix.size) {
                                if (compactMatrix.isDark(r, c)) {
                                    drawRect(
                                        color = Color.Black,
                                        topLeft = Offset((c + quiet) * modulePx, (r + quiet) * modulePx),
                                        size = Size(modulePx + 0.5f, modulePx + 0.5f)
                                    )
                                }
                            }
                        }
                    }
                }
                extendedMatrix != null -> BoxWithConstraints {
                    // Below 2dp per module most cameras can't read the code: say so and offer the other ways.
                    val available = maxWidth
                    val minimumDp = ((extendedMatrix.size + 4) * 2).dp
                    if (available < minimumDp) {
                        Text(
                            text = GameplayLocalization.app("thisCodeIsTooDense", uiLoc),
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Black,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = available)
                        )
                    } else {
                        Canvas(
                            modifier = Modifier
                                .size(if (available >= extendedDp) extendedDp else available)
                                .background(Color.White)
                        ) {
                            val quiet = 2
                            val total = extendedMatrix.size + quiet * 2
                            val modulePx = size.width / total.toFloat()
                            for (y in 0 until extendedMatrix.size) {
                                for (x in 0 until extendedMatrix.size) {
                                    if (extendedMatrix.isDark(x, y)) {
                                        drawRect(
                                            color = Color.Black,
                                            topLeft = Offset((x + quiet) * modulePx, (y + quiet) * modulePx),
                                            size = Size(modulePx + 0.5f, modulePx + 0.5f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                else -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.width(sizeDp)
                    ) {
                        Text(
                            text = GameplayLocalization.app("tooLargeForOneQrFormat", uiLoc, byteLen),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            Text(
                text = caption,
                style = captionStyle,
                color = Color.Black,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Reusable high-contrast QR display dialog for Join Invites (`MCGJ2:`), Web Host URLs,
 * and Turn Transfers (`MCGT3:`), with Copy Code and quick "Scan Opponent's QR" actions.
 */
@Composable
fun QrCodeDisplayDialog(
    title: String,
    subtitle: String,
    payload: String,
    onScanAnother: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val clipboard = LocalClipboardManager.current
    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                QrCodeView(
                    payload = payload,
                    caption = GameplayLocalization.app("pointOpponentsCameraHere", uiLoc),
                    sizeDp = 230.dp
                )
                OutlinedButton(
                    onClick = { clipboard.setText(AnnotatedString(payload)) },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 46.dp)
                ) {
                    Text(GameplayLocalization.app("copyCodeLink", uiLoc))
                }
                if (onScanAnother != null) {
                    FilledTonalButton(
                        onClick = onScanAnother,
                        modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 46.dp)
                    ) {
                        Icon(AppIcons.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(GameplayLocalization.app("scanOpponentsQr", uiLoc))
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 46.dp)
            ) { Text(GameplayLocalization.ui("close", uiLoc)) }
        }
    )
}
