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
     * After a change of unit every synced day is rounded again, in the new one: connected in
     * the welcome, before anybody can choose pounds, half of them would otherwise stay 0.1 lb
     * away from what the scale said. A day that reached the goal of [plan] keeps its weight if
     * the new rounding would take that back.
     */
    fun toStore(
        incoming: List<WeightEntry>,
        stored: Map<LocalDate, WeightEntry>,
        deleted: Set<LocalDate>,
        unit: WeightUnit,
        plan: Plan?,
    ): List<WeightEntry> = incoming
        .filter { it.date !in deleted && stored[it.date]?.source != EntrySource.MANUAL }
        .filterNot { read -> plan != null && reachedAsStored(read, stored[read.date], unit, plan) }
        .map { it.roundedIn(unit) }
        .filter { it != stored[it.date] }

    /** Whether [stored] is this same [read]ing in the other unit, and only so at the goal. */
    private fun reachedAsStored(read: WeightEntry, stored: WeightEntry?, unit: WeightUnit, plan: Plan) =
        stored != null && WeightUnit.entries.any { read.roundedIn(it) == stored } &&
            PlanMath.reaches(stored, plan) && !PlanMath.reaches(read.roundedIn(unit), plan)

    private fun WeightEntry.roundedIn(unit: WeightUnit) = copy(kg = Units.asShown(kg, unit))
}
