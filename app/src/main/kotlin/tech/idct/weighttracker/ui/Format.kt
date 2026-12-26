package tech.idct.weighttracker.ui

import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.EntrySource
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
 * Section 12 Copy: warm but factual. Numbers do the encouraging; the app never
 * congratulates or scolds. Dates are ISO, the clock is 24-hour.
 */
object Format {

    val isoDate: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE
    val monthDay: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd", Locale.US)
    val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
    private val stamp: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    fun greeting(now: LocalTime = LocalTime.now(), today: LocalDate = LocalDate.now()): String {
        val part = when (now.hour) {
            in 0..11 -> "morning"
            in 12..17 -> "afternoon"
            else -> "evening"
        }
        val day = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
        return "$day $part"
    }

    /** "−0.4 vs plan" when ahead, "+0.4 vs plan" when behind, "0.0 vs plan" on the line. */
    fun aheadChip(stats: PlanStats, unit: WeightUnit): String {
        // A reached plan is measured against its goal, not against a line drawn to
        // somewhere already arrived at. The sign belongs to the weight either way:
        // "+0.4 vs goal" is 0.4 kg over it, which is the wrong side.
        if (stats.reached) {
            if (stats.holdingSteady) return Units.format(0f, unit) + " vs goal"
            val sign = if (stats.overGoalKg > 0) "+" else "−"
            return sign + Units.format(abs(stats.overGoalKg), unit) + " vs goal"
        }
        if (stats.stopped) return STOPPED
        if (stats.onPlan) return Units.format(0f, unit) + " vs plan"
        val prefix = if (stats.aheadKg >= 0) "−" else "+"
        return prefix + Units.format(abs(stats.aheadKg), unit) + " vs plan"
    }

    fun aheadLine(stats: PlanStats, unit: WeightUnit): String = when {
        // Reached: the goal is a level to hold, and the only number is the margin
        // above or below it. Checked first, because a reached plan is no longer
        // described by its deadline or by how it is doing against the line.
        stats.holdingSteady -> "On target"
        stats.overGoal -> "${Units.formatWithUnit(stats.overGoalKg, unit)} over"
        stats.underGoal -> "${Units.formatWithUnit(-stats.overGoalKg, unit)} under"
        stats.stopped -> STOPPED
        !stats.dated -> "No deadline set"
        // Day zero: the plan is taking today's weight as its baseline.
        !stats.scheduleStarted -> "Starts from today"
        // Within the threshold on either side the margin is not a verdict — see
        // PlanStats.onPlan. "0.0 kg behind", in green, was the wrong word.
        stats.onPlan -> "On plan"
        stats.aheadKg >= 0 -> "${Units.formatWithUnit(stats.aheadKg, unit)} ahead"
        else -> "${Units.formatWithUnit(-stats.aheadKg, unit)} behind"
    }

    /**
     * Change over the last seven days as a plain weight delta, so a gain plan reads
     * "+0.4" when the number went up regardless of whether that is progress.
     */
    fun weekChange(stats: PlanStats, unit: WeightUnit): String {
        val change = stats.weekChangeKg ?: return "—"
        val delta = -change * stats.direction
        return Units.formatSigned(delta, unit)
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
        stats.overGoal ->
            "goal reached, ${Units.formatWithUnit(stats.overGoalKg, unit)} over it"
        stats.underGoal ->
            "goal reached, ${Units.formatWithUnit(-stats.overGoalKg, unit)} under it"
        stats.stopped -> "plan stopped, ${Units.formatWithUnit(-stats.aheadKg, unit)} behind it"
        stats.missed -> "target date passed, ${Units.formatWithUnit(stats.leftKg, unit)} to go"
        !stats.dated -> "${Units.formatWithUnit(stats.leftKg, unit)} to the goal"
        !stats.scheduleStarted -> "starting from today"
        stats.onPlan -> "on plan"
        stats.aheadKg >= 0 -> "${Units.formatWithUnit(stats.aheadKg, unit)} ahead of plan"
        else -> "${Units.formatWithUnit(-stats.aheadKg, unit)} behind plan"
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
        stats: PlanStats,
        unit: WeightUnit,
        from: LocalDate,
        to: LocalDate,
        today: LocalDate?,
        /** False where the goal is out of view, and the chart only points at it. */
        goalInFrame: Boolean = true,
    ): String = buildString {
        append("Weight chart, ")
        append(from.format(isoDate))
        append(" to ")
        append(to.format(isoDate))
        if (today != null) {
            append(", today ")
            append(today.format(isoDate))
        }
        if (!goalInFrame) append(", goal of ${Units.formatWithUnit(stats.targetKg, unit)} further on")
        append(", ")
        append(planVerdict(stats, unit))
    }

