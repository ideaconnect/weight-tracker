package tech.idct.weighttracker.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.ui.Tone

private val LocalWtColors: ProvidableCompositionLocal<WtColors> =
    staticCompositionLocalOf { DarkWtColors }

/** Accent for progress-carrying elements: green on or ahead of plan, amber behind. */
internal val LocalAccent: ProvidableCompositionLocal<AccentState> =
    staticCompositionLocalOf { AccentState(behind = false) }

data class AccentState(val behind: Boolean)

object WtTheme {
    val colors: WtColors
        @Composable @ReadOnlyComposable get() = LocalWtColors.current

    /**
     * The status colour. Everything progress-related uses this: chart line, band,
     * dots, progress bars, rings, percentage labels, projected finish (§6).
     */
    val accent: androidx.compose.ui.graphics.Color
        @Composable @ReadOnlyComposable get() =
            if (LocalAccent.current.behind) LocalWtColors.current.behind else LocalWtColors.current.onTrack

    val behind: Boolean
        @Composable @ReadOnlyComposable get() = LocalAccent.current.behind
}

/** The colour of a figure that is not about the plan: see [WtTheme.accent] for those that are. */
fun WtColors.of(tone: Tone): androidx.compose.ui.graphics.Color = when (tone) {
    Tone.NEUTRAL -> muted
    Tone.GOOD -> onTrack
    Tone.BAD -> behind
}

@Composable
fun isDark(choice: ThemeChoice): Boolean = when (choice) {
    ThemeChoice.DARK -> true
    ThemeChoice.LIGHT -> false
    ThemeChoice.SYSTEM -> isSystemInDarkTheme()
}

@Composable
fun WeightTrackerTheme(
    themeChoice: ThemeChoice = ThemeChoice.SYSTEM,
    behindPlan: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = isDark(themeChoice)
    val colors = if (dark) DarkWtColors else LightWtColors

    // Material 3 is used for its components, mapped onto the flat palette above. Every role a
    // component paints with is named: one left out is Material's own lavender.
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = colors.onTrack,
        onPrimary = colors.onAccent,
        primaryContainer = colors.onTrack,
        onPrimaryContainer = colors.onAccent,
        secondaryContainer = colors.surfaceAlt,
        onSecondaryContainer = colors.onSurface,
        background = colors.background,
        onBackground = colors.onSurface,
        surface = colors.surface,
        onSurface = colors.onSurface,
        surfaceVariant = colors.surfaceAlt,
        onSurfaceVariant = colors.muted,
        surfaceTint = colors.surface,
        surfaceContainerLowest = colors.surface,
        surfaceContainerLow = colors.surface,
        surfaceContainer = colors.surface,
        surfaceContainerHigh = colors.surface,
        surfaceContainerHighest = colors.surfaceAlt,
        outline = colors.outline,
        outlineVariant = colors.outline,
        error = colors.behind,
        scrim = colors.scrim,
    )

    CompositionLocalProvider(
        LocalWtColors provides colors,
        LocalAccent provides AccentState(behindPlan),
        // Black unless somebody says so, and then an arrow of the calendar is lost in the dark.
        LocalContentColor provides colors.onSurface,
    ) {
        MaterialTheme(colorScheme = scheme, typography = WtTypography, content = content)
    }
}
