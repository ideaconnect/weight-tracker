package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.math.max
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanPace
import tech.idct.weighttracker.domain.StartWeightNeed
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.DEFAULT_START_KG
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.PlanDraft
import tech.idct.weighttracker.ui.components.BigFigure
import tech.idct.weighttracker.ui.components.BothEnds
import tech.idct.weighttracker.ui.components.EqualParts
import tech.idct.weighttracker.ui.components.IconTapTarget
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.SegmentedControl
import tech.idct.weighttracker.ui.components.StepperButton
import tech.idct.weighttracker.ui.components.WtCard
import tech.idct.weighttracker.ui.components.WtChip
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.choice
import tech.idct.weighttracker.ui.components.page
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/**
 * Section 7 Plan edit: target stepper of 0.5, the three-way mode control, then
 * either date options (each showing the pace it implies) or pace options (showing
 * the date it implies).
 */
@Composable
fun PlanEditScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onSave: (
        targetKg: Float,
        mode: PlanMode,
        targetDate: LocalDate?,
        ratePerWeek: Float?,
    ) -> Unit,
    /**
     * A plan that does not exist yet. The starting weight is not settled here: §3
     * pins it to today's, which the start dialog establishes, so all this screen
     * hands over is what it did settle.
     */
    onStart: (PlanDraft) -> Unit,
    /**
     * Set when the plan on file is being replaced rather than edited — from the
     * trophy screen, or from a deadline that went by. The old plan supplies the
     * goal to aim at again; everything else begins today.
     */
    restart: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val unit = state.settings.unit
    // What is being edited, if anything: a restart keeps the goal in view but not
    // the pinned origin, because a new plan starts today by definition.
    val plan = state.plan.takeIf { !restart }
    // A plan that stopped or ran out of time is replaced by the one suggested for it, not
    // by the figures that failed: on a stopped one they are the figures "Change it" was
    // tapped under, and on a missed one the old date is past and the first of the usual
    // dates can be two months away for the half kilo that is left.
    val goalBasis = state.stats?.takeIf { restart && (it.stopped || it.missed) }
        ?.let { PlanMath.suggest(it).plan } ?: state.plan
    val today = state.today
    val currentKg = state.currentKg ?: plan?.startKg ?: DEFAULT_START_KG

    var targetKg by rememberSaveable { mutableFloatStateOf(goalBasis?.targetKg ?: (currentKg - 5f)) }
    var mode by rememberSaveable { mutableStateOf(goalBasis?.mode ?: PlanMode.BY_DATE) }
    // Never adopt a stored date that has already gone by. §13 routes users here
    // precisely because the target date has passed, and offering it back as the
    // selected option made every derived figure divide by a clamped single day.
    var targetDate by rememberSaveable {
        mutableStateOf(
            goalBasis?.targetDate?.takeIf { it.isAfter(today) } ?: defaultDateOptions(today).first()
        )
    }
    var ratePerWeek by rememberSaveable { mutableFloatStateOf(goalBasis?.ratePerWeek ?: 0.34f) }
    var showDatePicker by remember { mutableStateOf(false) }

    val dateOptions = remember(today, targetDate) {
        (defaultDateOptions(today) + targetDate).distinct().sorted()
    }
    // The plan as this edit would leave it, unless that plan would be over already: then
    // the same figures start a new one from today. See PlanMath.overOnceSaved.
    val edited = plan?.edited(targetKg, mode, targetDate, ratePerWeek)
        ?.takeIf { !PlanMath.overOnceSaved(it, plan, state.entries, today) }
    // Where the plan line begins: pinned for an existing plan, today for a new one, whose
    // weight is provisional here and confirmed by the start dialog before it is saved.
    val startKg = edited?.startKg ?: currentKg
    val planStart = edited?.startDate ?: today

    // What this draft would be if it were saved, read exactly as a saved plan is
    // read: PlanMath builds it and PlanMath grades it, so the figure quoted here is
    // the figure Home prints tomorrow morning.
    val draft = remember(planStart, startKg, targetKg, mode, targetDate, ratePerWeek) {
        PlanMath.draftStats(planStart, startKg, targetKg, mode, targetDate, ratePerWeek)
    }
    val energy = Format.draftEnergy(draft)
    // §13's rule about the target, and the one PLAN/03 adds: a plan whose own pace
    // has already run past what the app will put a number on is not a plan, it is a
    // sentence the home screen would have to print every morning. Refused here, at
    // the moment it can still be changed, rather than diagnosed on day five.
    // The first rule waits for a start weight that is known: judged on the last weigh-in, it
    // shut out somebody who once stopped at 75.0, is back at 77.5 and wants 75.0 again.
    val startIsKnown = edited != null ||
        PlanMath.startWeightNeed(state.entries, today) == StartWeightNeed.READY
    val error = PlanMath.validateTarget(startKg, targetKg).takeIf { startIsKnown }
        ?: if (draft.pace == PlanPace.OUT_OF_REACH) energy else null

    Column(
        modifier = modifier
            .page(rememberScrollState())
            .padding(horizontal = WtDimens.screenPadding)
            .padding(top = 10.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(WtDimens.cardGap + 2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(top = 2.dp),
        ) {
            IconTapTarget(WtIcons.ArrowBack, onBack, contentDescription = "Back")
            Text(
                if (restart) "A new plan" else "Your goal",
                style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.3).sp),
                color = colors.onSurface,
            )
        }

        // Target weight.
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(
                "Target weight",
                style = TextStyle(fontSize = 12.sp),
                color = colors.muted,
                modifier = Modifier.padding(start = 4.dp),
            )
            WtCard(contentPadding = 16.dp) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StepperButton(
                        "−",
                        { targetKg = Units.stepped(targetKg, -0.5f, unit) },
                        description = "Lower the target by 0.5",
                    )
                    BigFigure(
                        Units.format(targetKg, unit),
                        unit.label,
                        style = bigFigure,
                        unitSize = 14.sp,
                        modifier = Modifier.weight(1f),
                    )
                    StepperButton(
                        "+",
                        { targetKg = Units.stepped(targetKg, 0.5f, unit) },
                        description = "Raise the target by 0.5",
                    )
                }
            }
            Text(
                modifier = Modifier
                    .padding(start = 4.dp)
                    .semantics {
                        // The refusal is the same sentence, and carries the same "≈"
                        // and spaced slash into the one place it is printed in red.
                        if (draft.pace == PlanPace.OUT_OF_REACH) {
                            Format.spokenDraftEnergy(draft)?.let { contentDescription = it }
                        }
                    },
                text = error ?: if (edited != null) {
                    "Starting from ${Units.formatWithUnit(startKg, unit)} on " +
                        "${planStart.format(Format.isoDate)}."
                } else if (plan != null) {
                    "Counted from ${plan.startDate.format(Format.isoDate)} this plan would " +
                        "already be over, so it starts again from today."
                } else {
                    // §3 pins the start to today's weight, and the next screen is
                    // where that weight is settled — so this does not promise one.
                    "Starts today, from what you weigh today. Saving asks for it."
                },
                style = TextStyle(fontSize = 11.5.sp),
                color = if (error != null) colors.behind else colors.muted,
            )
        }

        // Mode.
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(
                "What should stay fixed?",
                style = TextStyle(fontSize = 12.sp),
                color = colors.muted,
                modifier = Modifier.padding(start = 4.dp),
            )
            SegmentedControl(
                options = listOf("By a date", "At a pace", "No deadline"),
                selectedIndex = when (mode) {
                    PlanMode.BY_DATE -> 0
                    PlanMode.AT_PACE -> 1
                    PlanMode.NO_DEADLINE -> 2
                },
                onSelect = {
                    mode = when (it) {
                        0 -> PlanMode.BY_DATE
                        1 -> PlanMode.AT_PACE
                        else -> PlanMode.NO_DEADLINE
                    }
                },
            )
        }

        when (mode) {
            PlanMode.BY_DATE -> {
                // Two different figures, and they are not interchangeable: what the user
                // must do from today, and what the plan line itself runs at.
                val days = max(1, ChronoUnit.DAYS.between(today, targetDate).toInt())
                val impliedPerDay = abs(currentKg - targetKg) / days
                val planSpan = max(1, ChronoUnit.DAYS.between(planStart, targetDate).toInt())
                val planPerDay = abs(startKg - targetKg) / planSpan
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(
                        "Reach it by",
                        style = TextStyle(fontSize = 12.sp),
                        color = colors.muted,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    WtCard(modifier = Modifier.selectableGroup(), contentPadding = 8.dp) {
                        dateOptions.forEach { option ->
                            // From the PINNED origin, because that is what the dashed plan
                            // line is drawn from. Measuring from today instead quotes a
                            // pace the chart never draws once any progress has been made.
                            val optionSpan = max(1, ChronoUnit.DAYS.between(planStart, option).toInt())
                            val perWeek = abs(startKg - targetKg) / optionSpan * 7f
                            DateOptionRow(
                                date = option.format(Format.isoDate),
                                note = "${Units.format(perWeek, unit, 2)} ${unit.label}/wk",
                                selected = option == targetDate,
                                onClick = { targetDate = option },
                            )
                        }
                        DateOptionRow(
                            date = "Pick a date",
                            note = "",
                            selected = null,
                            onClick = { showDatePicker = true },
                        )
                    }
                    WtCard(background = colors.surfaceAlt, radius = WtDimens.rowRadius, contentPadding = 15.dp) {
                        Text(
                            "${Units.format(impliedPerDay, unit, 2)} ${unit.label} per day from today",
                            style = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "The plan line runs at ${Units.format(planPerDay * 7f, unit, 2)} " +
                                "${unit.label} a week, drawn on the chart as the dashed line.",
                            style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                            color = colors.muted,
                        )
                    }
                }
            }

            PlanMode.AT_PACE -> {
                // Asked of PlanMath rather than recomputed, so the date previewed here is
                // the date the saved plan derives. Truncating where PlanMath rounds put
                // the preview a day early.
                val impliedDate = PlanMath.targetDate(
                    PlanMath.newPlan(
                        today = planStart,
                        startKg = startKg,
                        targetKg = targetKg,
                        mode = PlanMode.AT_PACE,
                        targetDate = null,
                        ratePerWeek = ratePerWeek,
                    )
                ) ?: planStart
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(
                        "Pace per week",
                        style = TextStyle(fontSize = 12.sp),
                        color = colors.muted,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                    WtCard(contentPadding = 16.dp) {
                        BigFigure(
                            Units.format(ratePerWeek, unit, 2),
                            "${unit.label} / week",
                            style = bigFigure,
                            unitSize = 14.sp,
                            modifier = Modifier.fillMaxWidth(),
                            gap = 8.dp,
                            spoken = "${Units.format(ratePerWeek, unit, 2)} ${unit.label} a week",
                        )
                        Spacer(Modifier.height(14.dp))
                        EqualParts(gap = 8.dp, lineGap = 0.dp, modifier = Modifier.selectableGroup()) {
                            paceOptions(unit).forEach { candidate ->
                                WtChip(
                                    label = Units.format(candidate, unit, 2),
                                    selected = abs(ratePerWeek - candidate) < 0.01f,
                                    onClick = { ratePerWeek = candidate },
                                    fillWidth = true,
                                )
                            }
                        }
                    }
                    WtCard(background = colors.surfaceAlt, radius = WtDimens.rowRadius, contentPadding = 15.dp) {
                        Text(
                            "Target reached around ${impliedDate.format(Format.isoDate)}",
                            style = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                            color = colors.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Fixing the pace lets the date move. The chart still draws the plan line.",
                            style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                            color = colors.muted,
                        )
                    }
                }
            }

            PlanMode.NO_DEADLINE -> {
                WtCard(background = colors.surfaceAlt, radius = WtDimens.rowRadius, contentPadding = 16.dp) {
                    Text(
                        "No daily rate, no plan line",
                        style = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
                        color = colors.onSurface,
                    )
                    Spacer(Modifier.height(7.dp))
                    Text(
                        "The chart shows your actual weight, the target as a flat line, and how far " +
                            "you are from it. Nothing tells you to hurry.",
                        style = TextStyle(fontSize = 12.5.sp, lineHeight = 20.sp),
                        color = colors.muted,
                    )
                }
            }
        }

        // The plan's own daily energy, under the controls that decide it and above the
        // button that commits it. Amber is colors.behind used as a warning, never
        // WtTheme.accent — see CLAUDE.md, "The energy figure": accent would be green
        // on a draft that is somehow on track while asking for the impossible.
        if (energy != null && error == null) {
            Text(
                energy,
                style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
                color = if (draft.pace == PlanPace.STEADY) colors.muted else colors.behind,
                modifier = Modifier
                    .padding(horizontal = 4.dp)
                    .semantics {
                        Format.spokenDraftEnergy(draft)?.let { contentDescription = it }
                    },
            )
        }
        Spacer(Modifier.height(4.dp))
        PrimaryButton(
            label = if (edited == null) "Start this plan" else "Save plan",
            icon = if (edited == null) WtIcons.Flag else WtIcons.Check,
            enabled = error == null,
            onClick = {
                val target = Units.asShown(targetKg, unit)
                val date = if (mode == PlanMode.BY_DATE) targetDate else null
                val rate = if (mode == PlanMode.AT_PACE) ratePerWeek else null
                // Editing keeps the pinned origin (§3); starting has to establish it.
                if (edited == null) onStart(PlanDraft(target, mode, date, rate, state.currentKg))
                else onSave(target, mode, date, rate)
            },
        )
    }

    if (showDatePicker) {
        Calendar(
            shown = targetDate,
            onPick = { picked ->
                if (picked.isAfter(today)) targetDate = picked
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }
}

private val bigFigure = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp)

