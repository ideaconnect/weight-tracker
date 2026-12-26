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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import tech.idct.weighttracker.domain.DayLog
import tech.idct.weighttracker.domain.KeypadEntry
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.components.BigFigure
import tech.idct.weighttracker.ui.components.BothEnds
import tech.idct.weighttracker.ui.components.Keypad
import tech.idct.weighttracker.ui.components.OverScreen
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.QuietButton
import tech.idct.weighttracker.ui.components.ScrollOverButtons
import tech.idct.weighttracker.ui.components.SteppedWeight
import tech.idct.weighttracker.ui.components.WeightKeypad
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.onItsLine
import tech.idct.weighttracker.ui.components.pane
import tech.idct.weighttracker.ui.components.rememberWeightInput
import tech.idct.weighttracker.ui.components.shortOfHeight
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme
import java.time.LocalDate
import java.time.LocalTime

/** A flat sheet at the bottom of the window, as the design draws it. What it holds is a [SheetPanel]; see [OverScreen]. */
@Composable
fun <T : Any> BottomSheetScaffold(open: T?, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
    OverScreen(open, onDismiss) { drawn ->
        AnimatedVisibility(
            visible = open != null,
            enter = slideInVertically { it },
            exit = slideOutVertically { it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .widthIn(max = WtDimens.contentWidth),
        ) { content(drawn) }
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
        if (!tight) Spacer(Modifier.height(14.dp))
        ScrollOverButtons(gap = gap - WtDimens.hairline, buttons = buttons, content = content)
    }
}

/**
 * One weight for one day: today, until another day is chosen from the calendar behind the date.
 * The muted figure and the sentence under it are about that day, see [DayLog] and [Format.logHint].
 */
@Composable
fun LogSheet(
    unit: WeightUnit,
    entries: List<WeightEntry>,
    today: LocalDate,
    /** In kilograms, as it is stored. */
    onSave: (kg: Float, day: LocalDate) -> Unit,
) {
    val colors = WtTheme.colors
    var typed by rememberSaveable { mutableStateOf("") }
    // Null for today, so that a sheet left open over midnight goes on to the new day.
    var pastDay by rememberSaveable { mutableStateOf<LocalDate?>(null) }
    val day = pastDay ?: today
    val log = remember(entries, day, today) { DayLog(entries, day, today) }
    val entry = KeypadEntry(typed, unit)
    val kg = entry.kg
    val short = shortOfHeight()

    SheetPanel(
        title = LOG_WEIGHT,
        tight = short,
        buttons = {
            PrimaryButton(label = "Save", enabled = kg != null, onClick = { kg?.let { onSave(it, day) } })
        },
    ) {
        BothEnds(Modifier.padding(top = 10.dp, bottom = if (short) 0.dp else 10.dp)) {
            Text(
                LOG_WEIGHT,
                style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium),
                color = colors.onSurface,
            )
            LogDay(day, today, onPick = { picked -> pastDay = picked.takeIf { it != today } })
        }

        BigFigure(
            typed.ifEmpty { log.example?.let { Units.format(it.kg, unit) } ?: "0.0" },
            unit.label,
            TextStyle(
                fontSize = if (short) 36.sp else 54.sp,
                fontWeight = FontWeight.Light,
                letterSpacing = (-2).sp,
            ),
            unitSize = 17.sp,
            gap = 8.dp,
            color = if (typed.isEmpty()) colors.muted else colors.onSurface,
            // Muted, a known weight is an example of what to type and not what was typed.
            spoken = if (typed.isEmpty()) "No weight typed yet" else null,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = if (short) 2.dp else 6.dp)
                .testTag("typed-weight"),
        )

        Text(
            Format.logHint(entry, log),
            style = TextStyle(fontSize = 12.sp),
            color = when {
                entry.isDeadEnd -> colors.behind
                log.farFrom(entry) != null -> colors.onSurface
                else -> colors.muted
            },
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 20.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Spacer(Modifier.height(if (short) 6.dp else 14.dp))
        Keypad { typed = entry.press(it).text }
    }
}

/** The day the weight goes to, and a tap on it is the way to another one. Today has a time as well. */
@Composable
private fun LogDay(day: LocalDate, today: LocalDate, onPick: (LocalDate) -> Unit) {
    val colors = WtTheme.colors
    val now = remember(today) { LocalTime.now() }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val moment = day.format(Format.isoDate) + if (day == today) " · ${now.format(Format.clock)}" else ""
    Row(
        modifier = Modifier
            .onItsLine()
            .testTag("log-day")
            .heightIn(min = WtDimens.touchTarget)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = "choose another day") { choosing = true }
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(WtIcons.Calendar, contentDescription = null, modifier = Modifier.size(18.dp), tint = colors.onTrack)
        Text(
            moment,
            style = TextStyle(fontFamily = RobotoMono, fontSize = 12.5.sp),
            color = if (day == today) colors.muted else colors.onSurface,
            modifier = Modifier.semantics { contentDescription = moment.replace(" · ", " at ") },
        )
    }
    if (choosing) {
        Calendar(
            shown = day,
            days = today.minusYears(YEARS_BACK)..today,
            onPick = {
                onPick(it)
                choosing = false
            },
            onDismiss = { choosing = false },
        )
    }
}

private const val LOG_WEIGHT = "Log weight"

/** How far back a day that was missed can be. */
private const val YEARS_BACK = 10L

/**
 * Section 7 Edit entry sheet: steppers of 0.1, the keypad after a tap on the figure, the
 * entry's date, and a line explaining the source consequence.
 */
@Composable
fun EditEntrySheet(
    entry: WeightEntry,
    /** The figure it opens on: the entry's own, or what it was set to before the bin was tapped. */
    openingKg: Float,
    unit: WeightUnit,
    /** Whether this phone has Health Connect. One that has not does not hear of it. */
    healthAvailable: Boolean,
    onSave: (Float) -> Unit,
    /** With the figure as it stands, for the reader who decides to keep the entry. */
    onDelete: (Float) -> Unit,
) {
    val colors = WtTheme.colors
    val weight = rememberWeightInput(entry.date, kg = openingKg, unit = unit)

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
                        .clickable(role = Role.Button) { onDelete(weight.settled) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(WtIcons.Delete, contentDescription = "Delete entry", Modifier.size(21.dp), tint = colors.behind)
                }
                PrimaryButton(
                    label = "Save changes",
                    icon = WtIcons.Check,
                    height = 50.dp,
                    enabled = weight.kg != null,
                    onClick = { weight.kg?.let(onSave) },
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

        SteppedWeight(
            weight,
            unit,
            TextStyle(fontSize = 44.sp, fontWeight = FontWeight.Light, letterSpacing = (-1.6).sp),
            unitSize = 15.sp,
            tag = "edited-weight",
            modifier = Modifier.padding(top = 18.dp),
        )
        WeightKeypad(weight, unit, Modifier.padding(top = 4.dp, bottom = 14.dp))

        // Section 4 rule 4: the edit sheet says the source consequence in plain words.
        Text(
            Format.sourceNote(entry.source, healthAvailable),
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
            listOf("Every widget size", "No ad banner", Format.LOCK_SCREEN_OFFER).forEach { line ->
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
