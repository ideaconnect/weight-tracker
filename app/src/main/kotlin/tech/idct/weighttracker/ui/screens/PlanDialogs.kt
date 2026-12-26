package tech.idct.weighttracker.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import tech.idct.weighttracker.domain.StartWeightNeed
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.DEFAULT_START_KG
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.PlanNote
import tech.idct.weighttracker.ui.PlanStart
import tech.idct.weighttracker.ui.action
import tech.idct.weighttracker.ui.components.BigFigure
import tech.idct.weighttracker.ui.components.EqualParts
import tech.idct.weighttracker.ui.components.PrimaryButton
import tech.idct.weighttracker.ui.components.QuietButton
import tech.idct.weighttracker.ui.components.SteppedWeight
import tech.idct.weighttracker.ui.components.WeightInput
import tech.idct.weighttracker.ui.components.WeightKeypad
import tech.idct.weighttracker.ui.components.WtChip
import tech.idct.weighttracker.ui.components.WtIcons
import tech.idct.weighttracker.ui.components.readAloud
import tech.idct.weighttracker.ui.components.rememberWeightInput
import tech.idct.weighttracker.ui.components.shortOfHeight
import tech.idct.weighttracker.ui.notes
import tech.idct.weighttracker.ui.theme.RobotoMono
import tech.idct.weighttracker.ui.theme.WtDimens
import tech.idct.weighttracker.ui.theme.WtTheme
import java.time.LocalDate
import java.util.Locale

/**
 * §3: a plan is pinned to the weight the user is at on the day they set it, so it
 * cannot be started until today has one. This is where that weight is settled.
 *
 * Two states reach here, from [StartWeightNeed]:
 *
 *  - **ASK** — nothing for today. The weight opens at the last known one, to be stepped or
 *    typed, and where Health Connect is connected there is a "sync now" beside it, because a
 *    scale reading from this morning is exactly the answer and the user should not
 *    have to retype it.
 *  - **CONFIRM_SYNCED** — Health Connect has today covered. The figure is shown and
 *    named for what it is, and the user either starts from it or overrides it. A
 *    synced record is not the same as the user saying so: it may be this morning's
 *    weigh-in or another app echoing a figure from weeks ago, and the whole plan
 *    line hangs off getting it right.
 *
 * READY never reaches here — the plan starts without a question.
 *
 * What starts depends on the weight, so [startFrom] is asked again for every weight shown, and
 * a refusal is read here, where the weight can still be changed.
 */
@Composable
fun StartWeightDialog(
    need: StartWeightNeed,
    syncedKg: Float?,
    lastKnownKg: Float?,
    unit: WeightUnit,
    today: LocalDate,
    healthConnected: Boolean,
    syncing: Boolean,
    startFrom: (Float) -> PlanStart,
    onSyncNow: () -> Unit,
    onConfirm: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    // The synced figure is offered, not taken: "enter a different weight" swaps this
    // panel for the stepper, still holding that figure as its starting point.
    var overriding by rememberSaveable(need) { mutableStateOf(false) }
    val synced = syncedKg?.takeIf { need == StartWeightNeed.CONFIRM_SYNCED && !overriding }
    val opening = Units.asShown(syncedKg ?: lastKnownKg ?: DEFAULT_START_KG, unit)
    val weight = rememberWeightInput(need, syncedKg, kg = opening, unit = unit)
    val kg = synced ?: weight.kg
    val start = kg?.let(startFrom)
    val notes = start?.notes(unit).orEmpty()
    val refused = start is PlanStart.Refused

    DialogPanel(
        icon = WtIcons.Scale,
        title = "What do you weigh today?",
        text = synced?.let { "Health Connect has ${Units.formatWithUnit(it, unit)} for today. " }.orEmpty() + when {
            start is PlanStart.OldGoesOn -> "It is saved as today's weight and starts no new plan."
            synced != null -> "Your plan starts from today's weight, so it will begin there unless you " +
                "enter a different one."
            else -> "The plan starts today, from what you weigh today — every number it " +
                "reports is measured against that."
        },
        buttons = {
            // Why the button is off is read right over it, however little of the rest is in sight,
            // and in its place where both would leave nothing of the weight.
            if (refused) PlanNotes(notes, weight.entry != null)
            if (!refused || !shortOfHeight()) {
                PrimaryButton(
                    label = if (kg == null || start == null) "Start this plan" else start.action(kg, unit),
                    icon = if (start is PlanStart.OldGoesOn) WtIcons.Check else WtIcons.Flag,
                    enabled = start != null && !refused,
                    onClick = { kg?.let(onConfirm) },
                )
            }
            QuietButton(
                if (synced != null) "Enter a different weight" else "Cancel",
                onClick = { if (synced != null) overriding = true else onDismiss() },
            )
        },
    ) {
        Spacer(Modifier.height(16.dp))
        if (synced != null) {
            SyncedWeight(synced, unit, today)
        } else {
            EnteredWeight(weight, unit)
            // A scale that wrote this morning's weight into Health Connect has already
            // answered the question, and asking it is both quicker and more accurate
            // than stepping to the number by hand.
            if (healthConnected && need == StartWeightNeed.ASK && weight.entry == null) {
                QuietButton(
                    if (syncing) "Checking Health Connect…" else "Take today's from Health Connect",
                    icon = WtIcons.Sync,
                    enabled = !syncing,
                    onClick = onSyncNow,
                    color = WtTheme.colors.onTrack,
                    fontSize = 12.5.sp,
                )
            }
        }
        if (!refused) PlanNotes(notes, weight.entry != null, Modifier.padding(top = 12.dp))
    }
}

