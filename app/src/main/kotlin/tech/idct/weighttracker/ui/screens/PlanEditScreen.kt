package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.launch
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.StartWeightNeed
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.PlanDraft
import tech.idct.weighttracker.ui.PlanNote
import tech.idct.weighttracker.ui.USUAL_DATE
import tech.idct.weighttracker.ui.components.BigFigure
import tech.idct.weighttracker.ui.components.BothEnds
import tech.idct.weighttracker.ui.components.EqualParts
import tech.idct.weighttracker.ui.components.IconTapTarget
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.QuietButton
import tech.idct.weighttracker.ui.components.SegmentedControl
import tech.idct.weighttracker.ui.components.SteppedWeight
import tech.idct.weighttracker.ui.components.WeightKeypad
import tech.idct.weighttracker.ui.components.WtCard
import tech.idct.weighttracker.ui.components.WtChip
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.choice
import tech.idct.weighttracker.ui.components.page
import tech.idct.weighttracker.ui.components.rememberWeightInput
import tech.idct.weighttracker.ui.effort
import tech.idct.weighttracker.ui.openingDraft
import tech.idct.weighttracker.ui.refusal
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme

/**
 * Section 7 Plan edit: the target, the three-way mode control, then either date options (each
 * showing the pace it implies) or pace options (showing the date it implies).
 */
