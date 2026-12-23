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
     *
     * The same record read after a change of unit is left as it was stored. Rounded again in
     * the other unit it moves by up to 0.05 kg, which is enough to take back a goal reached.
     */
    fun toStore(
        incoming: List<WeightEntry>,
        stored: Map<LocalDate, WeightEntry>,
        deleted: Set<LocalDate>,
        unit: WeightUnit,
    ): List<WeightEntry> = incoming
        .filter { it.date !in deleted && stored[it.date]?.source != EntrySource.MANUAL }
        .filter { read -> WeightUnit.entries.none { read.roundedIn(it) == stored[read.date] } }
        .map { it.roundedIn(unit) }

    private fun WeightEntry.roundedIn(unit: WeightUnit) = copy(kg = Units.asShown(kg, unit))
}