/** What Material's calendar takes at least, whatever the window has. */
private val calendarWidth = 360.dp

/** Material's calendar in a dialog of our own: see [CalendarPanel]. */
@Composable
internal fun Calendar(
    shown: LocalDate,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    allowed: ClosedRange<LocalDate> = LocalDate.MIN..LocalDate.MAX,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        CalendarPanel(shown, onPick, onDismiss, allowed)
    }
}

/** The days in [allowed] can be chosen, and the others are there to be seen. */
@OptIn(ExperimentalMaterial3Api::class)
private class DaysIn(private val allowed: ClosedRange<LocalDate>) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long) = dayOf(utcTimeMillis) in allowed
    override fun isSelectableYear(year: Int) = year in allowed.start.year..allowed.endInclusive.year
}

/** Material's calendar counts its days in UTC. */
private fun dayOf(utcTimeMillis: Long): LocalDate =
    Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate()

/**
 * Material's own dialog is 360 dp wide on every window, so a narrower phone lost a part of the
 * week at each side. Here all of it is drawn smaller instead, and what is too tall scrolls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CalendarPanel(
    shown: LocalDate,
    onPick: (LocalDate) -> Unit,
    onDismiss: () -> Unit,
    allowed: ClosedRange<LocalDate> = LocalDate.MIN..LocalDate.MAX,
) {
    val colors = WtTheme.colors
    val calendar = rememberDatePickerState(
        initialSelectedDateMillis = shown.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = remember(allowed) { DaysIn(allowed) },
    )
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
                    DatePicker(
                        state = calendar,
                        colors = DatePickerDefaults.colors(containerColor = colors.surface),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                TextButton(onClick = {
                    val day = calendar.selectedDateMillis?.let(::dayOf)
                    if (day == null) onDismiss() else onPick(day)
                }) { Text("Choose") }
            }
        }
    }
}

/** [selected] is null on the row that opens the calendar: see [choice]. */
@Composable
private fun DateOptionRow(date: String, note: String, selected: Boolean?, onClick: () -> Unit) {
    val colors = WtTheme.colors
    val chosen = selected == true
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = WtDimens.touchTarget)
            .clip(RoundedCornerShape(11.dp))
            .background(if (chosen) colors.surfaceAlt else Color.Transparent)
            .choice(selected, onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        BothEnds {
            Text(
                date,
                style = TextStyle(fontFamily = RobotoMono, fontSize = 14.sp),
                color = if (chosen) colors.onSurface else colors.muted,
            )
            if (note.isNotEmpty()) {
                Text(
                    note,
                    style = TextStyle(fontSize = 12.5.sp),
                    color = if (chosen) colors.onSurface.copy(alpha = 0.7f) else colors.muted,
                )
            }
        }
    }
}

/** Four month-end options, far enough apart that the implied paces differ usefully. */
private fun defaultDateOptions(today: LocalDate): List<LocalDate> =
    listOf(2L, 3L, 4L, 6L).map { today.plusMonths(it).with(TemporalAdjusters.lastDayOfMonth()) }

/** Kilograms a week, each a round figure in the unit it is offered in. */
private fun paceOptions(unit: WeightUnit): List<Float> = when (unit) {
    WeightUnit.KG -> listOf(0.25f, 0.34f, 0.5f, 0.7f)
    WeightUnit.LB -> listOf(0.5f, 0.75f, 1f, 1.5f).map { Units.fromDisplay(it, unit) }
}
