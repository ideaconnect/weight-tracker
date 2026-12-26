package tech.idct.weighttracker.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.components.BigFigure
import tech.idct.weighttracker.ui.components.BothEnds
import tech.idct.weighttracker.ui.components.Glyph
import tech.idct.weighttracker.ui.components.OverScreen
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.QuietButton
import tech.idct.weighttracker.ui.components.ScrollOverButtons
import tech.idct.weighttracker.ui.components.StepperButton
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.pane
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme
import java.time.LocalDate
import java.time.LocalTime

/** A flat sheet at the bottom of the window, as the design draws it. What it holds is a [SheetPanel]. */
@Composable
fun BottomSheetScaffold(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    OverScreen(visible, onDismiss) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .widthIn(max = WtDimens.contentWidth),
        ) { content() }
    }
}

/** One sheet. [title] is what a screen reader says when it opens; for [buttons] see [ScrollOverButtons]. */
@Composable
fun SheetPanel(
    title: String,
    buttons: @Composable ColumnScope.() -> Unit,
    /** Between what scrolls and the buttons. */
    gap: Dp = 14.dp,
    /** With less air above and below it, where the window is short. */
    tight: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = WtTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = WtDimens.sheetRadius, topEnd = WtDimens.sheetRadius))
            .background(colors.surface)
            .pane(title)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(horizontal = 20.dp)
            .padding(top = 12.dp, bottom = if (tight) 12.dp else 22.dp),
    ) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .width(34.dp)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.outline)
        )
        Spacer(Modifier.height(if (tight) 6.dp else 14.dp))
        ScrollOverButtons(gap = gap - WtDimens.hairline, buttons = buttons, content = content)
    }
}

/** What a keypad key is, for a reader who cannot see the glyph on it. */
private fun spokenKey(key: String) = when (key) {
    "⌫" -> "delete the last digit"
    "." -> "decimal point"
    else -> key
}

/** What stands in the display once [key] was pressed over [typed]. */
private fun afterKey(typed: String, key: String): String = when {
    key == "⌫" -> typed.dropLast(1)
    key == "." && typed.contains('.') -> typed
    key == "." && typed.isEmpty() -> "0."
    // One decimal is what is kept, so a second one is not taken.
    typed.substringAfter('.', "").isNotEmpty() -> typed
    typed.replace(".", "").length >= 4 -> typed
    else -> typed + key
}

/**
 * Whether the log sheet has to save height: in half of a split screen, and on a small phone
 * whose text is large. The display and the keys give way, so that both stay in sight together.
 */
@Composable
private fun shortOfHeight(): Boolean {
    val height = LocalWindowInfo.current.containerSize.height
    return with(LocalDensity.current) { height.toDp() < 560.dp * fontScale }
}

/**
 * The placeholder shows yesterday's weight; the hint validates plausibility.
 */
@Composable
fun LogSheet(
    unit: WeightUnit,
    lastKnownKg: Float?,
    /** [Format.lastWeighIn]: "Yesterday you were …", or the ISO date when older. */
    lastWeighIn: String?,
    today: LocalDate,
    onSave: (Float) -> Unit,
) {
    val colors = WtTheme.colors
    var typed by rememberSaveable { mutableStateOf("") }
    val now = remember { LocalTime.now() }
    val short = shortOfHeight()

    val parsed = typed.toFloatOrNull()
    val valid = parsed != null && Units.isPlausible(parsed, unit)
    val display = if (typed.isEmpty()) {
        lastKnownKg?.let { Units.format(it, unit) } ?: "0.0"
    } else {
        typed
    }
    val hint = when {
        typed.isEmpty() -> lastWeighIn ?: "Enter today's weight in ${unit.label}"
        valid -> "Saves to today, ${today.format(Format.isoDate)}"
        else -> "Enter a plausible weight"
    }

    SheetPanel(
        title = LOG_WEIGHT,
        tight = short,
        buttons = {
            PrimaryButton(label = "Save", enabled = valid, onClick = { parsed?.let(onSave) })
        },
    ) {
        BothEnds {
            Text(
                LOG_WEIGHT,
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                color = colors.onSurface,
            )
            Text(
                "${today.format(Format.isoDate)} · ${now.format(Format.clock)}",
                style = TextStyle(fontFamily = RobotoMono, fontSize = 12.5.sp),
                color = colors.muted,
                modifier = Modifier.semantics {
                    contentDescription =
                        "${today.format(Format.isoDate)} at ${now.format(Format.clock)}"
                },
            )
        }

        BigFigure(
            display,
            unit.label,
            TextStyle(
                fontSize = if (short) 36.sp else 54.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-2).sp,
            ),
            unitSize = 17.sp,
            gap = 8.dp,
            color = if (typed.isEmpty()) colors.muted else colors.onSurface,
            // Muted, the last known weight is an example of what to type and not what was typed.
            spoken = if (typed.isEmpty()) "No weight typed yet" else null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (short) 4.dp else 10.dp, bottom = 6.dp)
                .testTag("typed-weight"),
        )

        Text(
            hint,
            style = TextStyle(fontSize = 12.sp),
            color = if (typed.isNotEmpty() && !valid) colors.behind else colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 20.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Spacer(Modifier.height(if (short) 6.dp else 14.dp))
        Keypad(keyHeight = if (short) WtDimens.touchTarget else 52.dp) { typed = afterKey(typed, it) }
    }
}

private const val LOG_WEIGHT = "Log weight"

private val keyRows = listOf("123", "456", "789", ".0⌫").map { row -> row.map(Char::toString) }

