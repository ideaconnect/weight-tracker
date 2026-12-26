package tech.idct.weighttracker.ui

import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.DayLog
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.HistoryRow
import tech.idct.weighttracker.domain.HistoryWeek
import tech.idct.weighttracker.domain.KeypadEntry
import tech.idct.weighttracker.domain.Outlook
import tech.idct.weighttracker.domain.PaceBasis
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanPace
import tech.idct.weighttracker.domain.PlanStats
import tech.idct.weighttracker.domain.SuggestedPlan
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * What a figure's colour says: green for the good way, amber for the wrong one, muted when
 * it says neither. Each palette turns it into a colour of its own.
 */
enum class Tone { NEUTRAL, GOOD, BAD }

/**
 * One of the 4x4's three figures: a label over a value, and the value said aloud. [short] is
 * the value for a tile too narrow for all of it. Without a [tone] it is printed plainly.
 */
data class Tile(
    val label: String,
    val value: String,
    val spoken: String,
    val short: String = value,
    val tone: Tone? = null,
)

/** How a weight of one day stood against the plan or the goal: as it is written, and said. */
data class Against(val text: String, val spoken: String, val tone: Tone)

/**
 * Section 12 Copy: warm but factual. Numbers do the encouraging; the app never
 * congratulates or scolds. Dates are ISO, the clock is 24-hour.
 */
object Format {

