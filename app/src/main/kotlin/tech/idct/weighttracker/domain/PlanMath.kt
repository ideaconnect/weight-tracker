package tech.idct.weighttracker.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * Everything derived from a plan and a history, in one place, so the home screen,
 * the plan screen, the widgets and the reminder body all agree.
 *
 * Signs follow §13: a gain plan (target above start) uses the same maths with the
 * sign reversed, and "ahead" still means the actual line is on the good side of
 * the plan line.
 */
data class PlanStats(
    val plan: Plan,
    /** +1 for a loss plan, -1 for a gain plan. */
    val direction: Float,
    /** false only in NO_DEADLINE — no daily rate, no sloped plan line, no ahead/behind. */
    val dated: Boolean,
    val startDate: LocalDate,
    val targetDate: LocalDate?,
    /** Days from plan start to target date; 0 when there is no date. */
    val spanDays: Int,
    val daysSinceStart: Int,
    val currentKg: Float,
    val lastEntryDate: LocalDate?,
    val planKgToday: Float,
    /** Positive means on the good side of the plan line. */
    val aheadKg: Float,
    val behind: Boolean,
    val lostKg: Float,
    val leftKg: Float,
    val planRatePerDay: Float,
    val neededPerDay: Float,
    val neededPerWeek: Float,
    val trendPerDay: Float,
    val projectedFinish: LocalDate?,
    val progress: Float,
    /** Change over the last seven days, in the plan's own sign convention. */
    val weekChangeKg: Float?,
    /** §13: target date in the past suppresses the daily rate and invites an edit. */
    val targetDatePassed: Boolean,
    /** The logged weight has crossed the target, in the plan's own direction. */
    val reached: Boolean,

    /**
     * Where the reader stands against the goal itself: positive is over it, on the
     * wrong side, negative is under it with room to spare.
     *
     * Meaningful only once [reached] — before that the number to watch is the
     * margin from the plan line, which is what [aheadKg] carries. Afterwards it is
     * the other way round: the journey is over and what is left is a level to hold.
     */
    val overGoalKg: Float,

    /**
     * The day the goal was first met, or null on a plan that never has been.
     *
     * The *first* crossing, not the latest, so a fortnight of holding is not
     * restarted by one good morning in the middle of it.
     */
    val reachedOn: LocalDate?,

    /** The day everything here was computed against. [heldDays] counts from it. */
    val todayDate: LocalDate,
    /**
     * The deadline has gone by and the target was not reached: the plan is over,
     * the other way. Nothing is left for the daily rate to ask for, so the app says
     * so once and offers the same goal on a new schedule. A plan with nothing
     * logged against it has no outcome either way and simply lapses.
     */
    val missed: Boolean,
    /**
     * Whether the schedule has actually run. False on the day the plan is created:
     * the start weight is that day's weight, so there is nothing yet to be ahead or
     * behind of.
     */
    val scheduleStarted: Boolean,
) {
    val targetKg: Float get() = plan.targetKg
    val startKg: Float get() = plan.startKg
    /** Whether a daily rate is meaningful at all. */
    val hasRate: Boolean get() = dated && !targetDatePassed

    /**
     * Neither behind nor measurably ahead: within the same 0.05 kg that decides
     * [behind], on either side of the line. The margin would print as 0.0, and a
     * sentence built around "0.0 kg behind" is the wrong word over a number that
     * says nothing — in green, on ten of a well-run fortnight's fourteen mornings.
     * Only once the schedule has begun: day zero is the baseline, not "on plan".
     */
    val onPlan: Boolean get() = scheduleStarted && abs(aheadKg) <= PlanMath.BEHIND_THRESHOLD_KG

    /**
     * [neededPerDay] as energy: the daily kcal deficit (surplus on a gain plan)
     * that pace amounts to, at 8400 kcal to the kilogram. Zero whenever there is
     * no rate, like [neededPerDay] itself.
     */
    val neededKcalPerDay: Float get() = neededPerDay * PlanMath.KCAL_PER_KG

    /**
     * The same figure to the nearest 10 kcal — the number every surface prints,
     * rounded once here so the home screen and the widgets cannot disagree.
     */
    val neededKcalRounded: Int get() = (neededKcalPerDay / 10f).roundToInt() * 10

    /**
     * Whether to print the energy figure at all: there must be a rate, and the
     * rounded figure must not be zero. One rule, stated once, for every surface.
     */
    val hasKcal: Boolean get() = hasRate && neededKcalRounded > 0

    /**
     * Whether that figure has stopped being advice.
     *
     * [neededPerDay] is a catch-up rate — what is left over the days left — so a
     * plan somebody has fallen behind on asks for a little more every morning, and
     * in the last stretch the figure runs away from anything a person could act on.
     * Fifteen days of simulated use put a 2800 kcal daily deficit on a home-screen
     * widget with three days to go, off an ordinary 2 kg plan. Past
     * [PlanMath.MAX_ACTIONABLE_KCAL] the app says so in words instead of printing a
     * number that only reads as a demand.
     */
    val kcalOutOfReach: Boolean get() = hasKcal && neededKcalRounded > PlanMath.MAX_ACTIONABLE_KCAL

    /**
     * The *plan's own* pace as energy, which is not [neededKcalPerDay].
     *
     * That one is a catch-up rate — what is left over the days left — so it only
     * exists once there is something to catch up on, and it says nothing about
     * whether the plan was reasonable to begin with. This is what the plan asks for
     * every day of its life, from the morning it is drawn: the same figure on day
     * one and on day one hundred, because [planRatePerDay] does not move.
     *
     * It is what a draft can be judged on, and judging a draft is the point. A
     * one-kilo week asks for about 1200 kcal a day from its first morning, and the
     * app used to accept it without comment and only speak up on day five, when the
     * catch-up rate had climbed past [PlanMath.MAX_ACTIONABLE_KCAL]. By then the
     * person has had five bad mornings to learn it from.
     */
    val planKcalPerDay: Float get() = planRatePerDay * PlanMath.KCAL_PER_KG

    /** To the nearest 10 kcal, as [neededKcalRounded] is, and for the same reason. */
    val planKcalRounded: Int get() = (planKcalPerDay / 10f).roundToInt() * 10

    /** How hard this plan asks somebody to work. See [PlanPace]. */
    val pace: PlanPace get() = PlanMath.pace(planKcalRounded)

    // ---- after the goal ----------------------------------------------------
    //
    // A plan does not end when it is reached; it becomes a plan to hold. The app
    // used to keep the finished one on screen unchanged — "0.0 kg to go · 100%",
    // "Goal reached", and a projected finish of the day it happened, for ever —
    // so a week later it was still reporting a race that was over.

    /**
     * The level to show as today's, which is the goal itself once it is reached.
     *
     * [planKgToday] is a point on a line drawn to somewhere the reader has already
     * arrived: reach 75.0 on day 57 of a 152-day plan and the line still says 79.6
     * that morning, which is not a number anybody is being asked to hit.
     */
    val todaysLevelKg: Float get() = if (reached) targetKg else planKgToday

    /**
     * Within the same threshold of the goal that [onPlan] allows around the plan
     * line, on either side. Neither over nor under is a verdict at 0.0 kg.
     */
    val holdingSteady: Boolean get() = reached && abs(overGoalKg) <= PlanMath.BEHIND_THRESHOLD_KG

    /** Back over the goal by enough to say so. The amber case; see [behind]. */
    val overGoal: Boolean get() = reached && overGoalKg > PlanMath.BEHIND_THRESHOLD_KG

    /** Under the goal by enough to say so. Further progress, and green. */
    val underGoal: Boolean get() = reached && overGoalKg < -PlanMath.BEHIND_THRESHOLD_KG

    /**
     * How long the goal has been held, in days since it was first met.
     *
     * Not "held well" — the reader may be over it today — just how long ago the
     * plan stopped being a journey. [PlanMath.HOLD_BEFORE_NEW_GOAL_DAYS] is where
     * the app takes that as long enough to offer a new one.
     */
    val heldDays: Int get() = reachedOn?.let { PlanMath.dayIndex(it, todayDate) } ?: 0

    /** Long enough that a new goal is worth offering rather than waiting to be asked for. */
    val readyForANewGoal: Boolean
        get() = reached && heldDays >= PlanMath.HOLD_BEFORE_NEW_GOAL_DAYS
}

