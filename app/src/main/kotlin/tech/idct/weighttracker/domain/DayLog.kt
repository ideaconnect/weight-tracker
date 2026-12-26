package tech.idct.weighttracker.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/**
 * What the history has to say about a weight that is about to be logged for [day]. An entry dated
 * after [today] is not asked: the phone's clock was ahead once.
 */
class DayLog(entries: List<WeightEntry>, val day: LocalDate, val today: LocalDate) {

    private val known = entries.filter { it.date <= today }

    val isToday: Boolean get() = day == today

    /** What the day has already. Saving replaces it. */
    val entry: WeightEntry? = known.lastOrNull { it.date == day }

    /** The weight to show before one is typed: the day's own, else the last before it, else the next. */
    val example: WeightEntry? =
        entry ?: known.lastOrNull { it.date < day } ?: known.firstOrNull { it.date > day }

    /**
     * The entry to hold [kg] against where it looks like a slip of the finger: more than [SLIP_KG]
     * from every weight within [SLIP_DAYS] of the day. Null where it is near one of them, or
     * where there is none.
     */
    fun farFrom(kg: Float): WeightEntry? {
        fun distance(entry: WeightEntry) = abs(ChronoUnit.DAYS.between(entry.date, day))
        val around = known.filter { distance(it) <= SLIP_DAYS }
        return if (around.any { abs(it.kg - kg) <= SLIP_KG }) null else around.minByOrNull(::distance)
    }

    companion object {
        /** More than a body gains or loses in two weeks, and less than most wrong digits make. */
        const val SLIP_KG = 5f
        const val SLIP_DAYS = 14L
    }
}
