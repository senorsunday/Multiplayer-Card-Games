package com.cardgames.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.material3.Icon
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cardgames.app.ui.theme.LocalHighContrast
import com.cardgames.app.ui.theme.cardBorderStroke
import com.cardgames.core.catalog.AdjustedBalance
import com.cardgames.core.catalog.BalanceAxis
import com.cardgames.core.catalog.BalanceHouseRules
import com.cardgames.core.catalog.BalanceProfile
import com.cardgames.core.catalog.GameBalanceEstimator
import com.cardgames.core.catalog.GameplayLocalization
import com.cardgames.core.catalog.PresetMetadata
import com.cardgames.core.model.Ruleset
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Game Balance card: a four-point chart of Luck, Strategy, Speed and Bluffing for [preset] under
 * [ruleset]. Folded, it is one row (a small chart and the four values) so it doesn't crowd the
 * lobby; tapping it opens the full chart, the values as text, what the table's rules changed, and
 * (when [onRulesetChange] is given) switches for the house rules that tilt the balance. Shared by
 * the Android and web lobbies.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameBalanceCard(
    preset: PresetMetadata,
    ruleset: Ruleset,
    modifier: Modifier = Modifier,
    onRulesetChange: ((Ruleset) -> Unit)? = null
) {
    val loc = LocalAppLocale.current.code
    // Re-word rule names that were estimated before the web app finished loading this language's catalog.
    val catalogRevision = LocalCatalogRevision.current
    val balance = remember(preset, ruleset, loc, catalogRevision) { GameBalanceEstimator.estimate(preset, ruleset, loc) }
    var expanded by rememberSaveable(preset.id) { mutableStateOf(false) }
    val showLabel = GameplayLocalization.balance("showDetails", loc)
    val hideLabel = GameplayLocalization.balance("hideDetails", loc)
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = if (balance.isAdjusted) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.surfaceContainer,
        border = cardBorderStroke(emphasized = balance.isAdjusted)
    ) {
        Column(Modifier.animateContentSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        role = Role.Button,
                        onClickLabel = if (expanded) hideLabel else showLabel,
                        onClick = { expanded = !expanded }
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
                    .semantics(mergeDescendants = true) {
                        heading()
                        stateDescription = if (expanded) hideLabel else showLabel
                    },
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BalanceMiniRadar(
                    profile = balance.adjusted,
                    standard = if (balance.isAdjusted) balance.base else null,
                    modifier = Modifier.size(48.dp)
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = GameplayLocalization.balance("chartTitle", loc),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = balanceSummary(balance.adjusted, loc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (balance.isAdjusted) {
                        Text(
                            text = GameplayLocalization.balance("adjustedNote", loc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) AppIcons.ExpandLess else AppIcons.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (expanded) {
                Column(
                    Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val wide = maxWidth >= 420.dp
                        if (wide) {
                            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                BalanceRadar(balance, Modifier.size(200.dp))
                                BalanceValueList(balance, Modifier.weight(1f))
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                BalanceRadar(balance, Modifier.size(200.dp))
                                BalanceValueList(balance, Modifier.fillMaxWidth())
                            }
                        }
                    }
                    if (balance.isAdjusted) {
                        BalanceLegend()
                        if (balance.changes.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                for (change in balance.changes) {
                                    MetadataPill(text = "${change.label}: ${change.delta.describe(loc)}")
                                }
                            }
                        }
                    }
                    if (onRulesetChange != null) {
                        BalanceRuleSwitches(preset, ruleset, onRulesetChange)
                    }
                }
            }
        }
    }
}

/** "Luck 4 · Strategy 6 · Speed 0 · Bluffing 0". */
private fun balanceSummary(profile: BalanceProfile, loc: String): String =
    AXES.joinToString(GameplayLocalization.balance("summarySeparator", loc)) { axis ->
        GameplayLocalization.balance("shortValueFormat", loc, axis.label(loc), profile[axis])
    }

/**
 * A small unlabeled Balance chart for game lists and the folded lobby card: Luck at the top, then
 * Strategy, Speed and Bluffing clockwise. [standard], when given, is drawn dashed underneath.
 * Screen readers get the values as a sentence unless [describe] is false (when the caller already
 * says them in text).
 */