    val isoDate: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    val monthDay: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd", Locale.US)
    val yearMonth: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)
    val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val stamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    /**
     * "Sunday evening", and when the weight under it is not from today, the day it is from:
     * "Sunday evening, last logged 2026-08-27". Section 12: the copy is English, and so is
     * the name of the day, whatever language the phone is in.
     */
    fun greeting(
        now: LocalTime = LocalTime.now(),
        today: LocalDate = LocalDate.now(),
        lastLogged: LocalDate? = null,
    ): String {
        val part = when (now.hour) {
            in 0..11 -> "morning"
            in 12..17 -> "afternoon"
            else -> "evening"
        }
        val day = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.US)
        val logged = when (lastLogged) {
            null, today -> ""
            today.minusDays(1) -> ", last logged yesterday"
            else -> ", last logged ${lastLogged.format(isoDate)}"
        }
        return "$day $part$logged"
    }

    /**
     * How far a weight is from its line or its goal, signed as the weight is: "−0.4" is
     * 0.4 kg under it, on a plan to lose and on a plan to gain. Which of the two is good
     * news is for the colour to say. Within [PlanMath.BEHIND_THRESHOLD_KG] it is on it.
     */
    fun distance(fromLineKg: Float, unit: WeightUnit): String =
        if (abs(fromLineKg) <= PlanMath.BEHIND_THRESHOLD_KG) Units.format(0f, unit)
        else Units.formatSigned(fromLineKg, unit)

    /**
     * "−0.4 vs plan", and "vs goal" once the goal is reached: from then on the weight is
     * measured against the goal and not against a line drawn to it.
     */
    fun aheadChip(stats: PlanStats, unit: WeightUnit): String = when {
        stats.reached -> distance(stats.overGoalKg * stats.direction, unit) + " vs goal"
        stats.stopped -> STOPPED
        else -> distance(-stats.aheadKg * stats.direction, unit) + " vs plan"
    }

    /**
     * What the card over a held finger says of [entry], in the words and the colour the rest
     * of the app has for it: against the plan's line on that day, and against the goal from
     * the day it was reached. Nothing before the plan began to ask for anything, and nothing
     * on a goal without a date.
     */
    fun against(stats: PlanStats?, entry: WeightEntry, unit: WeightUnit): Against? {
        if (stats == null) return null
        val atGoal = stats.reachedOn?.let { entry.date >= it } == true
        if (!atGoal && (!stats.dated || entry.date <= stats.startDate)) return null
        val day = PlanMath.dayIndex(stats.startDate, entry.date)
        val offKg = entry.kg - if (atGoal) stats.targetKg else PlanMath.planKgAt(stats.plan, day)
        val aheadKg = -offKg * stats.direction
        val near = abs(offKg) <= PlanMath.BEHIND_THRESHOLD_KG
        return Against(
            text = distance(offKg, unit) + if (atGoal) " vs goal" else " vs plan",
            spoken = when {
                !atGoal -> againstPlan(aheadKg, unit)
                near -> "at the goal"
                else -> "${overOrUnder(offKg, unit)} the goal"
            },
            tone = if (near) Tone.NEUTRAL else if (aheadKg > 0f) Tone.GOOD else Tone.BAD,
        )
    }

    private fun againstPlan(aheadKg: Float, unit: WeightUnit): String = when {
        abs(aheadKg) <= PlanMath.BEHIND_THRESHOLD_KG -> "on plan"
        aheadKg > 0f -> "${Units.formatWithUnit(aheadKg, unit)} ahead of plan"
        else -> "${Units.formatWithUnit(-aheadKg, unit)} behind plan"
    }

    /** The readings in a chart's legend, with what their colour says when it is amber. */
    fun actualLine(stats: PlanStats?): String = when {
        stats == null -> "Actual"
        stats.overGoal -> if (stats.direction > 0f) "Actual · over goal" else "Actual · under goal"
        stats.behind -> "Actual · behind"
        else -> "Actual"
    }

    /**
     * "0.4 kg over" or "0.4 kg under", for a goal already reached. The words are about the
     * weight, so a plan to gain that has slipped back is under its goal and not over it.
     */
    private fun overOrUnder(stats: PlanStats, unit: WeightUnit): String =
        overOrUnder(stats.overGoalKg * stats.direction, unit)

    private fun overOrUnder(offKg: Float, unit: WeightUnit): String =
        Units.formatWithUnit(abs(offKg), unit) + if (offKg > 0f) " over" else " under"

    /**
     * Home's first card, a label over a figure. Only a plan with a day-to-day line has a
     * target for today. A reached one has its goal to hold, and for the others, without a
     * date or past it, the figure that counts is what is left.
     */
    fun targetCard(stats: PlanStats, unit: WeightUnit): Pair<String, String> {
        val (label, kg) = when {
            stats.reached -> (if (stats.held) "Holding" else "Goal") to stats.targetKg
            stats.stopped || !stats.dated || stats.targetDatePassed -> "To the goal" to stats.leftKg
            else -> "Today's target" to stats.planKgToday
        }
        return label to Units.format(kg, unit)
    }

    fun aheadLine(stats: PlanStats, unit: WeightUnit): String = when {
        // Reached: the goal is a level to hold, and the only number is the margin
        // above or below it. Checked first, because a reached plan is no longer
        // described by its deadline or by how it is doing against the line.
        stats.holdingSteady -> "On target"
        stats.reached -> overOrUnder(stats, unit)
        stats.stopped -> STOPPED
        !stats.dated -> "No deadline set"
        stats.targetDatePassed -> DATE_PASSED
        // Day zero: the plan is taking today's weight as its baseline.
        !stats.scheduleStarted -> "Starts from today"
        // Within the threshold on either side the margin is not a verdict — see
        // PlanStats.onPlan. "0.0 kg behind", in green, was the wrong word.
        stats.onPlan -> "On plan"
        stats.aheadKg >= 0 -> "${Units.formatWithUnit(stats.aheadKg, unit)} ahead"
        else -> "${Units.formatWithUnit(-stats.aheadKg, unit)} behind"
    }

    /** What [weekChange] is measured against, wherever the figure is printed. */
    const val VS_LAST_WEEK = "vs last week"

    /**
     * This week's average against the week before as a plain weight delta, so a gain plan
     * reads "+0.4" when the number went up regardless of whether that is progress.
     */
    fun weekChange(stats: PlanStats, unit: WeightUnit): String {
        val change = stats.weekChangeKg ?: return "—"
        val delta = -change * stats.direction
        return Units.formatSigned(delta, unit)
    }

    /** The same with its name on one line: "−0.4 vs last week". */
    fun weekLine(stats: PlanStats, unit: WeightUnit): String = "${weekChange(stats, unit)} $VS_LAST_WEEK"

    /**
     * The colour of [weekChange], which is about the week and not about the plan: a good
     * week is good on a plan that is behind. Judged on the figure printed, so "0.0" is
     * neither.
     */
    fun weekTone(stats: PlanStats, unit: WeightUnit): Tone {
        val change = stats.weekChangeKg
        return when {
            change == null || Units.isNoChange(change, unit) -> Tone.NEUTRAL
            change > 0f -> Tone.GOOD
            else -> Tone.BAD
        }
    }

    /**
     * The plan's verdict as a clause, for a description rather than a label.
     * [aheadLine] says the same thing in the room a card has, and both read the
     * same [PlanStats] fields, so a chart can never say "behind" while the card
     * under it says "on plan". The two endings are named here and not there
     * because a drawing shows them and its colour alone cannot.
     */
    fun planVerdict(stats: PlanStats, unit: WeightUnit): String = when {
        stats.holdingSteady -> "goal reached, holding ${Units.formatWithUnit(stats.targetKg, unit)}"
        stats.reached -> "goal reached, ${overOrUnder(stats, unit)} it"
        stats.stopped -> "plan stopped, ${Units.formatWithUnit(-stats.aheadKg, unit)} behind it"
        stats.targetDatePassed -> "target date passed, ${Units.formatWithUnit(stats.leftKg, unit)} to go"
        !stats.dated -> "${Units.formatWithUnit(stats.leftKg, unit)} to the goal"
        !stats.scheduleStarted -> "starting from today"
        else -> againstPlan(stats.aheadKg, unit)
    }

    /** The goal as a chart and a widget name it: "75.0 goal". */
    fun goalLabel(goalKg: Float, unit: WeightUnit): String = "${Units.format(goalKg, unit)} goal"

    /**
     * What is left of a plan, on a widget: "4.2 kg left". Nothing is left of one already
     * reached, however far the weight has come back since, so it says [aheadLine] instead:
     * "0.6 kg left" beside a full 100% was two answers to one question.
     */
    fun remaining(stats: PlanStats, unit: WeightUnit): String =
        if (stats.reached) aheadLine(stats, unit) else "${Units.formatWithUnit(stats.leftKg, unit)} left"

    /** [remaining] as the 4x4's tile has it, a label over a value. Its chip has the margin. */
    fun remainingTile(stats: PlanStats, unit: WeightUnit): Pair<String, String> =
        if (stats.reached) "Goal" to Units.formatWithUnit(stats.targetKg, unit)
        else "Left" to Units.formatWithUnit(stats.leftKg, unit)

    /** What a plan between two weights is for: "a plan to gain 1.0 kg". */
    fun planAim(startKg: Float, targetKg: Float, unit: WeightUnit): String =
        "a plan to ${if (startKg > targetKg) "lose" else "gain"} " +
            Units.formatWithUnit(abs(startKg - targetKg), unit)

    /** The same as a sentence, with the day it is [by] where that is news: "A plan to lose 7.4 kg." */
    fun planSentence(plan: Plan, unit: WeightUnit, by: LocalDate? = null): String =
        planAim(plan.startKg, plan.targetKg, unit).replaceFirstChar { it.uppercaseChar() } +
            by?.let { " by ${it.format(isoDate)}" }.orEmpty() + "."

    /** For a plan whose first weight turned out to be on the other side of its goal. */
    fun turnedRound(plan: Plan, unit: WeightUnit): String =
        "Your goal is ${Units.formatWithUnit(plan.targetKg, unit)}, so from " +
            "${Units.formatWithUnit(plan.startKg, unit)} this is ${planAim(plan.startKg, plan.targetKg, unit)}."

    /**
     * Before today's weight is saved for a stopped plan that needs no successor any more. A
     * weight past the goal is one that reached it.
     */
    fun planGoesOn(stats: PlanStats, unit: WeightUnit): String {
        val weight = Units.formatWithUnit(stats.currentKg, unit)
        if (stats.reached) return "At $weight you have reached your goal of ${Units.formatWithUnit(stats.targetKg, unit)}."
        val where = if (stats.aheadKg > PlanMath.TOLERANCE_KG) planVerdict(stats, unit)
        else "back within ${Units.formatWithUnit(PlanMath.TOLERANCE_KG, unit)} of your plan's line"
        return "At $weight you are $where, so that plan goes on."
    }

    /**
     * The goal, named at the edge of a chart that does not reach it: "80.0 goal →". A
     * dated goal is further along; an undated one is further down, or up to gain.
     */
    fun goalPointer(stats: PlanStats, unit: WeightUnit): String {
        val arrow = if (stats.dated) "→" else if (stats.direction > 0f) "↓" else "↑"
        return "${goalLabel(stats.targetKg, unit)} $arrow"
    }

    /**
     * What a chart says to a reader who cannot see it: the stretch it draws,
     * where today falls inside it, and the verdict its colour carries. The last
     * of those was missing — a screen reader was told which part of the plan was
     * on screen and nothing at all about how the plan was going, which is the one
     * thing the colour is for (§6).
     *
     * [today] is null when today is outside the frame: panned off the end, it is
     * not described as visible.
     */
    fun chartDescription(
        /** Null on a chart of weights without a goal. */
        stats: PlanStats?,
        unit: WeightUnit,
        from: LocalDate,
        to: LocalDate,
        today: LocalDate?,
        /** False where the goal is out of view, and the chart only points at it. */
        goalInFrame: Boolean = true,
        /** False where the frame has been moved to days nobody weighed in on. */
        weighedIn: Boolean = true,
    ): String = buildString {
        append("Weight chart, ")
        append(from.format(isoDate))
        append(" to ")
        append(to.format(isoDate))
        if (today != null) {
            append(", today ")
            append(today.format(isoDate))
        }
        if (!weighedIn) append(", no weights in these days")
        if (stats == null) {
            append(", no goal set")
            return@buildString
        }
        if (!goalInFrame) append(", goal of ${Units.formatWithUnit(stats.targetKg, unit)} further on")
        append(", ")
        append(planVerdict(stats, unit))
    }

    /**
     * The widget headers' figures in words. A launcher reads type out as it is
     * written, and these headers are written tight: "−0.4" is a minus sign and a
     * number, and "43%" on its own is a percentage of nothing. Each of
     * these says the fact beside it aloud; the figures themselves are left as they
     * are, because they are what a sighted reader is there for.
     */
    fun spokenWeekChange(stats: PlanStats, unit: WeightUnit): String {
        val change = stats.weekChangeKg ?: return "not enough recent readings for a weekly change"
        // Mirrors weekChange: a positive weekChangeKg is progress, so the weight
        // itself moved the other way.
        val delta = -change * stats.direction
        val size = Units.formatWithUnit(abs(delta), unit)
        return when {
            Units.isNoChange(delta, unit) -> "no change on last week"
            delta < 0f -> "$size down on last week"
            else -> "$size up on last week"
        }
    }

    /** "goal 81.0 kg", for the widgets' "81.0 goal". */
    fun spokenGoal(stats: PlanStats, unit: WeightUnit): String =
        "goal ${Units.formatWithUnit(stats.targetKg, unit)}"

    /** "43% of plan", for a bare percentage and for the ring's own picture. */
    fun spokenProgress(stats: PlanStats): String = "${percent(stats)} of plan"

    /** [rateNeeded] said aloud: the slash is read out as a slash. */
    fun spokenRateNeeded(stats: PlanStats, unit: WeightUnit): String = when {
        stats.reached -> goalSince(stats, unit).replaceFirstChar { it.lowercase() }
        !stats.dated -> "no daily rate, no date set"
        stats.stopped -> "no daily rate, plan stopped"
        stats.targetDatePassed -> "target date has passed"
        else -> "${spokenRateTile(stats, unit)} needed"
    }

    /** [weekPace] said aloud, for the same reason. */
    fun spokenWeekPace(stats: PlanStats, unit: WeightUnit): String {
        if (stats.reached || !stats.dated) return weekPace(stats, unit).lowercase()
        val verb = if (stats.hasRate) "asks" else "asked"
        return "the plan $verb ${rate(stats.planRatePerDay * 7f, unit)} a week"
    }

    /**
     * The days of a week in the history: "2026-12-21 – 12-27". Its rows have no year, so it
     * stands here, and on both ends of the week that has two of them.
     */
    fun weekDays(week: HistoryWeek): String {
        val sunday = week.monday.plusDays(6)
        val end = if (sunday.year == week.monday.year) monthDay else isoDate
        return "${week.monday.format(isoDate)} – ${sunday.format(end)}"
    }

    fun spokenWeek(week: HistoryWeek, unit: WeightUnit): String =
        "Week of ${week.monday.format(isoDate)}, average ${Units.formatWithUnit(week.averageKg, unit)}"

    /**
     * The colour of a change in the history: towards the goal or away from it. Without a plan
     * there is no [direction], and nobody has said which way is the good one.
     */
    fun changeTone(changeKg: Float?, direction: Float?, unit: WeightUnit): Tone = when {
        changeKg == null || direction == null || Units.isNoChange(changeKg, unit) -> Tone.NEUTRAL
        changeKg * direction < 0f -> Tone.GOOD
        else -> Tone.BAD
    }

    /**
     * A row of the history, which is four fragments placed in a line: a date with
     * no year, a weight with no unit, a signed delta and a source word. Read out
     * one after another they are "09-08, 79.2, minus 0.2, Manual"; read as a
     * sentence they are what the row means.
     */
    fun spokenEntry(row: HistoryRow, unit: WeightUnit): String {
        val entry = row.entry
        val delta = row.changeKg
        val change = when {
            delta == null -> "no earlier entry"
            Units.isNoChange(delta, unit) -> "no change"
            delta > 0f -> "${Units.formatWithUnit(delta, unit)} up"
            else -> "${Units.formatWithUnit(-delta, unit)} down"
        }
        val source = if (entry.source == EntrySource.MANUAL) {
            "entered by hand"
        } else {
            "from Health Connect"
        }
        return "${entry.date.format(isoDate)}, ${Units.formatWithUnit(entry.kg, unit)}, " +
            "$change, $source"
    }

    /** [kcalCompact] said aloud, and null on exactly the same terms. */
    fun spokenKcal(stats: PlanStats): String? {
        if (!stats.hasKcal) return null
        if (stats.kcalOutOfReach) return OUT_OF_REACH
        val word = if (stats.direction > 0) "deficit" else "surplus"
        return "about ${stats.neededKcalRounded} kcal a day $word needed"
    }

    /** What the plan asks of a week, or asked until it was over. */
    fun weekPace(stats: PlanStats, unit: WeightUnit): String = when {
        stats.reached -> "Goal reached"
        !stats.dated -> "Open-ended goal"
        else -> {
            val verb = if (stats.hasRate) "asks" else "asked"
            "Plan $verb ${bareRate(stats.planRatePerDay * 7f, unit)} / week"
        }
    }

    fun planHeadline(stats: PlanStats, unit: WeightUnit): String = when {
        // Nothing is "to go" on a plan already reached, and "0.6 kg to go" beside a
        // full bar reading 100% is two answers to the same question. The goal is the
        // headline once it has been met; how far off it the reader is today is the
        // line under the bar, which [rateNeeded] carries.
        stats.reached -> "Goal ${Units.formatWithUnit(stats.targetKg, unit)}"
        stats.dated -> "${Units.formatWithUnit(stats.leftKg, unit)} to go"
        else -> "Target ${Units.formatWithUnit(stats.targetKg, unit)}"
    }

    /** How far along the plan is. Only a goal that was reached is 100%, however little is left. */
    fun percent(stats: PlanStats): String {
        val rounded = (stats.progress * 100).roundToInt()
        return "${if (stats.reached) 100 else rounded.coerceAtMost(99)}%"
    }

    fun rateNeeded(stats: PlanStats, unit: WeightUnit): String = when {
        // Before the date: a reached plan asks for nothing, and "0.00 kg / day
        // needed" — or "Target date has passed", the morning after — said so badly.
        stats.reached -> goalSince(stats, unit)
        !stats.dated -> "No daily rate — no date set"
        stats.stopped -> "No daily rate — plan stopped"
        stats.targetDatePassed -> "Target date has passed"
        else -> asked(stats, unit).let { "${rate(it.kg, unit)} / ${it.per} needed" }
    }

    /** What there is to say of a goal once met: that it is held, or else only when it was met. */
    private fun goalSince(stats: PlanStats, unit: WeightUnit): String =
        if (stats.held) "Holding ${Units.formatWithUnit(stats.targetKg, unit)}"
        else "Reached on ${stats.reachedOn?.format(isoDate)}"

    /** What the plan still asks for, and per what. */
    private class Asked(val kg: Float, val per: String)

    private fun asked(stats: PlanStats, unit: WeightUnit): Asked = asked(stats.neededPerDay, unit)

    /** By the day, or by the week when a day's share is too small to print. */
    private fun asked(perDay: Float, unit: WeightUnit): Asked =
        if (Units.isNoChange(perDay, unit, 2)) Asked(perDay * 7f, "week") else Asked(perDay, "day")

    /** What a date in the editor would ask for, in the figure Home has once it is saved. */
    fun rateFromToday(perDay: Float, unit: WeightUnit): String =
        asked(perDay, unit).let { "${rate(it.kg, unit)} per ${it.per} from today" }

    /** A rate to two decimals. One too small for that still asks for something. */
    fun rate(kg: Float, unit: WeightUnit): String =
        if (Units.isNoChange(kg, unit, 2)) "under 0.01 ${unit.label}" else Units.formatWithUnit(kg, unit, 2)

    /** The Plan screen's two rows. Only a running plan asks for anything. */
    fun neededPerDay(stats: PlanStats, unit: WeightUnit): String =
        if (stats.hasRate) rate(stats.neededPerDay, unit) else "—"

    fun neededPerWeek(stats: PlanStats, unit: WeightUnit): String =
        if (stats.hasRate) rate(stats.neededPerWeek, unit) else "—"

    /** [rateNeeded] as the 4x4's tile has it, a label over a figure without its unit. */
    fun rateTile(stats: PlanStats, unit: WeightUnit): Pair<String, String> {
        if (!stats.hasRate) return "Per day" to "—"
        val asked = asked(stats, unit)
        return "Per ${asked.per}" to bareRate(asked.kg, unit)
    }

    /** [rate] where the unit is said elsewhere. */
    private fun bareRate(kg: Float, unit: WeightUnit): String =
        if (Units.isNoChange(kg, unit, 2)) "<0.01" else Units.format(kg, unit, 2)

    /** And aloud, where there is no column heading to borrow the unit from. */
    fun spokenRateTile(stats: PlanStats, unit: WeightUnit): String =
        if (!stats.hasRate) "no daily rate"
        else asked(stats, unit).let { "${rate(it.kg, unit)} a ${it.per}" }

    /**
     * One name for the date the weights are actually heading for, wherever it is
     * printed. It had three: Home said "On pace", the Plan screen "At current pace"
     * and the 4x4's tile "Finish", for one field — `PlanStats.projectedFinish` —
     * so a reader comparing the launcher with the app had to work out that the
     * three were the same answer.
     *
     * "On pace" and not the longer "At this pace" because the widget has to be able
     * to say it: the 4x4's tile label is `maxLines = 1` on a third of the cell, and
     * seven characters is exactly what the "Per day" beside it already spends. A
     * label the widget cannot fit is one the widget keeps a private word for, which
     * is the fault itself.
     */
    const val ON_PACE = "On pace"

    fun projection(stats: PlanStats): String =
        stats.projectedFinish?.let { "$ON_PACE: ${it.format(isoDate)}" } ?: ""

    /**
     * The same date where only seven characters fit: "11-10", and "2029-02" for one a year or
     * more away. Without its year that one read as a date a few weeks off.
     */
    fun shortDate(date: LocalDate, today: LocalDate): String =
        date.format(if (date < today.plusYears(1)) monthDay else yearMonth)

    /**
     * The 4x4's three figures. A plan still running has what is left, what a day asks for and
     * when it ends. Without a date there is no day's share, and on a reached plan there is
     * nothing left either: those say how the last week went, and for how long the goal has
     * been held.
     */
    fun tiles(stats: PlanStats, unit: WeightUnit): List<Tile> = when {
        stats.reached -> listOf(goalTile(stats, unit), weekTile(stats, unit), heldTile(stats))
        stats.dated -> listOf(goalTile(stats, unit), perDayTile(stats, unit), paceTile(stats))
        else -> listOf(goalTile(stats, unit), weekTile(stats, unit), paceTile(stats))
    }

    private fun goalTile(stats: PlanStats, unit: WeightUnit): Tile {
        val (label, value) = remainingTile(stats, unit)
        val kg = if (stats.reached) stats.targetKg else stats.leftKg
        return Tile(label, value, spoken = value, short = Units.format(kg, unit))
    }

    private fun perDayTile(stats: PlanStats, unit: WeightUnit): Tile {
        val (label, value) = rateTile(stats, unit)
        return Tile(label, value, spoken = spokenRateTile(stats, unit))
    }

    private fun weekTile(stats: PlanStats, unit: WeightUnit) = Tile(
        VS_LAST_WEEK, weekChange(stats, unit),
        spoken = spokenWeekChange(stats, unit), tone = weekTone(stats, unit),
    )

    private fun paceTile(stats: PlanStats) = Tile(
        ON_PACE,
        stats.projectedFinish?.let { shortDate(it, stats.todayDate) } ?: "—",
        spoken = stats.projectedFinish?.format(isoDate) ?: "no finish date yet",
        tone = if (stats.behind) Tone.BAD else Tone.GOOD,
    )

    /** How long ago the goal was met. It is only said to be held while it is, see [heldHeadline]. */
    private fun heldTile(stats: PlanStats): Tile {
        val days = stats.heldDays
        val value = when (days) {
            0 -> "today"
            1 -> "1 day"
            else -> "$days days"
        }
        val label = if (days == 0) "Reached" else if (stats.held) "Held for" else "Since goal"
        return Tile(label, value, spoken = value)
    }

    /**
     * What the app says instead of an energy figure that has run away from what a
     * person could do. Every surface prints the same words, in amber, so the one
     * state where the number would be a demand rather than a fact reads the same
     * on the home screen and on the launcher. They are no longer than the figure they
     * replace, because a widget has no more room for them. See [PlanStats.kcalOutOfReach].
     */
    const val OUT_OF_REACH = "Out of reach"

    /**
     * Two of the widgets can go on a lock screen, and many phones have no place for one there.
     * The app cannot tell which, so whoever pays for them reads it before and after.
     */
    const val LOCK_SCREEN_OFFER = "Glance widgets for the lock screen, if your phone takes them"
    const val LOCK_SCREEN_NOTE =
        "The two Glance sizes also fit the lock screen, on phones that take widgets there."

    /**
     * The energy version of [rateNeeded]: neededPerDay × 8400 kcal/kg, rounded to
     * the nearest 10 kcal in the domain. Null when there is no rate or nothing
     * left to lose, so callers hide the line rather than print "0 kcal"; the
     * out-of-reach sentence once the figure passes what anybody could act on.
     *
     * The daily *weight* the plan asks for is left alone and still printed beside
     * this, so the sentence never stands without a number to explain it.
     */
    fun kcalNeeded(stats: PlanStats): String? {
        if (!stats.hasKcal) return null
        if (stats.kcalOutOfReach) return OUT_OF_REACH
        val word = if (stats.direction > 0) "deficit" else "surplus"
        return "≈${stats.neededKcalRounded} kcal / day $word needed"
    }

    /**
     * What the plan editor says about a draft, before it is a plan.
     *
     * The three grades of [PlanPace], in the words the rest of the app already uses
     * for energy, so that a figure met here is recognised when it turns up on Home
     * tomorrow. §12: warm but factual, and the app never scolds — a steep plan is a
     * choice somebody is allowed to make, so it is described and then permitted. The
     * out-of-reach one is the only refusal, and it carries its own way out rather
     * than only a problem. The remedy is part of the sentence and not a second line
     * somewhere else: on screen the refusal belongs beside the target it is about,
     * and a "soonest date that works" a whole form below it read as an unrelated
     * remark. It travels with the sentence into the view model's toast too, where
     * there is nowhere else for it to go.
     *
     * Null where there is no figure at all: an undated plan asks for no daily rate,
     * so there is nothing to grade and nothing to say.
     */
    fun draftEnergy(stats: PlanStats): String? {
        if (!stats.dated || stats.planKcalRounded <= 0) return null
        val word = if (stats.direction > 0) "deficit" else "surplus"
        val figure = "≈${stats.planKcalRounded} kcal / day $word"
        return when (stats.pace) {
            PlanPace.STEADY -> "$figure — a steady pace."
            PlanPace.STEEP ->
                "$figure, which is more than most guidance suggests. " +
                    "A later date or a lighter goal would ease it."
            PlanPace.OUT_OF_REACH -> {
                val earliest = PlanMath.earliestActionableDate(
                    stats.startKg, stats.targetKg, stats.startDate,
                )
                "$OUT_OF_REACH: this asks for $figure. " +
                    "The soonest date that would work is ${earliest.format(isoDate)}."
            }
        }
    }

    /** The widget-sized version: "−370 kcal / day" for a deficit, "+" for a surplus. */
    fun kcalCompact(stats: PlanStats): String? {
        if (!stats.hasKcal) return null
        if (stats.kcalOutOfReach) return OUT_OF_REACH
        val sign = if (stats.direction > 0) "−" else "+"
        return "$sign${stats.neededKcalRounded} kcal / day"
    }

    /** [text] in words: a size is "4 by 2", a dot between two things a pause, "≈" is about. */
    fun aloud(text: String): String = text
        .replace("×", " by ")
        .replace(" · ", ", ")
        .replace("≈", "about ")
        .replace(" / day", " a day")

    // ---- Health Connect --------------------------------------------------------

    /**
     * Section 4: home shows the sync state as one line, with a manual "Sync now" beside it.
     * A time alone is taken for today's, so an older sync is named by its day.
     */
    fun syncLine(settings: AppSettings, health: HealthState, today: LocalDate): String {
        when (health.syncOnOpen(settings)) {
            SyncState.UNSUPPORTED, SyncState.OFF -> return "Manual entries only"
            SyncState.NEEDS_PERMISSION -> return "Health Connect needs permission"
            SyncState.ON -> Unit
        }
        val at = settings.lastSyncAt ?: return "Health Connect · not synced yet"
        val last = if (day(at) == today) time(at) else day(at).format(isoDate)
        return if (health.syncInBackground(settings) == SyncState.ON) {
            "Health Connect · background sync $last"
        } else {
            "Health Connect · synced on open, $last"
        }
    }

    private const val NEEDS_PERMISSION = "Needs a permission in Health Connect"

    /** What stands under "Health Connect" in Settings. */
    fun healthRow(onOpen: SyncState): String =
        if (onOpen == SyncState.NEEDS_PERMISSION) NEEDS_PERMISSION else "Autosync on app open"

    /** And under "Background sync", which is nothing without the other. */
    fun backgroundRow(onOpen: SyncState, inBackground: SyncState): String = when {
        onOpen != SyncState.ON -> "Off while Health Connect is off"
        inBackground == SyncState.UNSUPPORTED -> "Health Connect here can't read in the background"
        inBackground == SyncState.NEEDS_PERMISSION -> NEEDS_PERMISSION
        inBackground == SyncState.ON -> "Every 30 minutes, app closed"
        else -> "Off — syncs on app open"
    }

    /** What a sync changed in the history, or null where that is nothing. */
    fun syncChanges(added: Int, updated: Int): String? = when {
        added == 0 && updated == 0 -> null
        updated == 0 -> "$added new ${entries(added)}"
        added == 0 -> "$updated ${entries(updated)} updated"
        else -> "$added new ${entries(added)}, $updated updated"
    }

    private fun entries(count: Int) = if (count == 1) "entry" else "entries"

    /** Where an entry came from, and what that means for it (section 4 rule 4). */
    fun sourceNote(source: EntrySource, healthAvailable: Boolean): String = when {
        source == EntrySource.HEALTH_CONNECT ->
            "Came from Health Connect. Editing makes it a manual entry, which wins from now on."
        healthAvailable -> "Entered by hand. Health Connect will not overwrite it."
        else -> "Entered by hand."
    }

    /**
     * What deleting a day costs. Health Connect is on this phone too, so what happens to the
     * weight there is part of the answer: the record this app wrote goes along where the app
     * may write, and one from a scale or another app is not this app's to delete.
     *
     * The day is held empty against the next sync, and logging it again is what ends that.
     */
    fun deleteDayNote(entry: WeightEntry, unit: WeightUnit, health: HealthState): String {
        val weight = Units.formatWithUnit(entry.kg, unit)
        if (!health.available) {
            return "$weight is removed from this phone and cannot be recovered. " +
                "The day stays empty until you log it by hand again."
        }
        // Where the entry came from settles nothing: a weight this app wrote comes back as one
        // from Health Connect once the app has been set up again, and it is deleted all the same.
        val removed = if (health.writeGranted) {
            "$weight is removed from Weight Tracker, with any copy it wrote to Health Connect. " +
                "A record from another app stays there."
        } else {
            "$weight is removed from Weight Tracker. Anything in Health Connect stays there."
        }
        return "$removed The day stays empty — Health Connect will not fill it back in — " +
            "until you log it by hand again."
    }

    /** The reminder's row in Settings: its time, and whether Android lets it be seen. */
    fun reminderLine(settings: AppSettings, blocked: Boolean): String {
        if (!settings.reminderEnabled) return "Off"
        return settings.reminderTime.format(clock) + if (blocked) " · blocked" else ""
    }

    // ---- the account and its backup -------------------------------------------

    /** For how long the backup can fail before Settings stops saying that it is on. */
    private const val BACKUP_DOUBT_DAYS = 7L

    /** A moment in the reader's own time: "2026-08-27 07:31". */
    fun stamp(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(stamp)

    /**
     * Section 11: the account row in Settings says in plain words what the backup does.
     *
     * Uploads fail without a word, which is right for one of them and wrong for a month of
     * them. After [BACKUP_DOUBT_DAYS] without a good one ([lastGoodAt]) the row names the day
     * of the copy there is ([backupAt]), the same day the Account screen prints.
     */
    fun accountLine(
        settings: AppSettings,
        paused: Boolean,
        backupAt: Long?,
        lastGoodAt: Long?,
        today: LocalDate,
    ): String {
        val email = settings.signedInEmail ?: return "Offline — nothing uploaded"
        return when {
            paused -> "Backup paused · choose which copy to keep"
            !settings.backupEnabled -> "$email · backup off"
            backupAt == null -> "$email · no backup yet"
            lastGoodAt == null || day(lastGoodAt).plusDays(BACKUP_DOUBT_DAYS) < today ->
                "$email · last backup ${day(backupAt)}"
            else -> "$email · backup on"
        }
    }

    private fun day(at: Long): LocalDate = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun time(at: Long): String = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(clock)

    /**
     * The two copies of a backup conflict, each by its size and its last weight. Neither is
     * called the newer one or somebody else's: nobody has checked that.
     */
    fun twoCopies(backupAt: Long?, weights: Int, lastDay: LocalDate?, here: List<WeightEntry>): String {
        val made = backupAt?.let { " from ${stamp(it)}" }.orEmpty()
        return "The backup$made holds ${weights(weights, lastDay)}. " +
            "This phone holds ${weights(here.size, here.lastOrNull()?.date)}. " +
            "The copy you don't keep is gone for good."
    }

    private fun weights(count: Int, lastDay: LocalDate?): String = when (count) {
        0 -> "no weights"
        1 -> "1 weight"
        else -> "$count weights"
    } + lastDay?.let { if (count == 1) " from $it" else ", the last from $it" }.orEmpty()

    /** What "Delete all data" takes, and what it leaves, on the phone and in an account. */
    fun deleteAllNote(signedIn: Boolean, healthAvailable: Boolean): String {
        val here = if (signedIn) {
            "Entries, plan and settings are removed from this phone. Your widget unlock is kept. " +
                "You are signed out here. A backup in your account stays; clear it under " +
                "Account & backup first if you want it gone."
        } else {
            "Entries, plan and settings are removed from this phone and cannot be recovered. " +
                "Your widget unlock is kept."
        }
        if (!healthAvailable) return here
        return "$here Weights in Health Connect stay there, and come back if you connect it again."
    }

    /**
     * Whether the user themselves has weighed in today.
     *
     * Not the same question as "is there an entry for today". Section 4 has sync
     * filling the gaps, and what it fills them with is whatever Health Connect
     * holds — a scale reading from this morning, or another app writing out a
     * profile weight it has been carrying for weeks. Telling somebody they have
     * already logged today on the strength of that is the app claiming they did
     * something they did not, which is the one thing section 12's "factual" rules
     * out. Only a MANUAL entry is the user's own answer.
     */
    fun loggedByHandToday(entries: List<WeightEntry>, today: LocalDate): Boolean =
        PlanMath.todaysEntry(entries, today)?.source == EntrySource.MANUAL

    /**
     * Section 9: the reminder body carries real numbers — one sentence about the
     * plan, one about the last weigh-in, and nothing that is not true today.
     * "Ahead" only once the schedule has begun (before, it printed "0.0 kg ahead"
     * for a number that measured nothing), "Yesterday" only when it was
     * yesterday, and today's own entry when there already is one.
     *
     * An entry for today can only be Health Connect's, because no card comes on a day the
     * user has answered (`Reminder.post`). It is attributed, and the notification keeps its
     * inline Log field, so the real number can still go in over it.
     */
    fun reminderBody(entries: List<WeightEntry>, plan: Plan?, unit: WeightUnit, today: LocalDate): String {
        if (entries.isEmpty()) return "Log today's weight to start the chart."
        val parts = mutableListOf<String>()
        val loggedToday = PlanMath.todaysEntry(entries, today)
        // Nothing for today yet, and yesterday's reading is the newest there is: the
        // morning card, before the scale. See the branch it governs below.
        val pendingWeighIn = loggedToday == null &&
            entries.lastOrNull { it.date < today }?.date == today.minusDays(1)
        if (loggedToday != null) {
            parts += "Health Connect has ${Units.formatWithUnit(loggedToday.kg, unit)} for today."
        }
        if (plan != null) {
            val stats = PlanMath.stats(plan, entries, today)
            parts += when {
                // §9's card follows the plan's state, and a reached plan's state is
                // a level being held rather than a race that was won last month.
                stats.holdingSteady -> "You're holding ${Units.formatWithUnit(stats.targetKg, unit)}."
                stats.reached ->
                    "You're ${overOrUnder(stats, unit)} your goal of " +
                        "${Units.formatWithUnit(stats.targetKg, unit)}."
                !stats.dated -> "${Units.formatWithUnit(stats.leftKg, unit)} to your goal."
                stats.stopped -> "Your plan has stopped. A new one is ready in the app."
                stats.targetDatePassed ->
                    "The target date has passed — ${Units.formatWithUnit(stats.leftKg, unit)} to your goal."
                !stats.scheduleStarted -> "Your plan starts from today."
                // §12: the app never scolds, and a verdict before the weigh-in is a
                // scold on a plan of any steepness. The card compares yesterday's
                // weight with *today's* target, and today's target is always one
                // day's step lower — so a seven-day plan at 0.14 kg a day read
                // "You're 0.1 kg behind plan." on all seven mornings, including the
                // ones after a day that ended exactly on the line. It is not even
                // wrong, which is what makes it worse: the person has not stepped on
                // the scale yet, and the only thing being judged is the calendar.
                //
                // So before the weigh-in the card states the two numbers and lets
                // the reader do the arithmetic. Only before it, and only while the
                // last reading is yesterday's: an older one means the drift itself is
                // the news, which is what `temporal-reminder` pins on day 71 off a
                // reading from day 56.
                pendingWeighIn -> "Today's target is ${Units.formatWithUnit(stats.planKgToday, unit)}."
                stats.onPlan -> "You're on plan."
                stats.aheadKg >= 0 -> "You're ${Units.formatWithUnit(stats.aheadKg, unit)} ahead of plan."
                else -> "You're ${Units.formatWithUnit(-stats.aheadKg, unit)} behind plan."
            }
        }
        if (loggedToday == null) lastWeighIn(entries, today, unit)?.let { parts += "$it." }
        return parts.joinToString(" ")
    }

    /**
     * What the one line of a collapsed notification holds at the default text size, on a phone
     * 411 dp wide. Android 13 has less room for it than the versions after it.
     */
    const val REMINDER_LINE_CHARS = 39

    /**
     * [reminderBody] in one line, for a card that is not opened: the plan's number, then the
     * weight to hold against it. The sentences are a tap away, and cut in the middle they lost
     * the second number. Where the two do not fit, the word goes that says when the weight is
     * from, and then the weight. It comes before that word, so a narrower phone cuts the word.
     */
    fun reminderLine(entries: List<WeightEntry>, plan: Plan?, unit: WeightUnit, today: LocalDate): String {
        val last = entries.lastOrNull { !it.date.isAfter(today) }
            ?: return reminderBody(entries, plan, unit, today)
        val weight = Units.formatWithUnit(last.kg, unit)
        val weighed = when {
            last.date == today.minusDays(1) -> "$weight yesterday"
            last.date > today.minusYears(1) && last.date < today -> "$weight on ${last.date.format(monthDay)}"
            last.date < today -> "$weight on ${last.date.format(isoDate)}"
            else -> "$weight synced"
        }
        val aim = plan?.let { PlanMath.stats(it, entries, today) }?.let { stats ->
            when {
                stats.reached -> spokenGoal(stats, unit)
                stats.stopped -> STOPPED
                // Before the scale, off yesterday's weight, there is no verdict: see reminderBody.
                stats.hasRate && stats.scheduleStarted && last.date == today.minusDays(1) ->
                    "target ${Units.formatWithUnit(stats.planKgToday, unit)}"
                else -> planVerdict(stats, unit)
            }
        }
        val fits = listOf("$aim, $weighed", "$aim, $weight").firstOrNull { it.length <= REMINDER_LINE_CHARS }
        return (if (aim == null) weighed else fits ?: aim).replaceFirstChar { it.uppercaseChar() }
    }

    /**
     * "Yesterday you were 79.4 kg" — or, when the last entry is older than that,
     * its ISO date. The reminder and the log sheet both say this, from here, so
     * neither can call a week-old entry yesterday's again.
     */
    fun lastWeighIn(entries: List<WeightEntry>, today: LocalDate, unit: WeightUnit): String? =
        entries.lastOrNull { it.date < today }?.let { lastWeighIn(it, today, unit) }

    private fun lastWeighIn(last: WeightEntry, today: LocalDate, unit: WeightUnit): String {
        val weight = Units.formatWithUnit(last.kg, unit)
        return if (last.date == today.minusDays(1)) {
            "Yesterday you were $weight"
        } else {
            "Last logged $weight on ${last.date.format(isoDate)}"
        }
    }

    // ---- logging a weight ------------------------------------------------------

    /**
     * The sentence under the figure on the log sheet: what is wrong with it, how far off it
     * looks, what it replaces, or which day it goes to. Before the first key it explains the
     * weight that stands there muted.
     */
    fun logHint(typed: KeypadEntry, log: DayLog): String {
        val unit = typed.unit
        val kg = typed.kg
        val farFrom = log.farFrom(typed)
        return when {
            typed.isDeadEnd -> weightRange(unit)
            kg != null && farFrom != null -> farOff(kg, farFrom, log, unit)
            log.entry != null -> replaces(log.entry, log, unit)
            typed.text.isNotEmpty() -> "Saves to ${if (log.isToday) "today, " else ""}${iso(log.day)}"
            log.example == null -> "Enter ${if (log.isToday) "today's" else "a"} weight in ${unit.label}"
            log.isToday -> lastWeighIn(log.example, log.today, unit)
            else -> "No weight yet. ${iso(log.example.date)} was ${Units.formatWithUnit(log.example.kg, unit)}."
        }
    }

    /** "18.0 kg less than yesterday". Said and not refused: only the reader knows. */
    private fun farOff(kg: Float, from: WeightEntry, log: DayLog, unit: WeightUnit): String {
        val change = Units.changeShown(from.kg, kg, unit)
        val than = when {
            from == log.entry -> "the ${Units.formatWithUnit(from.kg, unit)} it replaces"
            log.isToday && from.date == log.today.minusDays(1) -> "yesterday"
            else -> "on ${iso(from.date)}"
        }
        return "${Units.formatWithUnit(abs(change), unit)} ${if (change < 0f) "less" else "more"} than $than"
    }

    private fun replaces(entry: WeightEntry, log: DayLog, unit: WeightUnit): String {
        val weight = Units.formatWithUnit(entry.kg, unit)
        val has = when {
            entry.source == EntrySource.HEALTH_CONNECT ->
                "Health Connect has $weight for ${if (log.isToday) "today" else iso(entry.date)}"
            log.isToday -> "Today is $weight"
            else -> "${iso(entry.date)} has $weight"
        }
        return "$has. Saving replaces it."
    }

    /**
     * What is said once a weight is saved. The day is named where it is not today, and the
     * [widgets] only where there are some to look at.
     */
    fun logged(kg: Float, unit: WeightUnit, day: LocalDate, today: LocalDate, widgets: Boolean): String =
        "Logged ${Units.formatWithUnit(kg, unit)}" +
            (if (day == today) "" else " for ${iso(day)}") +
            if (widgets) " · widgets updated" else ""

    /** The same for a plan that was edited. */
    fun planSaved(widgets: Boolean): String =
        if (widgets) "Plan saved · chart and widgets updated" else "Plan saved · chart updated"

    private fun iso(day: LocalDate): String = day.format(isoDate)

    /** Prepended to the reminder when an inline reply could not be saved. */
    fun rejectedWeight(unit: WeightUnit): String =
        "Not saved — enter a weight ${Units.plausibleRangeLabel(unit)}."

    /** What a keypad says to a figure that is nobody's weight. */
    fun weightRange(unit: WeightUnit): String = "Enter a weight ${Units.plausibleRangeLabel(unit)}"

    /**
     * The heading on the card that offers a new goal, which counts in the units a
     * person would: weeks while they are round, days otherwise. Where nobody can say that
     * the goal is still held, it only says how long ago it was reached.
     */
    fun heldHeadline(stats: PlanStats): String {
        val days = stats.heldDays
        val weeks = days / 7
        val span = when {
            weeks >= 2 && days % 7 == 0 -> "$weeks weeks"
            weeks >= 2 -> "over $weeks weeks"
            else -> "$days days"
        }
        return if (stats.held) "Held for $span" else "Reached $span ago"
    }

    /** And its sentence: where the reader stands against the goal, then the offer. */
    fun heldNote(stats: PlanStats, unit: WeightUnit): String {
        val where = when {
            !stats.weighedLately -> lastWeight(stats, unit)
            stats.holdingSteady -> "You're right on it today."
            else -> "You're ${overOrUnder(stats, unit)} it today."
        }
        return "You reached ${Units.formatWithUnit(stats.targetKg, unit)} on " +
            "${stats.reachedOn?.format(isoDate)}. $where A new goal starts from where you are now."
    }

    /** In place of "you are at", where the last weight is too old to say that. */
    private fun lastWeight(stats: PlanStats, unit: WeightUnit): String =
        "Your last weight was ${Units.formatWithUnit(stats.currentKg, unit)} " +
            "on ${stats.lastEntryDate?.format(isoDate)}."

    /** The end of a plan whose date went by, wherever there is room for it. */
    const val DATE_PASSED = "Target date passed"

    /** The state of a plan that was lost before its date, wherever there is room for it. */
    const val STOPPED = "Plan stopped"

    /**
     * Why the plan stopped, and the way back into it. §12: the two weights and the
     * rule, without a word about whose fault it is. With no weight from today or
     * yesterday nobody knows where the reader is, so it says what the last one was.
     */
    fun stoppedNote(stats: PlanStats, unit: WeightUnit): String {
        val band = Units.formatWithUnit(PlanMath.TOLERANCE_KG, unit)
        val weight = Units.formatWithUnit(stats.currentKg, unit)
        val line = Units.formatWithUnit(stats.planKgToday, unit)
        val date = stats.targetDate?.format(isoDate)
        return when {
            stats.targetDatePassed && stats.weighedLately ->
                "You were more than $band behind it for the week before its date, $date. You are at $weight."
            stats.targetDatePassed -> "It stopped before its date, $date. ${lastWeight(stats, unit)}"
            stats.weighedLately ->
                "You have been more than $band behind it for a week: its line is at $line today " +
                    "and you are at $weight. A weight within $band of the line picks it up again."
            else ->
                "${lastWeight(stats, unit)} The plan's line is at $line today. " +
                    "A weight within $band of it picks the plan up again."
        }
    }

    /** "75.0 kg by 2027-03-14", for the plan offered in place of a stopped one. */
    fun suggestedGoal(suggested: SuggestedPlan, unit: WeightUnit): String =
        "${Units.formatWithUnit(suggested.plan.targetKg, unit)} by " +
            "${PlanMath.targetDate(suggested.plan)?.format(isoDate)}"

    /** Its pace, and where that pace came from. */
    fun suggestedPace(suggested: SuggestedPlan, unit: WeightUnit): String {
        val draft = PlanMath.asked(suggested.plan)
        val why = when (suggested.basis) {
            PaceBasis.OWN -> "the pace you have kept so far"
            PaceBasis.GENTLER -> "gentler than before"
            PaceBasis.SAME -> "the same pace as before"
        }
        return "${rate(draft.planRatePerDay * 7f, unit)} a week from " +
            "${Units.formatWithUnit(suggested.plan.startKg, unit)}, $why."
    }

    /** The closing sentences on the Plan screen. */
    fun planNote(stats: PlanStats, unit: WeightUnit): String = when {
        // The endings first: neither is to be told to edit the plan or compared to a pace.
        stats.reached -> {
            val where = when {
                !stats.weighedLately -> lastWeight(stats, unit)
                stats.holdingSteady -> "You're holding it."
                else -> "You're ${overOrUnder(stats, unit)} it today."
            }
            "You reached your goal of ${Units.formatWithUnit(stats.targetKg, unit)} " +
                "on ${stats.reachedOn?.format(isoDate)}. $where Set a new goal whenever you're ready."
        }
        !stats.dated ->
            "Without a date there is no daily rate and no plan line — just your weight and the goal."
        stats.stopped -> {
            // Only a weight from now can say that the line has been out of reach until now.
            val why = if (stats.weighedLately) ", because its line has been out of reach for a week" else ""
            "The plan has stopped$why. " +
                "The suggested plan keeps the goal and starts from what you weigh today."
        }
        stats.missed ->
            "The target date has passed, so there is no daily rate left to ask for. " +
                "A new plan keeps the goal and starts from today."
        stats.targetDatePassed ->
            "The target date has passed. Edit the plan to set a new one, or switch to no deadline."
        else -> catchUpCaveat(stats) + paceNote(stats, unit)
    }

    /**
     * The Plan screen prints the catch-up rate as a weight and never as energy, so this is
     * where it says what Home says once that rate has run away.
     */
    private fun catchUpCaveat(stats: PlanStats): String =
        if (stats.kcalOutOfReach) {
            "Catching up in the days left would take more than anybody can do, " +
                "so the rates above are arithmetic rather than advice. "
        } else {
            ""
        }

    /**
     * The reader's own pace beside the one still needed, or why there is no finish date.
     * The Plan screen has no chart, so the lines are named by where they are.
     */
    private fun paceNote(stats: PlanStats, unit: WeightUnit): String {
        if (stats.outlook == Outlook.LANDS) {
            return "Your own pace is ${Units.formatWithUnit(stats.trendPerDay * 7f, unit, 2)} a week, " +
                "${paceComparison(stats)} the ${rate(stats.neededPerWeek, unit)} a week still needed. " +
                "The dotted line on the home chart projects where your pace lands you."
        }
        val why = when (stats.outlook) {
            Outlook.TOO_FEW_READINGS ->
                "${daysOfWeights(PlanMath.trendMinDays(stats.plan))} needed to project a finish date."
            Outlook.MOVING_AWAY -> "Your weight is moving away from the goal, so there is no finish date."
            Outlook.GONE_BY ->
                "The finish date your pace pointed at has gone by. Your next weight gives a new one."
            Outlook.TOO_FAR -> "At your own pace the goal is more than ten years away."
            else -> "There is not enough movement yet to project a finish date."
        }
        return "$why The dashed line on the home chart is what the plan asks for."
    }

    /**
     * Against what is still needed, which is what the rows above the note and the projected
     * date are about. The pace the plan began with is another figure as soon as somebody is
     * behind, and a pace equal to it can miss the date.
     */
    private fun paceComparison(stats: PlanStats): String {
        val ratio = stats.trendPerDay / stats.neededPerDay
        return when {
            ratio > 1.2f -> "faster than"
            ratio > 1.05f -> "a little faster than"
            ratio >= 0.95f -> "almost exactly"
            ratio >= 0.8f -> "a little slower than"
            else -> "slower than"
        }
    }

    private fun daysOfWeights(days: Int): String = when (days) {
        1 -> "One more day of weights is"
        7 -> "A week of weights is"
        else -> "$days days of weights are"
    }
}
