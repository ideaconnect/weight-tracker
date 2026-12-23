package tech.idct.weighttracker.domain

import java.time.LocalDate

/** Section 4's rules for what a sync may write, apart from the database that holds it. */
object SyncMerge {

    /**
     * What to store of [incoming], Health Connect's one reading per day: the earliest
     * (rule 3). A day entered by hand is never touched (rule 2) and a [deleted] one never
     * comes back (rule 5).
     *
     * A day that was synced before takes whatever is read for it now. The reading is picked
     * from all of the day's records every time, so the answer is the same however late and
     * in whatever order they arrived, and a record corrected at its source is corrected here.
     */
    fun toStore(
        incoming: List<WeightEntry>,
        stored: Map<LocalDate, WeightEntry>,
        deleted: Set<LocalDate>,
        unit: WeightUnit,
    ): List<WeightEntry> = incoming
        .filter { it.date !in deleted && stored[it.date]?.source != EntrySource.MANUAL }
        .map { it.copy(kg = Units.asShown(it.kg, unit)) }
        .filter { it != stored[it.date] }
}
