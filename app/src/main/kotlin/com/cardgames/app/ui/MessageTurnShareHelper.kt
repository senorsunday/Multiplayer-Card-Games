package com.cardgames.app.ui

import com.cardgames.app.ui.theme.keyboardFocusRing
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.cardgames.core.catalog.GameBuilder
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.engine.TableMatchController
import com.cardgames.core.deck.Card
import com.cardgames.core.model.takeWhole
import java.io.File
import java.io.FileOutputStream

/**
 * What the picture sent along with a turn shows. It goes to an opponent, so it holds only what everybody
 * at the table may see: never the line above the sender's own hand, which can tell what is in it.
 */
data class TurnPicture(val title: String, val scores: String, val status: String, val cards: List<Card>) {
    companion object {
        fun of(table: TableMatchController, uiLoc: String): TurnPicture {
            val shown = table.snapshot(localeTag = uiLoc, isSpectator = true)
            // A Guest's table knows only its own view, so its picture leaves out what may be private there.
            val isPublic = !table.isSeatViewMirror
            return TurnPicture(
                title = GameplayLocalization.app("dealFormat", uiLoc, GameBuilder.gameName(table.preset, table.ruleset, uiLoc), shown.dealNumber),
                scores = shown.seats.joinToString("  •  ") { "${it.displayName}: ${shown.cumulativeScores[it.seatIndex] ?: 0}" },
                status = shown.lastDealSummary?.headline?.takeIf { shown.dealComplete } ?: if (isPublic) shown.statusBanner else "",
                cards = if (isPublic) shown.tableCards.takeLast(6) else emptyList()
            )
        }
    }
}

/**
 * Zero-permission SMS / MMS / RCS / Messenger turn sharing utilities.
 *
 * Uses standard Android [Intent.ACTION_SENDTO] (`smsto:`) for direct SMS/RCS messaging
 * and [Intent.ACTION_SEND] (`image/png` + `EXTRA_TEXT`) for MMS/RCS with a live table snapshot,
 * requiring zero restricted SMS permissions.
 */
object MessageTurnShareHelper {