    /**
     * The widget headers' figures in words. A launcher reads type out as it is
     * written, and these headers are written tight: "−0.4 / 7d" is a minus sign, a
     * slash and a letter, and "43%" on its own is a percentage of nothing. Each of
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
            weekChange(stats, unit).none { it in '1'..'9' } -> "no change over seven days"
            delta < 0f -> "$size down over seven days"
            else -> "$size up over seven days"
        }
    }

    /** "goal 81.0 kg", for the widgets' "81.0 goal". */
    fun spokenGoal(stats: PlanStats, unit: WeightUnit): String =
        "goal ${Units.formatWithUnit(stats.targetKg, unit)}"

    /** "43% of plan", for a bare percentage and for the ring's own picture. */
    fun spokenProgress(stats: PlanStats): String = "${percent(stats)} of plan"

    /** [rateNeeded] said aloud: the slash is read out as a slash. */
    fun spokenRateNeeded(stats: PlanStats, unit: WeightUnit): String = when {
        stats.reached -> "holding ${Units.formatWithUnit(stats.targetKg, unit)}"
        !stats.dated -> "no daily rate, no date set"
        stats.stopped -> "no daily rate, plan stopped"
        stats.targetDatePassed -> "target date has passed"
        else -> "${Units.format(stats.neededPerDay, unit, 2)} ${unit.label} a day needed"
    }

    /** [weekPace] said aloud, for the same reason. */
    fun spokenWeekPace(stats: PlanStats, unit: WeightUnit): String =
        if (stats.hasRate || stats.stopped) {
            val verb = if (stats.stopped) "asked" else "asks"
            "the plan $verb ${Units.format(stats.planRatePerDay * 7f, unit, 2)} ${unit.label} a week"
        } else {
            weekPace(stats, unit).lowercase()
        }

