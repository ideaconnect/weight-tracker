package tech.idct.weighttracker.e2e

import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.widget.WidgetData
import java.time.LocalDate

/**
 * Everything that can be on a widget, without a database: every state of a plan on its day 57,
 * in the figures of section 5 and in the widest that people have, 312.4 lb.
 */
internal class WidgetStates private constructor(
    private val unit: WeightUnit,
    private val start: Float,
    private val goal: Float,
    private val now: Float,
) {
    private val firstDay = TODAY.minusDays(DAY.toLong())

    private fun kg(shown: Float) = Units.asShown(Units.fromDisplay(shown, unit), unit)

    private fun plan(from: Float = start, to: Float = goal, days: Long? = 152) = Plan(
        startDate = firstDay,
        startKg = kg(from),
        targetKg = kg(to),
        mode = if (days == null) PlanMode.NO_DEADLINE else PlanMode.BY_DATE,
        targetDate = days?.let(firstDay::plusDays),
        ratePerWeek = null,
    )

    /** A reading every morning [off] the straight line to [end] on [endDay], and [last] today. */
    private fun readings(
        plan: Plan,
        end: Float = plan.targetKg,
        endDay: Int = 152,
        off: Float = 0f,
        last: Float? = null,
    ) = (0..DAY).map { day ->
        val along = plan.startKg + (end - plan.startKg) * minOf(day, endDay) / endDay
        val noise = if (day == 0) 0f else 0.15f * (day % 3 - 1)
        val kg = if (day == DAY && last != null) last else along + noise + if (day == 0) 0f else off
        WeightEntry(firstDay.plusDays(day.toLong()), Units.asShown(kg, unit), EntrySource.MANUAL)
    }

    private fun data(plan: Plan?, entries: List<WeightEntry>, unlocked: Boolean = true) = WidgetData(
        unlocked = unlocked,
        unit = unit,
        dark = false,
        followsSystem = true,
        plan = plan,
        stats = plan?.let { PlanMath.stats(it, entries, TODAY) },
        entries = entries,
        today = TODAY,
    )

    val running = plan().let { data(it, readings(it, last = kg(now))) }

    /** 0.7 kg on the wrong side of its line this morning, after a week that was good. */
    val behind = plan().let { data(it, readings(it, off = 0.4f, last = PlanMath.planKgAt(it, DAY) + 0.7f)) }

    /** Three days left and more to lose in them than a body can. */
    val outOfReach = plan(days = DAY + 3L).let {
        data(it, readings(it, endDay = DAY + 3, off = 0.3f, last = PlanMath.planKgAt(it, DAY) + 0.55f))
    }

    val stopped = plan().let { data(it, readings(it, end = kg(now))) }
    val missed = plan(days = 50).let { data(it, readings(it, endDay = 50, off = 0.4f)) }

    /** The goal was met nine days ago, and today's weight is a little over it again. */
    val reached = plan().let { data(it, readings(it, endDay = 48, last = it.targetKg + 0.4f)) }

    val undated = plan(days = null).let { data(it, readings(it, last = kg(now))) }

    /** Losing so slowly that the goal is years off. */
    val slow = plan(days = null).let { data(it, readings(it, end = it.startKg - 0.8f, endDay = DAY)) }

    /** The morning it was made: a rate, and no line to be ahead of or behind. */
    val startedToday = Plan(TODAY, kg(now), kg(goal), PlanMode.BY_DATE, TODAY.plusDays(95), ratePerWeek = null)
        .let { data(it, listOf(WeightEntry(TODAY, it.startKg, EntrySource.MANUAL))) }

    val gain = plan(from = 2 * now - start, to = 2 * now - goal).let { data(it, readings(it, last = kg(now))) }
    val locked = running.copy(unlocked = false)
    val noPlan = data(null, running.entries)

    /** Before the first weigh-in, with a plan and without. */
    val noReading = data(plan(), emptyList())
    val empty = data(null, emptyList())

    val all: Map<String, WidgetData> = mapOf(
        "running" to running, "behind" to behind, "out-of-reach" to outOfReach, "stopped" to stopped, "missed" to missed,
        "reached" to reached, "undated" to undated, "slow" to slow, "gain" to gain, "locked" to locked,
        "started-today" to startedToday, "no-plan" to noPlan, "no-reading" to noReading, "empty" to empty,
    )

    companion object {
        val TODAY: LocalDate = LocalDate.of(2026, 8, 27)
        private const val DAY = 57

        val kilograms = WidgetStates(WeightUnit.KG, start = 82.4f, goal = 75.0f, now = 79.2f)
        val pounds = WidgetStates(WeightUnit.LB, start = 329.6f, goal = 289.7f, now = 312.4f)
    }
}