/**
 * How hard a plan asks somebody to work, by its own daily energy figure.
 *
 * The two thresholds are [PlanMath.STEEP_KCAL] and [PlanMath.MAX_ACTIONABLE_KCAL],
 * and they live in [PlanMath] rather than in a screen so the editor, the home screen
 * and the widgets can never grade the same plan differently.
 */
enum class PlanPace {
    /** Nothing to say beyond the number. */
    STEADY,

    /** More than most guidance suggests; said plainly, in amber, and still allowed. */
    STEEP,

    /** Past what the app will put a number on at all. Refused. */
    OUT_OF_REACH,
}

/** What [PlanMath.startWeightNeed] found: whether today's weight is settled yet. */
enum class StartWeightNeed {
    /** The user entered a weight today; the plan can start from it. */
    READY,

    /** Health Connect has today covered, but the user has not said so themselves. */
    CONFIRM_SYNCED,

    /** Nothing at all for today. */
    ASK,
}

object PlanMath {

    /** §5: the tolerance band is the plan line ±0.6 kg. */
    const val TOLERANCE_KG = 0.6f

    /**
     * The energy shorthand behind the kcal figures: one kilogram of body weight
     * is taken as roughly 8400 kcal. An approximation by design — the app rounds
     * the figure to the nearest 10 kcal and offers it as guidance, never as a
     * prescription.
     */
    const val KCAL_PER_KG = 8400f