@Composable
private fun Keypad(keyHeight: Dp, onKey: (String) -> Unit) {
    val colors = WtTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        keyRows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { key ->
                    Box(
                        modifier = Modifier
                            // Named because the digit alone is not enough to find a key: the
                            // same digit may stand in the display.
                            .testTag("key-$key")
                            // The backspace key is a glyph and nothing else: a control with
                            // nothing to announce is the one accessibility failure that stops
                            // somebody using the app rather than merely puzzling them.
                            .semantics { contentDescription = spokenKey(key) }
                            .weight(1f)
                            .height(keyHeight)
                            .clip(shape)
                            .background(if (key == "⌫") Color.Transparent else colors.surfaceAlt)
                            .border(WtDimens.hairline, colors.outline, shape)
                            .clickable(role = Role.Button) { onKey(key) },
                        contentAlignment = Alignment.Center,
                    ) { Glyph(key, 21.sp) }
                }
            }
        }
    }
}

/**
 * Section 7 Edit entry sheet: steppers of 0.1, the entry's date, and a line
 * explaining the source consequence.
 */
@Composable
fun EditEntrySheet(
    entry: WeightEntry,
    unit: WeightUnit,
    onSave: (Float) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = WtTheme.colors
    var kg by rememberSaveable(entry.date) { mutableFloatStateOf(entry.kg) }
    fun nudge(steps: Float) {
        kg = Units.stepped(kg, steps, unit)
    }

    SheetPanel(
        title = "Edit entry",
        gap = 16.dp,
        buttons = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp, 50.dp)
                        .clip(RoundedCornerShape(25.dp))
                        .border(WtDimens.hairline, colors.outline, RoundedCornerShape(25.dp))
                        .clickable(role = Role.Button, onClick = onDelete),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(WtIcons.Delete, contentDescription = "Delete entry", Modifier.size(21.dp), tint = colors.behind)
                }
                PrimaryButton(
                    label = "Save changes",
                    icon = WtIcons.Check,
                    height = 50.dp,
                    onClick = { onSave(kg) },
                    modifier = Modifier.weight(1f),
                )
            }
        },
    ) {
        BothEnds {
            Text(
                "Edit entry",
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                color = colors.onSurface,
            )
            Text(
                entry.date.format(Format.isoDate),
                style = TextStyle(fontFamily = RobotoMono, fontSize = 12.5.sp),
                color = colors.muted,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 22.dp, bottom = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepperButton("−", { nudge(-0.1f) }, description = "Lower by 0.1")
            BigFigure(
                Units.format(kg, unit),
                unit.label,
                TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Light, letterSpacing = (-1.6).sp),
                unitSize = 15.sp,
                gap = 7.dp,
                modifier = Modifier.weight(1f),
            )
            StepperButton("+", { nudge(0.1f) }, description = "Raise by 0.1")
        }

        // Section 4 rule 4: the edit sheet says the source consequence in plain words.
        Text(
            if (entry.source == EntrySource.MANUAL) {
                "Entered by hand. Health Connect will not overwrite it."
            } else {
                "Came from Health Connect. Editing makes it a manual entry, which wins from now on."
            },
            style = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
            color = colors.muted,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * Section 7 Paywall: what the payment covers, one price, no tiers. Section 10
 * requires the same wording here as in the gallery button and the Settings row.
 */
@Composable
fun PaywallSheet(
    price: String?,
    /** Play did not answer, so the button asks it again. */
    unreachable: Boolean,
    /** It was paid for once, and Play does not list the purchase any more. */
    takenBack: Boolean,
    message: String?,
    onBuy: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = WtTheme.colors
    val title = "Widgets on your home screen"
    SheetPanel(
        title = title,
        gap = 18.dp,
        buttons = {
            PrimaryButton(
                label = when {
                    unreachable -> "Try again"
                    price != null -> "Unlock for $price"
                    else -> "Unlock widgets"
                },
                icon = WtIcons.LockOpen,
                height = 54.dp,
                onClick = onBuy,
            )
            QuietButton("Keep using the free version", onClick = onDismiss, fontSize = 13.5.sp)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                title,
                style = TextStyle(fontSize = 24.sp, lineHeight = 30.sp, letterSpacing = (-0.5).sp),
                color = colors.onSurface,
            )
            Text(
                if (takenBack) {
                    "Google Play no longer lists your purchase, which is what a refund does. " +
                        "If you paid with another Google account, don't pay again yet. Google Play " +
                        "finds the purchase once it uses that account for this app, so add it to " +
                        "this phone and open the app again first."
                } else {
                    "One payment, yours for good. It also switches the ad banner off everywhere in the app."
                },
                style = TextStyle(fontSize = 13.5.sp, lineHeight = 21.sp),
                color = if (takenBack) colors.onSurface else colors.muted,
            )
        }
        Spacer(Modifier.height(18.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(WtDimens.cardRadius))
                .background(colors.outline)
                .border(WtDimens.hairline, colors.outline, RoundedCornerShape(WtDimens.cardRadius)),
            verticalArrangement = Arrangement.spacedBy(WtDimens.hairline),
        ) {
            listOf("Every widget size", "No ad banner", "Lock screen glance").forEach { line ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceAlt)
                        .padding(horizontal = 15.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(colors.onTrack))
                    Text(line, style = TextStyle(fontSize = 13.5.sp), color = colors.onSurface)
                }
            }
        }
        if (message != null) {
            Text(
                message,
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 18.sp),
                color = colors.behind,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                textAlign = TextAlign.Center,
            )
        }
    }
}
