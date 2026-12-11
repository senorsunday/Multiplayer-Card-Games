package com.cardgames.app.ui.theme

import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cardgames.app.R
import com.cardgames.app.data.AppThemeMode
import com.cardgames.app.data.CardBackPattern
import com.cardgames.app.data.TableFeltTheme

val DisplayFontFamily = FontFamily(
    Font(R.font.fraunces, FontWeight.Normal),
    Font(R.font.fraunces, FontWeight.SemiBold),
    Font(R.font.fraunces, FontWeight.Bold),
    Font(R.font.fraunces, FontWeight.ExtraBold)
)

val BodyFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

@Composable
fun CardGamesTheme(
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    highContrast: Boolean = false,
    reduceMotion: Boolean = false,
    feltTheme: TableFeltTheme = TableFeltTheme.EMERALD_FELT,
    cardBackPattern: CardBackPattern = CardBackPattern.CLASSIC_LATTICE,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val readSystemReduceMotion: () -> Boolean = {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f
            ) == 0f
        }.getOrDefault(false)
    }
    var systemReduceMotion by remember(context) { mutableStateOf(readSystemReduceMotion()) }
    // Follow changes to the system animation scale while this composition is active.
    DisposableEffect(context) {
        val resolver = context.contentResolver
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                systemReduceMotion = readSystemReduceMotion()
            }
        }
        val registered = runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE),
                false,
                observer
            )
        }.isSuccess
        systemReduceMotion = readSystemReduceMotion()
        onDispose {
            if (registered) runCatching { resolver.unregisterContentObserver(observer) }
        }
    }
    val effectiveReduceMotion = reduceMotion || systemReduceMotion

    val colorScheme = feltColorScheme(feltTheme, useDark, highContrast)

    CompositionLocalProvider(
        LocalReduceMotion provides effectiveReduceMotion,
        LocalHighContrast provides highContrast,
        LocalTableFeltTheme provides feltTheme,
        LocalCardBackPattern provides cardBackPattern
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = CardGamesTypography,
            shapes = CardGamesShapes,
            content = content
        )
    }
}