    /** §5: behind the plan line by more than 0.05 kg turns everything amber. */
    const val BEHIND_THRESHOLD_KG = 0.05f

    /**
     * The largest daily deficit the app will put a number on. Beyond it the figure
     * is arithmetic rather than guidance — see [PlanStats.kcalOutOfReach] — and the
     * app says the plan is most likely out of reach instead. Deliberately generous:
     * this is not a recommendation, it is the point past which printing the number
     * would be worse than not printing it.
     */
    const val MAX_ACTIONABLE_KCAL = 2000

    /**
     * Where a plan stops being a steady pace and becomes a hard one.
     *
     * About a kilogram a week, which is roughly 1200 kcal a day and more than the
     * usual guidance of half that. It is not a refusal — people set hard plans on
     * purpose and the app does not scold (§12) — it is the point at which saying
     * nothing would be the app knowing something and keeping it to itself. §5's own
     * worked example is about 370 kcal a day and sits well under it.
     */
    const val STEEP_KCAL = 1000

    /**
     * How long a reached goal is held before the app offers a new one.
     *
     * A fortnight. Long enough that it is not asked of somebody still enjoying
     * having got there, short enough that a plan does not sit finished for months
     * with nothing to do about it. The offer is an offer — the plan goes on being
     * held either way, and §12's rule that the app never nags applies to how often
     * it is made as much as to how it is worded.
     */
    const val HOLD_BEFORE_NEW_GOAL_DAYS = 14

    fun dayIndex(startDate: LocalDate, date: LocalDate): Int =
        ChronoUnit.DAYS.between(startDate, date).toInt()

    /** Days from plan start to target date, or 0 when the plan has no deadline. */
    fun spanDays(plan: Plan): Int = when (plan.mode) {
        PlanMode.NO_DEADLINE -> 0
        PlanMode.BY_DATE -> plan.targetDate
            ?.let { max(1, dayIndex(plan.startDate, it)) } ?: 0
        PlanMode.AT_PACE -> {
            val perDay = (plan.ratePerWeek ?: 0f) / 7f
            if (perDay <= 0f) 0 else max(1, (abs(plan.startKg - plan.targetKg) / perDay).roundToInt())
        }
    }

    /** The date the plan aims at: given in BY_DATE, derived in AT_PACE, absent otherwise. */
    fun targetDate(plan: Plan): LocalDate? = when (plan.mode) {
        PlanMode.NO_DEADLINE -> null
        PlanMode.BY_DATE -> plan.targetDate
        PlanMode.AT_PACE -> spanDays(plan).takeIf { it > 0 }?.let { plan.startDate.plusDays(it.toLong()) }
    }

    /**
     * planKg(d) = startKg + (targetKg − startKg) × clamp(d / span, 0, 1)
     *
     * With no deadline the plan line is flat at the target, so the chart can still
     * draw a goal without implying a schedule.
     */
    fun planKgAt(plan: Plan, day: Int): Float = planKgAt(plan, day.toFloat())