@Composable
fun PlanEditScreen(
    state: AppUiState,
    onBack: () -> Unit,
    onSave: (PlanDraft) -> Unit,
    /**
     * A plan that does not exist yet. The starting weight is not settled here: §3
     * pins it to today's, which the start dialog establishes, so all this screen
     * hands over is what it did settle.
     */
    onStart: (PlanDraft) -> Unit,
    onRemove: () -> Unit,
    /**
     * Set when the plan on file is being replaced rather than edited: after an ending, or
     * instead of a plan that has stopped. A running one is started over from this screen.
     */
    restart: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = WtTheme.colors
    val unit = state.settings.unit
    val today = state.today
    var startsAgain by rememberSaveable { mutableStateOf(restart) }
    // What is being edited, if anything: a new plan keeps the goal in view but not
    // the pinned origin, because it starts today by definition.
    val plan = state.plan.takeIf { !startsAgain }

    val opening = remember { state.openingDraft(restart) }
    val target = rememberWeightInput(kg = opening.targetKg, unit = unit)
    // Half typed it is no weight, and everything below goes on with the one there was.
    val targetKg = Units.asShown(target.kg ?: target.settledKg, unit)
    var mode by rememberSaveable { mutableStateOf(opening.mode) }
    var ratePerWeek by rememberSaveable { mutableFloatStateOf(opening.ratePerWeek ?: DEFAULT_PACE) }
    // Null until somebody picks one, so that the date offered goes with the goal as it is set.
    // One that has gone by counts for nothing: section 13 sends users here because it has.
    var pickedDate by rememberSaveable { mutableStateOf(opening.targetDate) }
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    // Without any weight there is no distance either, and no figure is made up for one.
    val currentKg = state.currentKg ?: plan?.startKg ?: targetKg
    val offered = PlanMath.dateOptions(
        plan?.startDate ?: today, plan?.startKg ?: currentKg, currentKg, targetKg, today,
    )
    // Where the distance is not known yet, neither is the date: it is set with the weight.
    val waitsForWeight = plan == null && PlanMath.validateTarget(currentKg, targetKg) != null
    val targetDate = pickedDate?.takeIf { it > today } ?: offered[USUAL_DATE].takeIf { !waitsForWeight }

    // The plan as this edit would leave it, unless that plan would be over already: then
    // the same figures start a new one from today. See PlanMath.overOnceSaved.
    val edited = plan?.edited(targetKg, mode, targetDate, ratePerWeek)
        ?.takeIf { !PlanMath.overOnceSaved(it, plan, state.entries, today) }
    // A new one begins at a weight that is provisional here and confirmed by the start dialog.
    val draft = edited ?: PlanMath.newPlan(today, currentKg, targetKg, mode, targetDate, ratePerWeek)
    val nowhere = PlanMath.validateTarget(draft.startKg, targetKg) != null
    // The weight there is meets an easier goal already, and then nothing is asked for from today.
    val met = edited != null && PlanMath.stats(edited, state.entries, today).reached

    // A goal at the start weight is refused only where that weight is known: judged on the last
    // weigh-in, it shut out somebody who once stopped at 75.0, is back at 77.5 and wants 75.0 again.
    val startIsKnown = edited != null ||
        PlanMath.startWeightNeed(state.entries, today) == StartWeightNeed.READY
    val problem = refusal(draft).takeIf { startIsKnown || !nowhere }

    val scroll = rememberScrollState()
    val onThisScreen = rememberCoroutineScope()

    Column(
        modifier = modifier
            .page(scroll)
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
                if (startsAgain) "A new plan" else "Your goal",
                style = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Medium, letterSpacing = (-0.3).sp),
                color = colors.onSurface,
            )
        }

        Field("Target weight") {
            WtCard(contentPadding = 16.dp) {
                SteppedWeight(
                    target,
                    unit,
                    bigFigure,
                    unitSize = 14.sp,
                    tag = "target-weight",
                    stepLabel = "0.5",
                    onStep = { direction -> target.change { Units.toNextHalf(it, direction, unit) } },
                )
                WeightKeypad(target, unit, Modifier.padding(top = 8.dp))
            }
            PlanNoteText(
                problem ?: PlanNote(
                    listOfNotNull(
                        Format.planSentence(draft, unit).takeIf { !nowhere },
                        when {
                            edited != null -> "Starting from ${Units.formatWithUnit(draft.startKg, unit)} on " +
                                "${draft.startDate.format(Format.isoDate)}."
                            plan != null -> "Counted from ${plan.startDate.format(Format.isoDate)} this plan " +
                                "would already be over, so it starts again from today."
                            startIsKnown -> "Starts today, from the ${Units.formatWithUnit(currentKg, unit)} you logged."
                            else -> "Starts today. You will be asked what you weigh."
                        },
                    ).joinToString(" ")
                ),
                Modifier.padding(horizontal = 4.dp),
            )
        }

        Field("What should stay fixed?") {
            SegmentedControl(
                options = PlanMode.entries.map { it.label },
                selectedIndex = PlanMode.entries.indexOf(mode),
                onSelect = { mode = PlanMode.entries[it] },
            )
        }

        when (mode) {
            PlanMode.BY_DATE -> Field("Reach it by") {
                WtCard(modifier = Modifier.selectableGroup(), contentPadding = 8.dp) {
                    (offered + listOfNotNull(targetDate)).distinct().sorted().forEach { option ->
                        // From the PINNED origin, because that is what the dashed plan
                        // line is drawn from. Measuring from today instead quotes a
                        // pace the chart never draws once any progress has been made.
                        val perWeek = PlanMath.asked(draft.copy(targetDate = option)).planRatePerDay * 7f
                        DateOptionRow(
                            date = option.format(Format.isoDate),
                            note = if (nowhere) "" else "${Format.rate(perWeek, unit)}/wk",
                            selected = option == targetDate,
                            onClick = { pickedDate = option },
                        )
                    }
                    DateOptionRow(
                        date = "Pick a date",
                        note = "",
                        selected = null,
                        onClick = { showDatePicker = true },
                    )
                }
                if (targetDate == null) {
                    Consequence(
                        "The date follows from what you weigh",
                        "Pick one, or start without: with your weight it is set for about " +
                            "${Units.formatWithUnit(PlanMath.OFFERED_PACES[USUAL_DATE], unit)} a week.",
                    )
                } else if (met) {
                    GoalIsMet()
                } else if (!nowhere) {
                    // Two different figures, and they are not interchangeable: what the user
                    // must do from today, and what the plan line itself runs at.
                    val perDay = abs(currentKg - targetKg) / PlanMath.dayIndex(today, targetDate)
                    val perWeek = PlanMath.asked(draft).planRatePerDay * 7f
                    Consequence(
                        Format.rateFromToday(perDay, unit),
                        "The plan line runs at ${Format.rate(perWeek, unit)} " +
                            "a week, drawn on the chart as the dashed line.",
                    )
                }
            }

            PlanMode.AT_PACE -> Field("Pace per week") {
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
                // Asked of PlanMath rather than recomputed, so the date previewed here is
                // the date the saved plan derives.
                if (met) GoalIsMet()
                else PlanMath.targetDate(draft)?.takeIf { !nowhere }?.let { date ->
                    Consequence(
                        "Target reached around ${date.format(Format.isoDate)}",
                        "Fixing the pace lets the date move. The chart still draws the plan line.",
                    )
                }
            }

            PlanMode.NO_DEADLINE -> Consequence(
                "No daily rate, no plan line",
                "The chart shows your actual weight, the target as a flat line, and how far " +
                    "you are from it. Nothing tells you to hurry.",
            )
        }

        // What it asks for in energy, under the controls that decide it and above the button
        // that commits it.
        if (problem == null && !met) effort(draft)?.let { PlanNoteText(it, Modifier.padding(horizontal = 4.dp)) }
        Spacer(Modifier.height(4.dp))
        PrimaryButton(
            label = if (edited == null) "Start this plan" else "Save plan",
            icon = if (edited == null) WtIcons.Flag else WtIcons.Check,
            enabled = target.kg != null && problem == null,
            onClick = {
                // Editing keeps the pinned origin (§3); starting has to establish it.
                (if (edited == null) onStart else onSave)(
                    PlanDraft(targetKg, mode, draft.targetDate, draft.ratePerWeek, state.currentKg)
                )
            },
        )
        if (edited != null && edited.startDate < today) {
            QuietButton(
                "Start again from today",
                icon = WtIcons.Restart,
                color = colors.onSurface,
                onClick = {
                    startsAgain = true
                    // To what has changed: the title, and what is said under the goal.
                    onThisScreen.launch { scroll.animateScrollTo(0) }
                },
            )
        }
        if (state.plan != null) QuietButton("Remove goal", onClick = onRemove, color = colors.behind)
    }

    if (showDatePicker) {
        val shown = targetDate ?: offered[USUAL_DATE]
        Calendar(
            shown = shown,
            days = today.plusDays(1)..maxOf(today.plusYears(YEARS_AHEAD), shown),
            onPick = { picked ->
                pickedDate = picked
                showDatePicker = false
            },
            onDismiss = { showDatePicker = false },
        )
    }
}