@Composable
fun BalanceMiniRadar(
    profile: BalanceProfile,
    modifier: Modifier = Modifier,
    standard: BalanceProfile? = null,
    describe: Boolean = false
) {
    val loc = LocalAppLocale.current.code
    val highContrast = LocalHighContrast.current
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val currentColor = MaterialTheme.colorScheme.primary
    val standardColor = MaterialTheme.colorScheme.onSurfaceVariant
    val semanticsModifier = if (describe) {
        val description = profile.describe(loc)
        Modifier.clearAndSetSemantics { contentDescription = description }
    } else {
        Modifier.clearAndSetSemantics { }
    }
    Canvas(modifier.then(semanticsModifier).padding(2.dp)) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val radius = minOf(size.width, size.height) / 2f
        val stroke = if (highContrast) 1.5.dp.toPx() else 1.dp.toPx()
        drawPolygon(center, radius, List(AXES.size) { 1f }, gridColor, Stroke(width = stroke))
        drawPolygon(center, radius / 2f, List(AXES.size) { 1f }, gridColor, Stroke(width = stroke))
        for (i in AXES.indices) {
            drawLine(gridColor, center, pointOn(center, radius, i, 1f), strokeWidth = stroke)
        }
        if (standard != null) {
            drawPolygon(
                center, radius, fractions(standard), standardColor,
                Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 2.dp.toPx()))
                )
            )
        }
        val current = fractions(profile)
        drawPolygon(center, radius, current, currentColor.copy(alpha = if (highContrast) 0.45f else 0.30f), null)
        drawPolygon(center, radius, current, currentColor, Stroke(width = if (highContrast) 2.5.dp.toPx() else 1.75.dp.toPx()))
    }
}

/** The radar itself. Screen readers get the values as one sentence instead of the drawing. */
@Composable
private fun BalanceRadar(balance: AdjustedBalance, modifier: Modifier) {
    val loc = LocalAppLocale.current.code
    val highContrast = LocalHighContrast.current
    val description = balance.describe(loc)
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.outline
    val currentColor = MaterialTheme.colorScheme.primary
    val standardColor = MaterialTheme.colorScheme.onSurfaceVariant
    val labelStyle = MaterialTheme.typography.labelMedium
    Box(
        modifier = modifier.clearAndSetSemantics {
            contentDescription = description
            liveRegion = LiveRegionMode.Polite
        }
    ) {
        Canvas(Modifier.fillMaxSize().padding(horizontal = 46.dp, vertical = 22.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = minOf(size.width, size.height) / 2f
            val stroke = if (highContrast) 2.dp.toPx() else 1.dp.toPx()
            for (ring in 1..4) {
                drawPolygon(center, radius * ring / 4f, List(AXES.size) { 1f }, gridColor, Stroke(width = stroke))
            }
            for (i in AXES.indices) {
                drawLine(axisColor, center, pointOn(center, radius, i, 1f), strokeWidth = stroke)
            }
            if (balance.isAdjusted) {
                drawPolygon(
                    center, radius, fractions(balance.base), standardColor,
                    Stroke(
                        width = if (highContrast) 3.dp.toPx() else 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())),
                        cap = StrokeCap.Round
                    )
                )
            }
            val current = fractions(balance.adjusted)
            drawPolygon(center, radius, current, currentColor.copy(alpha = if (highContrast) 0.40f else 0.25f), null)
            drawPolygon(center, radius, current, currentColor, Stroke(width = if (highContrast) 3.5.dp.toPx() else 2.5.dp.toPx()))
            for (i in AXES.indices) {
                drawCircle(currentColor, radius = 4.dp.toPx(), center = pointOn(center, radius, i, current[i]))
            }
        }
        AXES.forEachIndexed { i, axis ->
            val align = when (i) {
                0 -> Alignment.TopCenter
                // Absolute sides: the drawing isn't mirrored in right-to-left languages, so its labels mustn't be.
                1 -> AbsoluteAlignment.CenterRight
                2 -> Alignment.BottomCenter
                else -> AbsoluteAlignment.CenterLeft
            }
            Text(
                text = "${axis.label(loc)}\n${balance.adjusted[axis]}",
                style = labelStyle,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                modifier = Modifier.align(align).widthIn(max = 64.dp)
            )
        }
    }
}