    fun sendViaSmsRcs(context: Context, messageBody: String, uiLoc: String): Boolean {
        val smsIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")).apply {
            putExtra("sms_body", messageBody)
        }
        // Launch directly: resolveActivity() can miss handlers hidden by package visibility.
        return try {
            context.startActivity(smsIntent)
            true
        } catch (_: android.content.ActivityNotFoundException) {
            shareViaAnyMessenger(context, GameplayLocalization.app("multiplayerCardGamesTurn", uiLoc), messageBody)
        } catch (_: RuntimeException) {
            false
        }
    }

    fun sendViaMmsRcsWithTableSnapshot(
        context: Context,
        table: TableMatchController,
        messageBody: String,
        uiLoc: String
    ): Boolean {
        return runCatching {
            val bmp = renderCompactTableBitmap(TurnPicture.of(table, uiLoc), uiLoc)
            val dir = File(context.cacheDir, "turns").apply { mkdirs() }
            pruneTurnSnapshotCache(dir)
            val safeId = table.matchId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(24).ifEmpty { "turn" }
            // A unique file per share: a receiving app that opens an earlier URI late must not see a later turn.
            val unique = "${System.currentTimeMillis()}_${java.util.UUID.randomUUID().toString().take(8)}"
            val outFile = File(dir, "table_${safeId}_d${table.dealNumber}_$unique.png")
            val encoded = try {
                FileOutputStream(outFile).use { fos ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 92, fos)
                }
            } finally {
                bmp.recycle()
            }
            // A failed encode leaves a broken attachment; refuse so the dialog offers text sharing.
            if (!encoded) {
                outFile.delete()
                return false
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
            val mmsIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_TEXT, messageBody)
                putExtra("sms_body", messageBody)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(mmsIntent, null))
            true
        }.getOrDefault(false)
    }

    fun shareViaAnyMessenger(context: Context, subject: String, messageBody: String): Boolean {
        return runCatching {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(Intent.EXTRA_TEXT, messageBody)
            }
            context.startActivity(Intent.createChooser(sendIntent, null))
            true
        }.getOrDefault(false)
    }

    internal fun pruneTurnSnapshotCache(dir: File, maxFiles: Int = 5, maxAgeMs: Long = 24L * 60L * 60L * 1000L, nowMs: Long = System.currentTimeMillis()) {
        val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() } ?: return
        files.forEachIndexed { idx, file ->
            if (idx >= maxFiles || (nowMs - file.lastModified()) > maxAgeMs) {
                runCatching { file.delete() }
            }
        }
    }

    private fun renderCompactTableBitmap(picture: TurnPicture, uiLoc: String): Bitmap {
        val width = 720
        val height = 480
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(0xFF0E3427.toInt())

        val headerBg = Paint().apply { color = 0xFF164A38.toInt() }
        canvas.drawRect(0f, 0f, width.toFloat(), 108f, headerBg)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFFFFFFF.toInt()
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(picture.title.takeWhole(38), 24f, 44f, titlePaint)

        val scorePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFF4D58D.toInt()
            textSize = 22f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        canvas.drawText(picture.scores.takeWhole(54), 24f, 86f, scorePaint)

        val bannerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFD9EDE4.toInt()
            textSize = 22f
        }
        canvas.drawText(picture.status.take(58), 24f, 150f, bannerPaint)

        // Draw up to 6 face-up table cards
        val cardFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFDF8.toInt() }
        val cardBorder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = 0xFFCBD5CE.toInt()
        }
        val cardTextDark = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF1A2421.toInt()
            textSize = 30f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val cardTextRed = Paint(cardTextDark).apply { color = 0xFFC92A2A.toInt() }

        val cards = picture.cards
        if (cards.isEmpty()) {
            canvas.drawText(GameplayLocalization.app("tapTheLinkInThis", uiLoc), 24f, 270f, bannerPaint)
        } else {
            val cardW = 96f
            val cardH = 136f
            val gap = 14f
            val startX = 24f
            val topY = 190f
            cards.forEachIndexed { idx, c ->
                val left = startX + idx * (cardW + gap)
                val rect = RectF(left, topY, left + cardW, topY + cardH)
                canvas.drawRoundRect(rect, 12f, 12f, cardFill)
                canvas.drawRoundRect(rect, 12f, 12f, cardBorder)
                val isRed = c.suit.equals("HEARTS", true) || c.suit.equals("DIAMONDS", true)
                canvas.drawText(c.code.take(4), left + 12f, topY + 56f, if (isRed) cardTextRed else cardTextDark)
            }
        }

        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF9AC2B3.toInt()
            textSize = 20f
        }
        canvas.drawText(GameplayLocalization.app("multiplayerCardGamesAsyncTurn", uiLoc), 24f, height - 28f, footerPaint)
        return bmp
    }
}