/**
 * [notes] about the plan that would start. While a weight is [typed] two lines are kept free for
 * them: the dialog is as high as what is in it, and the keys would move under the finger.
 */
@Composable
private fun PlanNotes(notes: List<PlanNote>, typed: Boolean, modifier: Modifier = Modifier) {
    if (notes.isEmpty() && !typed) return
    val twoLines = with(LocalDensity.current) { 38.sp.toDp() }
    Column(
        modifier = modifier.heightIn(min = if (typed) twoLines else 0.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        notes.forEach { note ->
            PlanNoteText(
                note,
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = WtTheme.colors.onSurface,
            )
        }
    }
}

/** A sentence about a plan. A warning is in amber, and is read out as soon as it is one. */
@Composable
internal fun PlanNoteText(note: PlanNote, modifier: Modifier = Modifier, color: Color = WtTheme.colors.muted) = Text(
    note.text,
    style = TextStyle(fontSize = 12.5.sp, lineHeight = 19.sp),
    color = if (note.warns) WtTheme.colors.behind else color,
    modifier = modifier
        .readAloud(note.text)
        .semantics { if (note.warns) liveRegion = LiveRegionMode.Polite },
)

private val startFigure = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Light, letterSpacing = (-0.8).sp)

/** Today's weight as Health Connect has it, to be started from or corrected. */
@Composable
private fun SyncedWeight(kg: Float, unit: WeightUnit, today: LocalDate) {
    val colors = WtTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(WtDimens.rowRadius))
            .background(colors.surfaceAlt)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BigFigure(Units.format(kg, unit), unit.label, startFigure, unitSize = 13.sp)
        val source = "From Health Connect · " + today.format(Format.isoDate)
        Text(
            source,
            style = TextStyle(fontFamily = RobotoMono, fontSize = 11.5.sp),
            color = colors.muted,
            modifier = Modifier.readAloud(source),
        )
    }
}

/** The weight between its two buttons, and under it the longer steps or the keypad. */
@Composable
private fun EnteredWeight(weight: WeightInput, unit: WeightUnit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(WtDimens.rowRadius))
            .background(WtTheme.colors.surfaceAlt)
            .padding(12.dp),
    ) {
        SteppedWeight(weight, unit, startFigure, unitSize = 13.sp, tag = "start-weight")
    }
    WeightKeypad(weight, unit, Modifier.padding(vertical = 8.dp))
    if (weight.entry != null) return
    EqualParts(gap = 8.dp, lineGap = 0.dp) {
        listOf(-1f, -0.5f, 0.5f, 1f).forEach { by ->
            // The step itself, in the unit on screen and not converted to it: this
            // read "+2.2" in pounds and moved the weight by one.
            val size = "%.1f".format(Locale.US, abs(by))
            WtChip(
                label = (if (by > 0) "+" else "−") + size,
                selected = null,
                onClick = { weight.step(by) },
                fillWidth = true,
                modifier = Modifier.semantics {
                    contentDescription = (if (by > 0) "Raise by " else "Lower by ") + size
                },
            )
        }
    }
}

/** Before the goal is taken away, because the way it was going cannot be brought back. */
@Composable
fun RemoveGoalDialog(targetKg: Float, unit: WeightUnit, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    val colors = WtTheme.colors
    DialogPanel(
        icon = WtIcons.Flag,
        iconTint = colors.behind,
        title = "Remove your goal of ${Units.formatWithUnit(targetKg, unit)}?",
        text = "The plan goes with it, and nothing measures your weight against a goal any more. " +
            "Every weight stays. You can set a new goal at any time.",
        buttons = {
            PrimaryButton(
                label = "Remove goal",
                background = colors.behind,
                contentColor = colors.background,
                onClick = onConfirm,
            )
            QuietButton("Keep it", onClick = onDismiss)
        },
    )
}