/** Each axis as text with a bar, so the chart never relies on shape or color alone. */
@Composable
private fun BalanceValueList(balance: AdjustedBalance, modifier: Modifier) {
    val loc = LocalAppLocale.current.code
    SelectableText(modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            for (axis in AXES) {
                val now = balance.adjusted[axis]
                val was = balance.base[axis]
                val valueText = if (now != was) {
                    GameplayLocalization.balance("valueChangedFormat", loc, now, BalanceProfile.MAX, was)
                } else {
                    GameplayLocalization.balance("valueFormat", loc, now, BalanceProfile.MAX)
                }
                Column(
                    Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(axis.label(loc), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                        Text(valueText, style = MaterialTheme.typography.labelLarge)
                    }
                    ValueBar(now, was)
                    Text(
                        axis.explanation(loc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ValueBar(now: Int, was: Int) {
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val fill = MaterialTheme.colorScheme.primary
    val marker = MaterialTheme.colorScheme.onSurface
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2f)
        drawRoundRect(track, cornerRadius = r)
        val w = size.width * now / BalanceProfile.MAX.toFloat()
        if (w > 0f) drawRoundRect(fill, size = size.copy(width = w), cornerRadius = r)
        if (now != was) {
            val x = size.width * was / BalanceProfile.MAX.toFloat()
            drawLine(marker, Offset(x, 0f), Offset(x, size.height), strokeWidth = 2.dp.toPx())
        }
    }
}

@Composable
private fun BalanceLegend() {
    val loc = LocalAppLocale.current.code
    val currentColor = MaterialTheme.colorScheme.primary
    val standardColor = MaterialTheme.colorScheme.onSurfaceVariant
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        LegendSwatch(currentColor, dashed = false, label = GameplayLocalization.balance("legendYourTable", loc))
        LegendSwatch(standardColor, dashed = true, label = GameplayLocalization.balance("legendStandard", loc))
    }
}

@Composable
private fun LegendSwatch(color: Color, dashed: Boolean, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.width(24.dp).height(10.dp)) {
            drawLine(
                color, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f),
                strokeWidth = 3.dp.toPx(),
                pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 3.dp.toPx())) else null
            )
        }
        Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelMedium)
    }
}

/** The house rules (and Turn Timer) that exist to tilt the balance, as switches. */
@Composable
private fun BalanceRuleSwitches(preset: PresetMetadata, ruleset: Ruleset, onChange: (Ruleset) -> Unit) {
    val loc = LocalAppLocale.current.code
    val openHands = BalanceHouseRules.supportsOpenHands(preset)
    val redeal = BalanceHouseRules.supportsWeakHandRedeal(preset, ruleset)
    if (!openHands && !redeal) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            GameplayLocalization.balance("tiltHeading", loc),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() }
        )
        if (openHands) {
            AccessibleSwitchRow(
                title = GameplayLocalization.balance("openHandsTitle", loc),
                subtitle = BalanceHouseRules.openHandsImpact(preset).description(loc),
                checked = ruleset.boolRule(BalanceHouseRules.OPEN_HANDS, false),
                onCheckedChange = { onChange(ruleset.withHouseRule(BalanceHouseRules.OPEN_HANDS, it.toString())) }
            )
        }
        if (redeal) {
            AccessibleSwitchRow(
                title = GameplayLocalization.balance("weakHandRedealTitle", loc),
                subtitle = GameplayLocalization.balance("weakHandRedealSubtitle", loc),
                checked = ruleset.boolRule(BalanceHouseRules.WEAK_HAND_REDEAL, false),
                onCheckedChange = { onChange(ruleset.withHouseRule(BalanceHouseRules.WEAK_HAND_REDEAL, it.toString())) }
            )
        }
        if (BalanceHouseRules.supportsTurnTimer(preset)) {
            Text(
                GameplayLocalization.balance("timerHint", loc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** Luck at the top, then clockwise: Strategy, Speed, Bluffing. */
private val AXES = BalanceAxis.entries

private fun fractions(profile: BalanceProfile): List<Float> =
    AXES.map { profile[it] / BalanceProfile.MAX.toFloat() }

private fun pointOn(center: Offset, radius: Float, index: Int, fraction: Float): Offset {
    val angle = -PI / 2 + 2 * PI * index / AXES.size
    return Offset(
        center.x + (radius * fraction * cos(angle)).toFloat(),
        center.y + (radius * fraction * sin(angle)).toFloat()
    )
}

private fun DrawScope.drawPolygon(
    center: Offset,
    radius: Float,
    fractions: List<Float>,
    color: Color,
    stroke: Stroke?
) {
    val path = Path()
    fractions.forEachIndexed { i, f ->
        val p = pointOn(center, radius, i, f)
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    path.close()
    if (stroke != null) drawPath(path, color, style = stroke) else drawPath(path, color)
}