    /** The same line at a fractional day, for drawing it between the gridlines. */
    fun planKgAt(plan: Plan, day: Float): Float {
        if (plan.mode == PlanMode.NO_DEADLINE) return plan.targetKg
        val span = spanDays(plan)
        if (span <= 0) return plan.targetKg
        val t = min(1f, max(0f, day / span))
        return plan.startKg + (plan.targetKg - plan.startKg) * t
    }

    /**
     * §13: the trend needs at least two entries and a trend in the right direction,
     * otherwise the projection and its line are hidden rather than showing an
     * absurd date. Returned in the plan's sign convention — positive is progress.
     *
     * Only entries from [since] onward count — the plan's start date, when the
     * caller has a plan. The pace the app prints as "on pace" is the pace since the
     * plan began; the §5 worked example measures exactly that. Taken over the whole
     * history, a year of pre-plan gain either hid the projection (wrong direction)
     * or diluted two months of steady loss into a finish date years out.
     */
    fun trendPerDay(entries: List<WeightEntry>, direction: Float, since: LocalDate? = null): Float {
        val counted = if (since == null) entries else entries.filter { !it.date.isBefore(since) }
        if (counted.size < 2) return 0f
        val first = counted.first()
        val last = counted.last()
        val days = ChronoUnit.DAYS.between(first.date, last.date).toInt()
        if (days <= 0) return 0f
        return (first.kg - last.kg) * direction / days
    }

