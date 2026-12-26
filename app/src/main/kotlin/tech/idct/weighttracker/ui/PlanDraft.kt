package tech.idct.weighttracker.ui

import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanPace
import tech.idct.weighttracker.domain.PlanState
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.SuggestedPlan
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/**
 * A plan the user has finished describing but not yet started: everything the edit
 * screen settled, less the starting weight, which §3 takes from today and which the
 * start dialog is about to establish.
 */
data class PlanDraft(
    val targetKg: Float,
    val mode: PlanMode,
    /** Null in a plan by a date too, while nobody has picked one and there is no distance to go by. */
    val targetDate: LocalDate?,
    val ratePerWeek: Float?,
    /** The weight all this was chosen against; null where none was known. */
    val fromKg: Float?,
    /** Worked out by [PlanMath.suggest] and not chosen, so today's weight works it out again. */
    val suggested: Boolean = false,
)

/** The plan suggested in place of a stopped one, as something the start flow can take. */
fun SuggestedPlan.toDraft(): PlanDraft =
    PlanDraft(plan.targetKg, plan.mode, plan.targetDate, plan.ratePerWeek, fromKg = plan.startKg, suggested = true)

/** Of [PlanMath.dateOptions], the one a plan is set for unless somebody picks another. */
const val USUAL_DATE = 1

/** Only used when a goal is set before any weight has ever been logged. */
const val DEFAULT_START_KG = 80f

/**
 * What the editor opens on. With [restart] the plan on file is replaced: one that stopped or ran
 * out of time by the plan suggested for it, because its own figures are the ones that failed, and
 * a reached one by the next goal the same way. Where there is no date the editor picks one.
 */
fun AppUiState.openingDraft(restart: Boolean): PlanDraft {
    val unit = settings.unit
    val stats = stats ?: return PlanDraft(
        PlanMath.firstGoal(currentKg ?: DEFAULT_START_KG, unit), PlanMode.BY_DATE, null, null, currentKg,
    )
    val plan = when (stats.state.takeIf { restart }) {
        PlanState.REACHED -> stats.plan.copy(targetKg = PlanMath.nextGoal(stats, unit), targetDate = null)
        PlanState.STOPPED, PlanState.MISSED -> PlanMath.suggest(stats).plan
        PlanState.RUNNING, null -> stats.plan
    }
    return PlanDraft(plan.targetKg, plan.mode, plan.targetDate, plan.ratePerWeek, currentKg)
}

/** What starting a [PlanDraft] from today's weight comes to. */
sealed interface PlanStart {
    data class New(
        val plan: Plan,
        /** The weight is on the other side of the goal, so the plan runs the other way. */
        val turned: Boolean = false,
        /** The editor had no weight to go by, so it could not say yet what plan this is. */
        val unseen: Boolean = false,
        /** Set where the plan was worked out from this very weight. */
        val suggested: SuggestedPlan? = null,
    ) : PlanStart

    /** The stopped plan needs no successor: this weight is back at its line, or at its goal. */
    data class OldGoesOn(val stats: PlanStats) : PlanStart

    data class Refused(val why: PlanNote) : PlanStart
}

/** A sentence about a plan that is about to start. */
data class PlanNote(val text: String, val warns: Boolean = false)

/**
 * One answer for the dialog, which shows it while the weight is still being entered, and for the
 * view model, which acts on it. [old] is the plan that would be replaced.
 */
fun PlanDraft.startFrom(kg: Float, old: Plan?, entries: List<WeightEntry>, today: LocalDate): PlanStart {
    val stopped = old?.takeIf { suggested }?.let { PlanMath.statsWith(kg, it, entries, today) }
    val next = stopped?.let { it.suggestion ?: return PlanStart.OldGoesOn(it) }
    val date = targetDate ?: PlanMath.dateOptions(today, kg, kg, targetKg, today)[USUAL_DATE]
    val plan = next?.plan ?: PlanMath.newPlan(today, kg, targetKg, mode, date, ratePerWeek)
    refusal(plan)?.let { return PlanStart.Refused(it) }
    return PlanStart.New(
        plan,
        turned = next == null && PlanMath.turnsRound(fromKg, kg, targetKg),
        unseen = fromKg == null || mode == PlanMode.BY_DATE && targetDate == null,
        suggested = next,
    )
}

/**
 * Why [plan] cannot be, as it would really be written, or null. The editor says it first, but a
 * new plan is pinned to the weight confirmed after the editor has gone: one that asks for a
 * steady 900 kcal from 82.4 kg asks for an impossible 2100 from 84.0.
 */
fun refusal(plan: Plan): PlanNote? =
    PlanMath.validateTarget(plan.startKg, plan.targetKg)?.let { PlanNote(it, warns = true) }
        ?: effort(plan)?.takeIf { PlanMath.asked(plan).pace == PlanPace.OUT_OF_REACH }

/** What [plan] asks for in energy, or null where it asks for nothing. A hard plan is a warning. */
fun effort(plan: Plan): PlanNote? {
    val asked = PlanMath.asked(plan)
    return Format.draftEnergy(asked)?.let { PlanNote(it, warns = asked.pace != PlanPace.STEADY) }
}

/** What the reader has to know before they tap the button that does it. */
fun PlanStart.notes(unit: WeightUnit): List<PlanNote> = when (this) {
    is PlanStart.Refused -> listOf(why)
    is PlanStart.OldGoesOn -> listOf(PlanNote(Format.planGoesOn(stats, unit)))
    is PlanStart.New -> listOfNotNull(
        suggested?.let { PlanNote("${Format.suggestedGoal(it, unit)}. ${Format.suggestedPace(it, unit)}") },
        PlanNote(Format.turnedRound(plan, unit)).takeIf { turned },
        PlanNote(Format.planSentence(plan, unit, PlanMath.targetDate(plan))).takeIf { unseen },
        effort(plan)?.takeIf { it.warns },
    )
}

/** The button under them. */
fun PlanStart.action(kg: Float, unit: WeightUnit): String = when {
    this is PlanStart.OldGoesOn -> "Save ${Units.formatWithUnit(kg, unit)}"
    this is PlanStart.New && turned -> "Start ${Format.planAim(kg, plan.targetKg, unit)}"
    else -> "Start from ${Units.formatWithUnit(kg, unit)}"
}
