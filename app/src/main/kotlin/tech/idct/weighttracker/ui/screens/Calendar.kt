package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CalendarLocale
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerFormatter
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.theme.WtTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** What Material's calendar takes at least, whatever the window has. */
private val calendarWidth = 360.dp

/** Material's calendar in a dialog of our own: see [CalendarPanel]. */
@Composable
internal fun Calendar(
    shown: LocalDate,
    days: ClosedRange<LocalDate>,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CalendarPanel(shown, days, onPick, onDismiss)
    }
}

/**
 * One of [days]. The others are grey, and nothing else can be chosen by typing it either.
 *
 * Material's own dialog is 360 dp wide on every window, so a narrower phone lost a part of the
 * week at each side. Here all of it is drawn smaller instead, and what is too tall scrolls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarPanel(
    shown: LocalDate,
    days: ClosedRange<LocalDate>,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = WtTheme.colors
    val calendar = rememberDatePickerState(
        initialSelectedDateMillis = shown.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        yearRange = days.start.year..days.endInclusive.year,
        selectableDates = remember(days) { DaysIn(days) },
    )
    val chosen = calendar.selectedDateMillis?.let(::day)?.takeIf { it in days }
    BoxWithConstraints(Modifier.padding(8.dp), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val fit = (maxWidth / calendarWidth).coerceAtMost(1f)
        Column(
            Modifier
                .width(calendarWidth * fit)
                .clip(RoundedCornerShape(28.dp))
                .background(colors.surface)
                .semantics { paneTitle = "Pick a date" },
        ) {
            Box(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                CompositionLocalProvider(
                    // Its places are of a fixed size, so past 1.5x the name of the month was cut.
                    LocalDensity provides Density(density.density * fit, density.fontScale.coerceAtMost(1.5f)),
                ) {
                    DatePicker(state = calendar, dateFormatter = remember { IsoHeadline(DatePickerDefaults.dateFormatter()) })
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = { chosen?.let(onPick) }, enabled = chosen != null) { Text("Choose") }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private class DaysIn(private val days: ClosedRange<LocalDate>) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = day(utcTimeMillis) in days
}

/** The date over the calendar is written like the same date in the list behind it. */
@OptIn(ExperimentalMaterial3Api::class)
private class IsoHeadline(private val phones: DatePickerFormatter) : DatePickerFormatter by phones {
    override fun formatDate(dateMillis: Long?, locale: CalendarLocale, forContentDescription: Boolean) =
        if (dateMillis == null || forContentDescription) phones.formatDate(dateMillis, locale, forContentDescription)
        else day(dateMillis).format(Format.isoDate)
}

private fun day(utcMillis: Long): LocalDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