    /**
     * Compute everything from a plan and the full, date-ascending history.
     * [today] is passed in rather than read from the clock so this stays testable.
     */
    fun stats(plan: Plan, entries: List<WeightEntry>, today: LocalDate): PlanStats {
        val direction = if (plan.targetKg <= plan.startKg) 1f else -1f
        val dated = plan.mode != PlanMode.NO_DEADLINE
        val span = spanDays(plan)
        val daysSince = dayIndex(plan.startDate, today)
        val targetDate = targetDate(plan)

        // A reading dated after today is not "now". Entries are stamped with the
        // device's own date, so a clock that was wrong and then corrected — a phone
        // that boots in 2036 before NTP catches it, or a backup restored onto a
        // phone whose clock is behind the one that wrote it — leaves readings in the
        // future. Taking the last row regardless reported one of those as the
        // current weight for the rest of the plan's life, and every number measured
        // against it: on day one of the worked example the app said "3.15 kg ahead"
        // off a weigh-in that was eight weeks away. The rows are kept and still
        // drawn; they are simply not today.
        val counted = entries.filter { !it.date.isAfter(today) }
        val last = counted.lastOrNull()
        val currentKg = last?.kg ?: plan.startKg
        val planToday = planKgAt(plan, daysSince)

        // Day zero is the baseline, not a day of the schedule. The plan takes whatever
        // the user weighs today as its starting point and only begins asking for
        // progress tomorrow, so a plan set this morning cannot already be behind.
        // ...and nothing to measure until something has been logged. Without an
        // entry currentKg falls back to the start weight, which would read as
        // behind by one day's worth for every day the plan has existed.
        val scheduleStarted = dated && daysSince > 0 && counted.isNotEmpty()
        val aheadKg = if (scheduleStarted) (planToday - currentKg) * direction else 0f

        // Reaching a goal is something that HAPPENED, not a state a heavy morning
        // can undo. It used to be read off the current weight alone, so logging
        // 75.4 the day after touching 75.0 took the plan back to "behind plan" —
        // and, past the target date, all the way to `missed`, turning "You did it"
        // into "Time is up" over 400 grams. The history is what settles it.
        val reached = counted.any { (it.kg - plan.targetKg) * direction <= 1e-4f }

        // Where the reader stands against the goal itself: positive is over it, on
        // the wrong side, and negative is under it with room to spare. It is the
        // number a plan has left once it has been reached, and the only one — the
        // margin from the plan line belongs to a journey already finished.
        val overGoalKg = (currentKg - plan.targetKg) * direction

        // The day the goal was first met, which is what "held for a fortnight" counts
        // from. The first crossing and not the latest one: a week of holding is not
        // restarted by a good morning in the middle of it.
        val reachedOn = counted.firstOrNull { (it.kg - plan.targetKg) * direction <= 1e-4f }?.date

        // §6's amber, and on a reached plan it is the margin over the goal that
        // decides it rather than the margin from a plan line the reader has already
        // left behind. The threshold is the same one, deliberately: one rule governs
        // the colour everywhere, so a bounce that reads as "over" reads as amber for
        // exactly the reason it reads as "behind" on a plan still running.
        val behind = if (reached) {
            overGoalKg > BEHIND_THRESHOLD_KG
        } else {
            scheduleStarted && aheadKg < -BEHIND_THRESHOLD_KG
        }

        val lostKg = (plan.startKg - currentKg) * direction
        val leftKg = max(0f, (currentKg - plan.targetKg) * direction)

        // The target date itself still counts: the plan has not lapsed until the day
        // after it. `>=` retired the rate a day early and made the Plan screen invite
        // an edit on the deadline morning.
        val targetDatePassed = dated && span > 0 && daysSince > span
        val daysLeft = max(1, span - daysSince)
        val planRatePerDay = if (dated && span > 0) (plan.startKg - plan.targetKg) * direction / span else 0f
        val neededPerDay = if (dated && !targetDatePassed) leftKg / daysLeft else 0f

        // Nothing to project towards on a plan already reached: the date it would
        // give is today, for ever, which is what PLAN/04 found on the home screen
        // and on the 4x4's tile weeks after the trophy.
        val trend = if (reached) 0f else trendPerDay(counted, direction, since = plan.startDate)
        val projected = if (trend > 0.001f && leftKg > 0f) {
            val daysToGo = (leftKg / trend).roundToLong()
            // A projection more than ten years out is not information, it is noise.
            if (daysToGo in 0..3650) today.plusDays(daysToGo) else null
        } else if (trend > 0.001f && leftKg <= 0f) {
            today
        } else {
            null
        }

        val denom = (plan.startKg - plan.targetKg) * direction

        // A reached plan's bar is full and stays full: the journey to the goal was
        // made. What happens afterwards is a margin above or below that goal, which
        // is a weight rather than a percentage, and [overGoalKg] carries it.
        val progress = when {
            reached -> 1f
            denom <= 0.05f -> 0f
            else -> min(1f, max(0f, lostKg / denom))
        }

        // "Last 7 days" has to span roughly seven days and end near today. The
        // reference was previously bounded only from above, so the newest entry older
        // than a week won whatever its age: a month's gap in logging silently became
        // the measurement interval and a 26-day loss was published as a weekly one.
        // With no entry in the window there is no honest figure, and null renders "—".
        val weekChange = last?.takeIf { it.date >= today.minusDays(3) }?.let { l ->
            val ref = counted.lastOrNull {
                it.date <= l.date.minusDays(7) && it.date >= l.date.minusDays(11)
            }
            if (ref == null) null else (ref.kg - l.kg) * direction
        }

        return PlanStats(
            plan = plan,
            direction = direction,
            dated = dated,
            startDate = plan.startDate,
            targetDate = targetDate,
            spanDays = span,
            daysSinceStart = daysSince,
            currentKg = currentKg,
            lastEntryDate = last?.date,
            planKgToday = planToday,
            aheadKg = aheadKg,
            behind = behind,
            lostKg = lostKg,
            leftKg = leftKg,
            reached = reached,
            overGoalKg = overGoalKg,
            reachedOn = reachedOn,
            todayDate = today,
            missed = targetDatePassed && !reached && counted.isNotEmpty(),
            planRatePerDay = planRatePerDay,
            neededPerDay = neededPerDay,
            neededPerWeek = neededPerDay * 7f,
            trendPerDay = trend,
            projectedFinish = projected,
            progress = progress,
            weekChangeKg = weekChange,
            targetDatePassed = targetDatePassed,
            scheduleStarted = scheduleStarted,
        )
    }