    /**
     * A row of the history, which is four fragments placed in a line: a date with
     * no year, a weight with no unit, a signed delta and a source word. Read out
     * one after another they are "09-08, 79.2, minus 0.2, Manual"; read as a
     * sentence they are what the row means.
     */
    fun spokenEntry(entry: WeightEntry, delta: Float?, unit: WeightUnit): String {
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

    /** What the plan asks of a week, or asked until it stopped. */
    fun weekPace(stats: PlanStats, unit: WeightUnit): String = when {
        stats.reached -> "Goal reached"
        stats.stopped -> "Plan asked ${Units.format(stats.planRatePerDay * 7f, unit, 2)} / week"
        !stats.dated -> "Open-ended goal"
        stats.targetDatePassed -> "Target date passed"
        else -> "Plan asks ${Units.format(stats.planRatePerDay * 7f, unit, 2)} / week"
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

    fun percent(stats: PlanStats): String = "${(stats.progress * 100).roundToInt()}%"

    fun rateNeeded(stats: PlanStats, unit: WeightUnit): String = when {
        // Before the date: a reached plan asks for nothing, and "0.00 kg / day
        // needed" — or "Target date has passed", the morning after — said so badly.
        stats.reached -> "Holding ${Units.formatWithUnit(stats.targetKg, unit)}"
        !stats.dated -> "No daily rate — no date set"
        stats.stopped -> "No daily rate — plan stopped"
        stats.targetDatePassed -> "Target date has passed"
        else -> "${Units.format(stats.neededPerDay, unit, 2)} ${unit.label} / day needed"
    }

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
     * What the app says instead of an energy figure that has run away from what a
     * person could do. Every surface prints the same words, in amber, so the one
     * state where the number would be a demand rather than a fact reads the same
     * on the home screen and on the launcher. See [PlanStats.kcalOutOfReach].
     */
    const val OUT_OF_REACH = "Most likely impossible"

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

    /**
     * [draftEnergy] said aloud, and null on exactly the same terms.
     *
     * The written form spends "≈" and a spaced slash on being short, and a screen
     * reader gets neither — `ScreenSpeechTest` failed on this line the first time it
     * shipped, which is what that rule is for. Only the figure needs rewriting; the
     * sentences after it are already words.
     */
    fun spokenDraftEnergy(stats: PlanStats): String? {
        val written = draftEnergy(stats) ?: return null
        val word = if (stats.direction > 0) "deficit" else "surplus"
        return written.replace(
            "≈${stats.planKcalRounded} kcal / day $word",
            "about ${stats.planKcalRounded} kcal a day $word",
        )
    }

    /** The widget-sized version: "−370 kcal / day" for a deficit, "+" for a surplus. */
    fun kcalCompact(stats: PlanStats): String? {
        if (!stats.hasKcal) return null
        if (stats.kcalOutOfReach) return OUT_OF_REACH
        val sign = if (stats.direction > 0) "−" else "+"
        return "$sign${stats.neededKcalRounded} kcal / day"
    }

    /**
     * Section 4: home shows the sync state as one line, with a manual "Sync now"
     * beside it.
     */
    fun syncLine(settings: AppSettings): String {
        if (!settings.healthConnectEnabled) return "Manual entries only"
        val at = settings.lastSyncAt ?: return "Health Connect · not synced yet"
        val time = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalTime().format(clock)
        return if (settings.backgroundSyncEnabled) {
            "Health Connect · background sync $time"
        } else {
            "Health Connect · synced on open, $time"
        }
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

    /** What "Delete all data" takes, and what it leaves for somebody with an account. */
    fun deleteAllNote(signedIn: Boolean): String =
        if (signedIn) {
            "Entries, plan and settings are removed from this phone. Your widget unlock is kept. " +
                "You are signed out here. A backup in your account stays; clear it under " +
                "Account & backup first if you want it gone."
        } else {
            "Entries, plan and settings are removed from this phone and cannot be recovered. " +
                "Your widget unlock is kept."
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
     * Today's entry is named by where it came from. "Already logged today" over a
     * figure the user never entered is the false reminder this was reported as:
     * a synced record is Health Connect's word, not theirs, so it is attributed —
     * and the notification keeps its inline Log field, so the real number can
     * still go in over it.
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
            val weight = Units.formatWithUnit(loggedToday.kg, unit)
            parts += if (loggedToday.source == EntrySource.MANUAL) {
                "Already logged today: $weight."
            } else {
                "Health Connect has $weight for today."
            }
        }
        if (plan != null) {
            val stats = PlanMath.stats(plan, entries, today)
            parts += when {
                // §9's card follows the plan's state, and a reached plan's state is
                // a level being held rather than a race that was won last month.
                stats.overGoal ->
                    "You're ${Units.formatWithUnit(stats.overGoalKg, unit)} over your goal of " +
                        "${Units.formatWithUnit(stats.targetKg, unit)}."
                stats.reached ->
                    "You're holding ${Units.formatWithUnit(stats.targetKg, unit)}."
                !stats.dated -> "${Units.formatWithUnit(stats.leftKg, unit)} to your goal."
                stats.stopped -> "Your plan has stopped. A new one is ready in the app."
                !stats.scheduleStarted -> "Your plan starts from today."
                stats.targetDatePassed ->
                    "The target date has passed — ${Units.formatWithUnit(stats.leftKg, unit)} to your goal."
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
     * "Yesterday you were 79.4 kg" — or, when the last entry is older than that,
     * its ISO date. The reminder and the log sheet both say this, from here, so
     * neither can call a week-old entry yesterday's again.
     */
    fun lastWeighIn(entries: List<WeightEntry>, today: LocalDate, unit: WeightUnit): String? {
        val last = entries.lastOrNull { it.date < today } ?: return null
        val weight = Units.formatWithUnit(last.kg, unit)
        return if (last.date == today.minusDays(1)) {
            "Yesterday you were $weight"
        } else {
            "Last logged $weight on ${last.date.format(isoDate)}"
        }
    }

    /** Prepended to the reminder when an inline reply could not be saved. */
    fun rejectedWeight(unit: WeightUnit): String =
        "Not saved — enter a weight ${Units.plausibleRangeLabel(unit)}."

    /**
     * The heading on the card that offers a new goal, which counts in the units a
     * person would: weeks while they are round, days otherwise.
     */
    fun heldHeadline(stats: PlanStats): String {
        val days = stats.heldDays
        val weeks = days / 7
        val span = when {
            weeks >= 2 && days % 7 == 0 -> "$weeks weeks"
            weeks >= 2 -> "over $weeks weeks"
            else -> "$days days"
        }
        return "Held for $span"
    }

    /** And its sentence: where the goal stands today, then the offer. */
    fun heldNote(stats: PlanStats, unit: WeightUnit): String {
        val where = when {
            stats.overGoal ->
                "You're ${Units.formatWithUnit(stats.overGoalKg, unit)} over it today."
            stats.underGoal ->
                "You're ${Units.formatWithUnit(-stats.overGoalKg, unit)} under it today."
            else -> "You're right on it today."
        }
        return "You reached ${Units.formatWithUnit(stats.targetKg, unit)} on " +
            "${stats.reachedOn?.format(isoDate) ?: "your target date"}. $where " +
            "A new goal starts from where you are now."
    }

    /** The state of a plan that was lost before its date, wherever there is room for it. */
    const val STOPPED = "Plan stopped"

    /**
     * Why the plan stopped, and the way back into it. §12: the two weights and the
     * rule, without a word about whose fault it is.
     */
    fun stoppedNote(stats: PlanStats, unit: WeightUnit): String {
        val band = Units.formatWithUnit(PlanMath.TOLERANCE_KG, unit)
        val now = Units.formatWithUnit(stats.currentKg, unit)
        if (stats.targetDatePassed) {
            return "You were more than $band behind it for the week before its date, " +
                "${stats.targetDate?.format(isoDate)}. You are at $now."
        }
        return "You have been more than $band behind it for a week: its line is at " +
            "${Units.formatWithUnit(stats.planKgToday, unit)} today and you are at $now. " +
            "A weight within $band of the line picks it up again."
    }

    /** "75.0 kg by 2027-03-14", for the plan offered in place of a stopped one. */
    fun suggestedGoal(suggested: SuggestedPlan, unit: WeightUnit): String =
        "${Units.formatWithUnit(suggested.plan.targetKg, unit)} by " +
            "${PlanMath.targetDate(suggested.plan)?.format(isoDate)}"

    /** Its pace, and where that pace came from. */
    fun suggestedPace(suggested: SuggestedPlan, unit: WeightUnit): String {
        val draft = PlanMath.stats(suggested.plan, emptyList(), suggested.plan.startDate)
        val why = when (suggested.basis) {
            PaceBasis.OWN -> "the pace you have kept so far"
            PaceBasis.GENTLER -> "gentler than before"
            PaceBasis.SAME -> "the same pace as before"
        }
        return "${Units.formatWithUnit(draft.planRatePerDay * 7f, unit, 2)} a week from " +
            "${Units.formatWithUnit(suggested.plan.startKg, unit)}, $why."
    }

    /** The closing sentence on the Plan screen, comparing the user's pace to the plan's. */
    fun planNote(stats: PlanStats, unit: WeightUnit): String {
        if (!stats.dated) {
            return "Without a date there is no daily rate and no plan line — just your weight and the goal."
        }
        // A finished plan's note follows its ending. "Edit the plan" on a missed
        // plan is exactly the path the new-plan card above replaces — editing keeps
        // the stale origin — and a reached plan is not to be compared to a pace it
        // has already beaten, nor told its date has passed.
        if (stats.reached) {
            val held = when {
                stats.overGoal ->
                    "You're ${Units.formatWithUnit(stats.overGoalKg, unit)} over it today."
                stats.underGoal ->
                    "You're ${Units.formatWithUnit(-stats.overGoalKg, unit)} under it today."
                else -> "You're holding it."
            }
            return "You reached your goal of ${Units.formatWithUnit(stats.targetKg, unit)} " +
                "on ${stats.reachedOn?.format(isoDate) ?: "your target"}. $held " +
                "Set a new goal whenever you're ready."
        }
        if (stats.stopped) {
            return "The plan has stopped, because its line has been out of reach for a week. " +
                "The suggested plan keeps the goal and starts from what you weigh today."
        }
        if (stats.missed) {
            return "The target date has passed, so there is no daily rate left to ask for. " +
                "A new plan keeps the goal and starts from today."
        }
        if (stats.targetDatePassed) {
            return "The target date has passed. Edit the plan to set a new one, or switch to no deadline."
        }
        // The Plan screen prints the catch-up rate as a weight and never as energy,
        // so it had no way to say what the home screen says once that rate has run
        // away — 4.20 kg a week on the deadline morning of a one-kilo plan, stated
        // as a plain requirement. The caveat goes in front of whatever follows.
        val caveat = if (stats.kcalOutOfReach) {
            "Catching up in the days left would take more than anybody can do, " +
                "so the rates above are arithmetic rather than advice. "
        } else {
            ""
        }
        if (stats.trendPerDay <= 0.001f) {
            return caveat + "There is not enough movement yet to project a finish date. " +
                "The dashed line on the home chart is what the plan asks for."
        }
        val ownPace = Units.format(stats.trendPerDay * 7f, unit, 2)
        val planPace = Units.format(stats.planRatePerDay * 7f, unit, 2)
        val comparison = when {
            stats.trendPerDay > stats.planRatePerDay * 1.05f -> "a little faster than the plan needs"
            stats.trendPerDay < stats.planRatePerDay * 0.95f -> "a little slower than the plan needs"
            else -> "almost exactly what the plan needs"
        }
        // "The dotted line" is on the home chart; this note is on the Plan screen,
        // which has no chart, so the line is named by where it lives.
        return caveat + "Your own pace is $ownPace ${unit.label} a week, $comparison. " +
            "The plan asks for $planPace ${unit.label}. " +
            "The dotted line on the home chart projects where your pace lands you."
    }
}