private val bigFigure = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.Light, letterSpacing = (-1).sp)

private val PlanMode.label
    get() = when (this) {
        PlanMode.BY_DATE -> "By a date"
        PlanMode.AT_PACE -> "At a pace"
        PlanMode.NO_DEADLINE -> "No deadline"
    }

/** One thing to be settled, under its name. */
@Composable
private fun Field(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(
            label,
            style = TextStyle(fontSize = 12.sp),
            color = WtTheme.colors.muted,
            modifier = Modifier.padding(start = 4.dp),
        )
        content()
    }
}

@Composable
private fun GoalIsMet() = Consequence(
    "Goal reached",
    "The weight you logged last meets it, so the plan ends when you save it.",
)

/** What follows from the choice above it. */
@Composable
private fun Consequence(headline: String, text: String) {
    WtCard(background = WtTheme.colors.surfaceAlt, radius = WtDimens.rowRadius, contentPadding = 15.dp) {
        Text(
            headline,
            style = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Medium),
            color = WtTheme.colors.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text,
            style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
            color = WtTheme.colors.muted,
        )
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

/** What a pace opens on, in kilograms a week. */
private const val DEFAULT_PACE = 0.34f

/** How far ahead a goal can be set. */
private const val YEARS_AHEAD = 10L

/** Kilograms a week, each a round figure in the unit it is offered in. */
private fun paceOptions(unit: WeightUnit): List<Float> = when (unit) {
    WeightUnit.KG -> PlanMath.OFFERED_PACES.reversed()
    WeightUnit.LB -> listOf(0.5f, 0.75f, 1f, 1.5f).map { Units.fromDisplay(it, unit) }
}
