package tech.idct.weighttracker.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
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
    /**
     * Positive means on the good side of the plan line. Until today has a weight,
     * yesterday's is held against the line of its own day: the line went down overnight
     * and the reader has not been near the scale, so somebody exactly on plan was behind
     * every morning. An older weight is held against today's line.
     */
    val aheadKg: Float,
    val behind: Boolean,
    val lostKg: Float,
    val leftKg: Float,
    val planRatePerDay: Float,
    val neededPerDay: Float,
    val neededPerWeek: Float,
    /** The line through the recent readings, or null while there are too few. */
    val trend: Trend?,
    /** The day that line meets the goal. [outlook] says why, when there is none. */
    val projectedFinish: LocalDate?,
    val outlook: Outlook,
    val progress: Float,
    /** What the last week did, in the plan's own sign. See [PlanMath.weekChange]. */
    val weekChangeKg: Float?,
    /** §13: target date in the past suppresses the daily rate and invites an edit. */
    val targetDatePassed: Boolean,
    /** Where the plan is in its life. Exactly one of the four, see [PlanState]. */
    val state: PlanState,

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
     * How far from the goal the plan was on its last day, off the last reading by then.
     * [leftKg] moves on with every weigh-in after it, and "ran to 12-16 and ended 1.4 kg
     * short" was then a figure from January.
     */
    val endedShortKg: Float,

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
     * Whether the schedule has actually run. False on the day the plan is created:
     * the start weight is that day's weight, so there is nothing yet to be ahead or
     * behind of.
     */
    val scheduleStarted: Boolean,
) {
    val targetKg: Float get() = plan.targetKg
    val startKg: Float get() = plan.startKg

    /** The reader's own pace in the plan's sign, or 0 while there is no [trend]. */
    val trendPerDay: Float get() = trend?.perDay ?: 0f

    /** Whether the last weight is from today or yesterday, so "you are at" is still true. */
    val weighedLately: Boolean
        get() = lastEntryDate != null && lastEntryDate >= todayDate.minusDays(1)

    /** The logged weight has crossed the target, in the plan's own direction. */
    val reached: Boolean get() = state == PlanState.REACHED
    val missed: Boolean get() = state == PlanState.MISSED
    val stopped: Boolean get() = state == PlanState.STOPPED

    /** What to do instead, on a plan that has stopped. See [PlanMath.suggest]. */
    val suggestion: SuggestedPlan? get() = if (stopped) PlanMath.suggest(this) else null

    /**
     * Whether a daily rate is meaningful at all: only a plan still running asks for
     * one. A reached plan has nothing left to ask, and a stopped or missed one has
     * lost the right to.
     */
    val hasRate: Boolean get() = dated && state == PlanState.RUNNING && !targetDatePassed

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
     *
     * Nor is there a line in the last days of a plan that is all but there: 0.3 kg with
     * one day to go is past [PlanMath.MAX_ACTIONABLE_KCAL], and it is also less than a
     * body moves overnight. Neither the figure nor "impossible" is true of it.
     */
    val hasKcal: Boolean
        get() = hasRate && neededKcalRounded > 0 && (!pastActionable || PlanMath.outsideBand(leftKg))

    private val pastActionable: Boolean get() = neededKcalRounded > PlanMath.MAX_ACTIONABLE_KCAL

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
    val kcalOutOfReach: Boolean get() = hasKcal && pastActionable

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
     * Within the same threshold of the goal that [onPlan] allows around the plan
     * line, on either side. Neither over nor under is a verdict at 0.0 kg.
     */
    val holdingSteady: Boolean get() = reached && abs(overGoalKg) <= PlanMath.BEHIND_THRESHOLD_KG

    /** Back over the goal by enough to say so. The amber case; see [behind]. */
    val overGoal: Boolean get() = reached && overGoalKg > PlanMath.BEHIND_THRESHOLD_KG

    /**
     * Whether a goal once reached can still be called held: the weight is no further over it
     * than the band, and it was measured within the last week.
     */
    val held: Boolean
        get() = reached && !PlanMath.outsideBand(overGoalKg) &&
            lastEntryDate != null && lastEntryDate > todayDate.minusDays(7)

    /** How many days the plan took to reach its goal, or null while it has not. */
    val daysToReach: Int?
        get() = reachedOn?.let { PlanMath.dayIndex(startDate, it).coerceAtLeast(1) }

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

/**
 * Where a plan is in its life. One value and not three flags, so that no plan can be
 * two of these at once and every surface asks the same question.
 */
enum class PlanState {
    /** Under way, or created today, or undated, or lapsed with nothing ever logged. */
    RUNNING,

    /**
     * Lost before its date: more than [PlanMath.TOLERANCE_KG] behind the line on
     * [PlanMath.STOP_AFTER_DAYS] days in a row. Its numbers stop asking for anything
     * and a new plan is suggested where the chart was. Not final: a weight back
     * inside the band picks the plan up again.
     */
    STOPPED,

    /** The goal was met, on some day since the plan began. Never undone. */
    REACHED,

    /** The date went by with the goal not met, on a plan that was still running. */
    MISSED,
}

/** Whether the readings point at a finish, and if not, why. See [PlanStats.projectedFinish]. */
enum class Outlook {
    /** They do, and [PlanStats.projectedFinish] is the day. */
    LANDS,

    /** The day they pointed at has passed without a new weight to go on. */
    GONE_BY,

    /** More than ten years off, which is not a date anybody can use. */
    TOO_FAR,

    /** The weight is not moving. */
    STANDING_STILL,

    /** It is moving away from the goal. */
    MOVING_AWAY,

    /** Fewer days of readings than [PlanMath.trendMinDays]. */
    TOO_FEW_READINGS,

    /** The plan is over, and nothing is projected from it. */
    OVER,
}

/** The plan offered in place of a stopped one: the same goal, from today's weight. */
data class SuggestedPlan(val plan: Plan, val basis: PaceBasis)

/** Where the pace of a [SuggestedPlan] came from, so the card can say. */
enum class PaceBasis {
    /** What the reader has really been losing (or gaining) since the old plan began. */
    OWN,

    /** That was worth too little to plan on, so slower than the old plan asked. */
    GENTLER,

    /** The old plan was already as slow as a plan is worth being. */
    SAME,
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

/**
 * The line through the recent readings: [perDay] in the plan's own sign, positive for
 * progress, and the weight the line stands at on the day of the last reading.
 */
data class Trend(val perDay: Float, val endKg: Float)

object PlanMath {

    /** §5: the tolerance band is the plan line ±0.6 kg. */
    const val TOLERANCE_KG = 0.6f

    /**
     * Whether a distance on the wrong side of the line or the goal is more than the band.
     * The gram on top is for float sums: 0.6 kg typed is not outside a band of 0.6 kg.
     */
    fun outsideBand(kg: Float): Boolean = kg > TOLERANCE_KG + 1e-3f

    /**
     * The energy shorthand behind the kcal figures: one kilogram of body weight
     * is taken as roughly 8400 kcal. An approximation by design — the app rounds
     * the figure to the nearest 10 kcal and offers it as guidance, never as a
     * prescription.
     */
    const val KCAL_PER_KG = 8400f

    /**
     * How many days in a row outside the band, on the wrong side, stop a plan.
     *
     * A week. One bad morning is water and three are a weekend, but a line that has
     * been out of reach for seven days is no longer describing anybody's diet, and a
     * chart of it is mostly the distance between the two.
     */
    const val STOP_AFTER_DAYS = 7

    /**
     * The slowest pace a suggested plan will ask for, in kg a week. Below it a week's
     * progress is smaller than a day's noise and the finish is years away.
     */
    const val GENTLE_KG_PER_WEEK = 0.25f

    /** §5: behind the plan line by more than 0.05 kg turns everything amber. */
    const val BEHIND_THRESHOLD_KG = 0.05f

    /**
     * Two weights this close are one weight: half of 0.1 lb, the finest step either unit
     * prints. See [meets].
     */
    const val SAME_KG = 0.0227f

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

    /** How far below the last weight a first plan opens, and the least a date is offered for. */
    private const val FIRST_GOAL_KG = 5f

    /**
     * The paces a plan can be set to and dates are offered for, in kg a week. The fastest is
     * still under [STEEP_KCAL], so nothing the app offers by itself is a hard plan.
     */
    val OFFERED_PACES = listOf(0.7f, 0.5f, 0.34f, GENTLE_KG_PER_WEEK)

    /** Up to here a date is offered as so many weeks from today, and after it as the end of a month. */
    private const val OFFERED_IN_WEEKS_DAYS = 56

    /** How far back the pace is measured: six weeks. See [trend]. */
    private const val TREND_WINDOW_DAYS = 42L

    /** The least that window may span before the whole plan is used instead. */
    private const val TREND_MIN_SPAN_DAYS = 14

    /** The slowest pace, in kg a day, that a finish is projected from. */
    private const val STILL_KG_PER_DAY = 0.001f

    /** A projection more than ten years out is not information, it is noise. */
    private const val FURTHEST_FINISH_DAYS = 3650L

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
     * absurd date. Null when there is not enough to go on.
     *
     * It is a straight line fitted through every reading of the last
     * [TREND_WINDOW_DAYS], not the slope from the first reading to the last. A body
     * moves about half a kilo from one morning to the next, and measured between two
     * readings that half kilo goes straight into the answer: simulated on the §5
     * plan, the projected finish on day 57 jumped 27 days overnight, against 4 for
     * the fitted line. Six weeks is long enough to see through the noise and short
     * enough to notice a stall while it is happening.
     *
     * Only entries from [since] onward count — the plan's start date. The pace the
     * app prints as "on pace" is the pace since the plan began; the §5 worked example
     * measures exactly that. Taken over the whole history, a year of pre-plan gain
     * either hid the projection (wrong direction) or diluted two months of steady
     * loss into a finish date years out.
     */
    fun trend(entries: List<WeightEntry>, direction: Float, since: LocalDate, minDays: Int = 1): Trend? {
        val all = entries.filter { !it.date.isBefore(since) }
        val last = all.lastOrNull() ?: return null
        val recent = all.filter { !it.date.isBefore(last.date.minusDays(TREND_WINDOW_DAYS)) }
        // Somebody who weighs in now and then can have six weeks holding only the last
        // two mornings, and a line through those is the noise itself.
        val used = if (dayIndex(recent.first().date, last.date) >= TREND_MIN_SPAN_DAYS) recent else all
        if (dayIndex(used.first().date, last.date) < max(1, minDays)) return null

        val days = used.map { dayIndex(last.date, it.date).toDouble() }
        val meanDay = days.average()
        val meanKg = used.map { it.kg.toDouble() }.average()
        val spread = days.sumOf { (it - meanDay) * (it - meanDay) }
        val slope = days.indices.sumOf { (days[it] - meanDay) * (used[it].kg - meanKg) } / spread
        return Trend(
            perDay = (-slope * direction).toFloat(),
            endKg = (meanKg - slope * meanDay).toFloat(),
        )
    }

    /**
     * How many days of readings a projection waits for. A week, because the first
     * days of any plan are mostly water and the date they give swings by months; a
     * quarter of the plan when it is shorter than four weeks, or a seven-day plan
     * would finish before it had one.
     */
    fun trendMinDays(plan: Plan): Int {
        val span = spanDays(plan)
        return if (span <= 0) 7 else min(7, max(1, span / 4))
    }

    /**
     * What a week does to the weight, in the plan's own sign: the average of the last
     * seven days against the average of the seven before them. It is printed as
     * "vs last week", because that is what it is: after a turn it lags behind the last
     * seven mornings by about half a week.
     *
     * Two single mornings used to be compared, and half a kilo of ordinary noise on
     * each of them pointed the wrong way on 29 mornings in a hundred for somebody
     * losing steadily at the §5 pace. The averages do on 7. Days without a reading
     * can leave the two averages more than a week apart, and the difference is then
     * scaled down to seven days. It is never scaled up: in the second week of a plan the
     * averages are four days apart, and stretched to seven they gave one heavy first
     * morning 1.8 kg for 1.0 kg lost. Nothing at all comes back when either week is
     * empty, or when the last reading is too old to be called this week's.
     */
    fun weekChange(entries: List<WeightEntry>, direction: Float, today: LocalDate): Float? {
        val last = entries.lastOrNull()?.takeIf { it.date >= today.minusDays(3) } ?: return null
        val (thisWeek, before) = entries
            .filter { it.date > last.date.minusDays(14) }
            .partition { it.date > last.date.minusDays(7) }
        if (before.isEmpty()) return null
        fun List<WeightEntry>.day() = map { dayIndex(today, it.date) }.average()
        fun List<WeightEntry>.kg() = map { it.kg.toDouble() }.average()
        val apart = thisWeek.day() - before.day()
        return ((before.kg() - thisWeek.kg()) * min(1.0, 7 / apart) * direction).toFloat()
    }

    /**
     * Compute everything from a plan and the full, date-ascending history.
     * [today] is passed in rather than read from the clock so this stays testable.
     */
    fun stats(plan: Plan, entries: List<WeightEntry>, today: LocalDate): PlanStats {
        val direction = directionOf(plan)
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
        val judgedOn = if (last?.date == today.minusDays(1)) daysSince - 1 else daysSince
        val aheadKg = if (scheduleStarted) (planKgAt(plan, judgedOn) - currentKg) * direction else 0f

        // Reaching a goal is something that HAPPENED, not a state a heavy morning
        // can undo. It used to be read off the current weight alone, so logging
        // 75.4 the day after touching 75.0 took the plan back to "behind plan" —
        // and, past the target date, all the way to `missed`, turning "You did it"
        // into "Time is up" over 400 grams. The history is what settles it — this
        // plan's own history. A reading from before the plan began belongs to an
        // earlier attempt: somebody who was 74.8 last winter, put it back on and
        // starts for 75 again was handed the trophy on the first morning.
        //
        // The first crossing and not the latest one: a week of holding is not
        // restarted by a good morning in the middle of it.
        val reachedOn = counted.firstOrNull { reaches(it, plan) }?.date
        val reached = reachedOn != null

        // Where the reader stands against the goal itself: positive is over it, on
        // the wrong side, and negative is under it with room to spare. It is the
        // number a plan has left once it has been reached, and the only one — the
        // margin from the plan line belongs to a journey already finished.
        val overGoalKg = (currentKg - plan.targetKg) * direction

        val lostKg = (plan.startKg - currentKg) * direction
        val leftKg = max(0f, (currentKg - plan.targetKg) * direction)
        val lastInPlan = counted.lastOrNull { targetDate == null || !it.date.isAfter(targetDate) }
        val endedShortKg = max(0f, ((lastInPlan?.kg ?: currentKg) - plan.targetKg) * direction)

        // The target date itself still counts: the plan has not lapsed until the day
        // after it. `>=` retired the rate a day early and made the Plan screen invite
        // an edit on the deadline morning.
        val targetDatePassed = dated && span > 0 && daysSince > span
        val daysLeft = max(1, span - daysSince)

        // One state, in this order. Reaching the goal outranks everything, because it
        // happened. A plan already lost when its date came round stays stopped rather
        // than being declared missed on top of it: the reader has been told once, and
        // a second ending for the same plan is the app repeating itself.
        val state = when {
            reached -> PlanState.REACHED
            dated && lostForAWeek(plan, counted, direction, today) -> PlanState.STOPPED
            targetDatePassed && counted.isNotEmpty() -> PlanState.MISSED
            else -> PlanState.RUNNING
        }
        val running = state == PlanState.RUNNING

        // §6's amber, and on a reached plan it is the margin over the goal that
        // decides it rather than the margin from a plan line the reader has already
        // left behind. The threshold is the same one, deliberately: one rule governs
        // the colour everywhere, so a bounce that reads as "over" reads as amber for
        // exactly the reason it reads as "behind" on a plan still running. A stopped
        // plan stopped for being behind, whatever this morning's margin is.
        val behind = when (state) {
            PlanState.REACHED -> overGoalKg > BEHIND_THRESHOLD_KG
            PlanState.STOPPED -> true
            else -> scheduleStarted && aheadKg < -BEHIND_THRESHOLD_KG
        }

        val planRatePerDay = if (dated && span > 0) (plan.startKg - plan.targetKg) * direction / span else 0f
        val neededPerDay = if (dated && running && !targetDatePassed) leftKg / daysLeft else 0f

        // Nothing to project towards on a plan already reached: the date it would
        // give is today, for ever, which is what PLAN/04 found on the home screen
        // and on the 4x4's tile weeks after the trophy.
        val trend = if (reached) null
        else trend(counted, direction, since = plan.startDate, minDays = trendMinDays(plan))
        // Nor on one that is over. A stopped plan has a suggestion carrying the date worth
        // reading, and a missed one said "On pace: tomorrow" for as long as its fitted
        // line had crossed a goal the readings had not.
        val daysToGo = trend?.takeIf { running && it.perDay > STILL_KG_PER_DAY }?.daysTo(plan)
        // Counted from the reading the line ends at. Counted from today it moved a day
        // later for every day nobody logged, at a pace that had not changed.
        val landing = daysToGo?.takeIf { it <= FURTHEST_FINISH_DAYS }?.let { last?.date?.plusDays(it) }
        val outlook = when {
            !running -> Outlook.OVER
            trend == null -> Outlook.TOO_FEW_READINGS
            landing != null -> if (landing >= today) Outlook.LANDS else Outlook.GONE_BY
            daysToGo != null -> Outlook.TOO_FAR
            trend.perDay * 7f < -BEHIND_THRESHOLD_KG -> Outlook.MOVING_AWAY
            else -> Outlook.STANDING_STILL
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
            state = state,
            overGoalKg = overGoalKg,
            endedShortKg = endedShortKg,
            reachedOn = reachedOn,
            todayDate = today,
            planRatePerDay = planRatePerDay,
            neededPerDay = neededPerDay,
            neededPerWeek = neededPerDay * 7f,
            trend = trend,
            projectedFinish = landing.takeIf { outlook == Outlook.LANDS },
            outlook = outlook,
            progress = progress,
            weekChangeKg = weekChange(counted, direction, today),
            targetDatePassed = targetDatePassed,
            scheduleStarted = scheduleStarted,
        )
    }

    /**
     * Days from the last reading until this line meets the goal. From where the fitted line
     * stands rather than from this morning's reading, so one heavy breakfast does not move
     * the finish by a week. A line that has crossed ahead of the readings lands the day
     * after them, not on the same day: the goal has not been met yet.
     */
    private fun Trend.daysTo(plan: Plan): Long =
        max(1L, ((endKg - plan.targetKg) * directionOf(plan) / perDay).roundToLong())

    /** 1 for a plan to lose, -1 for one to gain. */
    private fun directionOf(plan: Plan): Float = if (plan.targetKg <= plan.startKg) 1f else -1f

    /** Whether [entry] finishes [plan]: logged since it began, at its goal or past it. */
    fun reaches(entry: WeightEntry, plan: Plan): Boolean =
        !entry.date.isBefore(plan.startDate) && meets(entry.kg, plan.targetKg, directionOf(plan))

    /**
     * Whether [kg] is at the goal or past it. A goal set in one unit is met at the same
     * figure in the other.
     *
     * Read in kilograms, a goal set in pounds is up to 0.05 kg under the figure printed for
     * it, so a weight that is a whole tenth of a kilogram is held against that figure. The
     * allowance cannot simply be that wide: it is a tenth of a pound, and somebody weighing
     * in pounds would reach every goal one step early.
     */
    private fun meets(kg: Float, targetKg: Float, direction: Float): Boolean {
        val weighedInKg = kg == Units.asShown(kg, WeightUnit.KG)
        val goal = if (weighedInKg) Units.asShown(targetKg, WeightUnit.KG) else targetKg
        return (kg - goal) * direction <= SAME_KG
    }

    /**
     * Whether the last [STOP_AFTER_DAYS] days were all more than [TOLERANCE_KG] on the
     * wrong side of the line.
     *
     * A day without a weigh-in is judged on the last weight known by then, so walking
     * away from the scale stops a plan as surely as the scale does. Today is judged
     * only once it has a weight of its own; before that the seven days end yesterday,
     * because the morning of the weigh-in that would bring somebody back is no moment
     * to tell them it is over. And after the target date it is the last week *of the
     * plan* that counts: the line is flat from there on, and every plan that ended
     * short would drift into this a week later.
     */
    private fun lostForAWeek(
        plan: Plan,
        counted: List<WeightEntry>,
        direction: Float,
        today: LocalDate,
    ): Boolean {
        val own = counted.filter { !it.date.isBefore(plan.startDate) }
        if (own.isEmpty()) return false
        val deadline = targetDate(plan)
        val end = when {
            deadline != null && today.isAfter(deadline) -> deadline
            own.last().date == today -> today
            else -> today.minusDays(1)
        }
        // Day zero is the baseline and is never judged, so the week has to fit after it.
        if (dayIndex(plan.startDate, end) < STOP_AFTER_DAYS) return false
        return (0L until STOP_AFTER_DAYS).all { back ->
            val day = end.minusDays(back)
            val kg = own.lastOrNull { !it.date.isAfter(day) }?.kg ?: plan.startKg
            outsideBand((kg - planKgAt(plan, dayIndex(plan.startDate, day))) * direction)
        }
    }

    /**
     * The plan to offer in place of one that has stopped: the same goal, starting from
     * the weight the reader is at, at a pace they have shown they can keep.
     *
     * That pace is their own since the old plan began, when it is worth anything. It is
     * never slower than [GENTLE_KG_PER_WEEK], never steep ([STEEP_KCAL]), and never
     * faster than the plan that has just been lost. The date moves; the goal is theirs
     * and is left alone.
     */
    fun suggest(stats: PlanStats): SuggestedPlan {
        val fastest = min(stats.planRatePerDay, STEEP_KCAL / KCAL_PER_KG) * 7f
        val slowest = min(GENTLE_KG_PER_WEEK, fastest)
        val own = stats.trendPerDay * 7f
        val perWeek = max(0.01f, (own.coerceIn(slowest, fastest) * 100).roundToInt() / 100f)
        val days = ceil(stats.leftKg / perWeek * 7f).toLong()
        return SuggestedPlan(
            plan = newPlan(
                today = stats.todayDate,
                startKg = stats.currentKg,
                targetKg = stats.targetKg,
                mode = stats.plan.mode,
                targetDate = stats.todayDate.plusDays(max(1L, days)),
                ratePerWeek = perWeek,
            ),
            basis = when {
                own in slowest..fastest -> PaceBasis.OWN
                perWeek < stats.planRatePerDay * 7f - 0.01f -> PaceBasis.GENTLER
                else -> PaceBasis.SAME
            },
        )
    }

    /** [stats] as they will be once [kg] is saved for [today]. */
    fun statsWith(kg: Float, plan: Plan, entries: List<WeightEntry>, today: LocalDate): PlanStats {
        val weighed = entries.filter { it.date != today } + WeightEntry(today, kg, EntrySource.MANUAL)
        return stats(plan, weighed.sortedBy { it.date }, today)
    }

    // ---- what the editor offers ----------------------------------------------

    /** The goal a first plan opens on. */
    fun firstGoal(currentKg: Float, unit: WeightUnit): Float = Units.onHalf(currentKg - FIRST_GOAL_KG, unit)

    /**
     * The goal after a reached one: 2 kg or 5 lb further the same way, from the goal or from the
     * weight that has already gone past it. The old goal itself is no plan any more, and from a
     * weight a little past it one in the other direction.
     */
    fun nextGoal(stats: PlanStats, unit: WeightUnit): Float {
        val losing = stats.direction > 0f
        val from = if (losing) min(stats.targetKg, stats.currentKg) else max(stats.targetKg, stats.currentKg)
        val further = if (unit == WeightUnit.KG) 2f else Units.fromDisplay(5f, unit)
        return Units.onHalf(from - further * stats.direction, unit)
    }

    /**
     * Four dates for a goal of [targetKg], one for each of [OFFERED_PACES] and never sooner than
     * it needs, so none of them is refused. A pace is kept from [currentKg] today, and by the
     * plan's own line, which begins at [startKg] on [startDate].
     *
     * Without a distance to go by they are the dates of a first plan.
     */
    fun dateOptions(
        startDate: LocalDate,
        startKg: Float,
        currentKg: Float,
        targetKg: Float,
        today: LocalDate,
    ): List<LocalDate> {
        fun arrival(from: LocalDate, kg: Float, perWeek: Float) = from.plusDays(ceil(kg / perWeek * 7f).toLong())
        val nowhere = validateTarget(startKg, targetKg) != null
        val left = if (nowhere) FIRST_GOAL_KG else abs(currentKg - targetKg)
        return OFFERED_PACES.fold(emptyList()) { dates, perWeek ->
            val inTime = maxOf(arrival(today, left, perWeek), arrival(startDate, abs(startKg - targetKg), perWeek))
            dates + roundDate(maxOf(inTime, (dates.lastOrNull() ?: today).plusDays(1)), today)
        }
    }

    /** The first date from [day] on that is a whole number of weeks away, or the end of a month. */
    private fun roundDate(day: LocalDate, today: LocalDate): LocalDate {
        val days = dayIndex(today, day)
        return if (days <= OFFERED_IN_WEEKS_DAYS) today.plusWeeks((days + 6) / 7L)
        else day.with(TemporalAdjusters.lastDayOfMonth())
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

    /**
     * Whether a plan drawn up from [drawnFromKg], the last weight known, runs the other way
     * from [startKg], the one confirmed as it starts. A plan to lose the last 0.6 kg became
     * one to gain 0.3 kg without a word. It is a question and not a refusal, because nobody
     * but the reader knows which is meant: back over an old goal since the last weigh-in,
     * they want exactly the plan this describes.
     */
    fun turnsRound(drawnFromKg: Float?, startKg: Float, targetKg: Float): Boolean =
        drawnFromKg != null && (drawnFromKg - targetKg) * (startKg - targetKg) < 0f

    /**
     * [plan] begun from [kg] instead, or null where that is no longer the plan that was
     * set: it would run the other way, start where it ends, or ask for more than
     * [MAX_ACTIONABLE_KCAL].
     *
     * For another weight on the plan's first day, a second weigh-in or a correction made weeks
     * later, which moves the start with it. Moved without these checks, 74.8 logged over 75.5
     * turned a plan down to 75.0 into a plan to gain 0.2 kg on the morning its goal was reached.
     */
    fun startedFrom(plan: Plan, kg: Float): Plan? {
        val moved = plan.copy(startKg = kg)
        return moved.takeIf {
            validateTarget(kg, plan.targetKg) == null &&
                directionOf(moved) == directionOf(plan) &&
                asked(moved).pace != PlanPace.OUT_OF_REACH
        }
    }

    /**
     * Whether [plan], as edited, would be over the moment it was saved.
     *
     * An edit keeps the plan's first day, so the new line is drawn through weeks already
     * lived. A faster pace can put its end in the past, and a lower goal can leave the
     * last seven days outside its band. An easier goal can have been met already, by one
     * light morning weeks ago. All are fair plans from today and none is one from then, so
     * the editor starts them today instead. A goal today's own weight meets is reached,
     * unless the edit turned the plan round to get there: from 75.6 to 75.0 and now at 76.4,
     * a goal moved to 76.0 is 0.4 kg still to lose and not a gain already made.
     */
    fun overOnceSaved(plan: Plan, before: Plan, entries: List<WeightEntry>, today: LocalDate): Boolean {
        val stats = stats(plan, entries, today)
        return stats.stopped || stats.missed || stats.targetDatePassed || stats.overGoal ||
            stats.reached && stats.direction != directionOf(before)
    }

    /** The grade for a daily energy figure. One rule, so no two surfaces differ. */
    fun pace(kcalPerDay: Int): PlanPace = when {
        kcalPerDay > MAX_ACTIONABLE_KCAL -> PlanPace.OUT_OF_REACH
        kcalPerDay > STEEP_KCAL -> PlanPace.STEEP
        else -> PlanPace.STEADY
    }

    /**
     * What [plan] asks for: read as every surface reads it, on its own first day with nothing
     * logged, so what is said about it before it starts is what Home says that morning.
     */
    fun asked(plan: Plan): PlanStats = stats(plan, emptyList(), plan.startDate)

    /** The grade a draft would have, before it is a plan. */
    fun draftStats(
        today: LocalDate,
        startKg: Float,
        targetKg: Float,
        mode: PlanMode,
        targetDate: LocalDate?,
        ratePerWeek: Float?,
    ): PlanStats = asked(newPlan(today, startKg, targetKg, mode, targetDate, ratePerWeek))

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
