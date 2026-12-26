package tech.idct.weighttracker.domain

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

data class HistoryRow(
    val entry: WeightEntry,
    /** Against the entry before it, see [Units.changeShown]. Null for the first one there is. */
    val changeKg: Float?,
)

/** A week from [monday] to Sunday, its newest day first. */
data class HistoryWeek(val monday: LocalDate, val averageKg: Float, val rows: List<HistoryRow>)

/** Section 7 History: the weeks that hold an entry, newest first. [entries] are in the order of their days. */
fun historyByWeek(entries: List<WeightEntry>, unit: WeightUnit): List<HistoryWeek> =
    entries
        .mapIndexed { i, entry ->
            HistoryRow(entry, entries.getOrNull(i - 1)?.let { Units.changeShown(it.kg, entry.kg, unit) })
        }
        .groupBy { it.entry.date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)) }
        .map { (monday, rows) ->
            HistoryWeek(monday, rows.map { it.entry.kg }.average().toFloat(), rows.asReversed())
        }
        .asReversed()