    /**
     * §3: startDate and startKg are "pinned when the plan is created", so a new plan
     * begins TODAY, at the weight the user is at today.
     *
     * Anchoring the start to the last entry's date instead puts the plan line's origin
     * in the past, and the plan then expects progress for days that elapsed before it
     * existed — so the very first day already reads as behind schedule. On a plan asking
     * for more than 0.05 kg a day, one missed weigh-in is enough to turn the whole app
     * amber before the user has done anything.
     */
    fun newPlan(
        today: LocalDate,
        startKg: Float,
        targetKg: Float,
        mode: PlanMode,
        targetDate: LocalDate?,
        ratePerWeek: Float?,
    ): Plan = Plan(
        startDate = today,
        startKg = startKg,
        targetKg = targetKg,
        mode = mode,
        targetDate = if (mode == PlanMode.BY_DATE) targetDate else null,
        ratePerWeek = if (mode == PlanMode.AT_PACE) ratePerWeek else null,
    )

    /** Today's entry, whatever put it there, or null when the day is still blank. */
    fun todaysEntry(entries: List<WeightEntry>, today: LocalDate): WeightEntry? =
        entries.lastOrNull { it.date == today }

    /**
     * What a plan about to be started still has to ask for.
     *
     * §3 pins startDate and startKg when the plan is created, so the whole plan
     * line — and every number measured against it — hangs off what the user weighs
     * on the day they set it. Starting from a weight logged last week means the
     * first day is already ahead or behind of a line drawn through a number that is
     * no longer true, so a plan is not started until today has a weight.
     *
     * A record Health Connect supplied is not the same as the user saying so — it
     * may be a scale reading from this morning or another app's daily echo of an
     * old figure — so it is offered for confirmation rather than taken.
     */
    fun startWeightNeed(entries: List<WeightEntry>, today: LocalDate): StartWeightNeed {
        val entry = todaysEntry(entries, today) ?: return StartWeightNeed.ASK
        return if (entry.source == EntrySource.MANUAL) StartWeightNeed.READY
        else StartWeightNeed.CONFIRM_SYNCED
    }

    /**
     * §13: a target equal to, or past, the start weight in the wrong direction is
     * rejected at edit time. Returns null when the target is acceptable.
     */
    fun validateTarget(startKg: Float, targetKg: Float): String? = when {
        abs(startKg - targetKg) < 0.05f -> "Target is the same as your starting weight."
        else -> null
    }

    /** The grade for a daily energy figure. One rule, so no two surfaces differ. */
    fun pace(kcalPerDay: Int): PlanPace = when {
        kcalPerDay > MAX_ACTIONABLE_KCAL -> PlanPace.OUT_OF_REACH
        kcalPerDay > STEEP_KCAL -> PlanPace.STEEP
        else -> PlanPace.STEADY
    }

    /**
     * The grade a draft would have, before it is a plan.
     *
     * Built the way the plan really would be and read the way every other surface
     * reads it — [newPlan], then [stats] on its own first day with nothing logged —
     * so the editor cannot quote a figure the home screen will not repeat tomorrow.
     */
    fun draftStats(
        today: LocalDate,
        startKg: Float,
        targetKg: Float,
        mode: PlanMode,
        targetDate: LocalDate?,
        ratePerWeek: Float?,
    ): PlanStats = stats(
        plan = newPlan(today, startKg, targetKg, mode, targetDate, ratePerWeek),
        entries = emptyList(),
        today = today,
    )

    /**
     * The soonest target date at which this weight change stops being out of reach.
     *
     * What the editor offers instead of simply refusing: a plan that asks for more
     * than [MAX_ACTIONABLE_KCAL] a day needs either a lighter goal or more days, and
     * this is the fewest days that will do it.
     *
     * Rounded up and no further. A day of margin was added at first, on the theory
     * that landing exactly on the threshold would be refused by the same arithmetic
     * that suggested it — it is not, because [pace] refuses what is *over* the
     * threshold, and rounding a figure already at or under it to the nearest 10 kcal
     * cannot carry it above. The margin only made the suggestion later than it needed
     * to be, which a test caught: three days is enough for half a kilo, and it was
     * offering four.
     */
    fun earliestActionableDate(startKg: Float, targetKg: Float, from: LocalDate): LocalDate {
        val kg = abs(startKg - targetKg)
        if (kg < 0.05f) return from.plusDays(1)
        val days = ceil(kg * KCAL_PER_KG / MAX_ACTIONABLE_KCAL).toLong()
        return from.plusDays(max(1L, days))
    }
}