@Composable
fun SendTurnMessageDialog(
    table: TableMatchController,
    shareMessage: String,
    turnCode: String,
    onOpenQrTurn: () -> Unit = {},
    onOpenNfcTurn: () -> Unit = {},
    onOpenUltrasonicTurn: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var copiedFeedback by remember { mutableStateOf(false) }
    var shareError by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(GameplayLocalization.app("sendYourTurn", uiLoc), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = GameplayLocalization.app("shareThisSignedTurnPacket", uiLoc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                shareError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Button(
                    onClick = {
                        shareError = if (MessageTurnShareHelper.sendViaSmsRcs(context, shareMessage, uiLoc)) null
                        else GameplayLocalization.app("couldNotOpenAMessaging", uiLoc)
                    },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Rounded.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(GameplayLocalization.app("sendViaSmsRcs", uiLoc))
                }
                FilledTonalButton(
                    onClick = {
                        shareError = if (MessageTurnShareHelper.sendViaMmsRcsWithTableSnapshot(context, table, shareMessage, uiLoc)) null
                        else GameplayLocalization.app("couldNotShareTheTable", uiLoc)
                    },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(GameplayLocalization.app("sendMmsImageLink", uiLoc))
                }
                OutlinedButton(
                    onClick = {
                        val shared = MessageTurnShareHelper.shareViaAnyMessenger(
                            context,
                            GameplayLocalization.app("turnFormat", uiLoc, GameBuilder.gameName(table.preset, table.ruleset, uiLoc)),
                            shareMessage
                        )
                        shareError = if (shared) null else GameplayLocalization.app("couldNotOpenTheShare", uiLoc)
                    },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 46.dp)
                ) {
                    Text(GameplayLocalization.app("shareViaAnyMessenger", uiLoc))
                }
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(shareMessage))
                        copiedFeedback = true
                    },
                    modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 46.dp)
                ) {
                    Text(if (copiedFeedback) GameplayLocalization.app("copiedToClipboard", uiLoc) else GameplayLocalization.app("copyTurnMessage", uiLoc))
                }
                HorizontalDivider()
                Text(
                    text = GameplayLocalization.app("orHandOffDirectlyIn", uiLoc),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = onOpenQrTurn,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                    ) { Text("QR") }
                    FilledTonalButton(
                        onClick = onOpenNfcTurn,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                    ) { Text("NFC") }
                    FilledTonalButton(
                        onClick = onOpenUltrasonicTurn,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                    ) { Text(GameplayLocalization.app("audio", uiLoc)) }
                }
                Text(
                    text = GameplayLocalization.app("codeCharsFormat", uiLoc, turnCode.take(28), turnCode.length),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(GameplayLocalization.app("done", uiLoc)) }
        }
    )
}

@Composable
fun ImportTurnMessageDialog(
    /** Imports the text and reports how it went; the report may come later (after a permission prompt). */
    onImportRaw: (raw: String, report: (com.cardgames.app.AppViewModel.RawImportResult) -> Unit) -> Unit,
    onScanQr: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val uiLoc = LocalAppLocale.current.code
    val clipboard = LocalClipboardManager.current
    var input by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        modifier = Modifier.keyboardFocusRing(),
        onDismissRequest = onDismiss,
        title = { Text(GameplayLocalization.app("importTurnInvite", uiLoc), fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = GameplayLocalization.app("pasteAnOpponentsSmsChat", uiLoc),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = {
                        input = it
                        errorMsg = null
                    },
                    label = { Text(GameplayLocalization.app("turnCodeOrMessage", uiLoc)) },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            clipboard.getText()?.text?.let {
                                input = it
                                errorMsg = null
                            }
                        },
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                    ) { Text(GameplayLocalization.app("paste", uiLoc)) }
                    FilledTonalButton(
                        onClick = onScanQr,
                        modifier = Modifier.weight(1f).defaultMinSize(minHeight = 44.dp)
                    ) {
                        Icon(AppIcons.QrCode2, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(GameplayLocalization.ui("scanQrButton", uiLoc))
                    }
                }
                errorMsg?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onImportRaw(input.trim()) { result ->
                        when (result) {
                            is com.cardgames.app.AppViewModel.RawImportResult.Imported -> onDismiss()
                            is com.cardgames.app.AppViewModel.RawImportResult.Rejected -> errorMsg = GameplayLocalization.status(result.reason, uiLoc)
                            com.cardgames.app.AppViewModel.RawImportResult.Unrecognized ->
                                errorMsg = GameplayLocalization.app("couldNotRecognizeAValid", uiLoc)
                        }
                    }
                },
                enabled = input.isNotBlank()
            ) { Text(GameplayLocalization.app("import", uiLoc)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(GameplayLocalization.ui("cancel", uiLoc)) }
        }
    )
}
