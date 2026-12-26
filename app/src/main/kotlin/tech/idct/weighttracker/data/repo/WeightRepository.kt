package tech.idct.weighttracker.data.repo

import android.content.Context
import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import tech.idct.weighttracker.data.db.AppDatabase
import tech.idct.weighttracker.data.db.EntitlementRow
import tech.idct.weighttracker.data.db.EntryRow
import tech.idct.weighttracker.data.db.PlanRow
import tech.idct.weighttracker.data.db.SettingsRow
import tech.idct.weighttracker.data.db.TombstoneRow
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.SyncMerge
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.Unlock
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate
import java.time.LocalTime

/** The weights, the plan and the settings as they stood together at one moment. */
data class Stored(val entries: List<WeightEntry>, val plan: Plan?, val settings: AppSettings)

/**
 * The only door to stored data. The source of truth is always local (§2), so
 * nothing here waits on a network.
 */
class WeightRepository(private val db: AppDatabase) {

    /**
     * Everything the screens draw from, read in one transaction for every change. Watched
     * one by one the tables answer one after another, and in between the weight that met a
     * goal can still be there while the note that its trophy was shown is already gone:
     * the trophy would flash up over the sheet that has just corrected that weight.
     */
    fun observeStored(): Flow<Stored> =
        db.invalidationTracker.createFlow("entry", "plan", "settings")
            .map { db.withTransaction { Stored(entries(), plan(), settings()) } }
            .distinctUntilChanged()

    // ---- entries -----------------------------------------------------------

    fun observeEntries(): Flow<List<WeightEntry>> =
        db.entries().observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun entries(): List<WeightEntry> = db.entries().all().map { it.toDomain() }

    suspend fun entry(date: LocalDate): WeightEntry? = db.entries().byDate(date.toEpochDay())?.toDomain()

    /**
     * §13: one entry per day — logging twice on the same day replaces the value.
     * Saving by hand also lifts any tombstone, since the user has clearly changed
     * their mind about that day.
     */
    suspend fun saveManualEntry(date: LocalDate, kg: Float) = db.withTransaction {
        val rounded = Units.asShown(kg, settings().unit)
        db.tombstones().clear(date.toEpochDay())
        db.entries().upsert(
            EntryRow(
                date = date.toEpochDay(),
                kg = rounded,
                source = EntrySource.MANUAL,
                hcRecordId = null,
                recordedAt = System.currentTimeMillis(),
            )
        )
        repinPlanStartIfToday(date, rounded)
        forgetEndingsUndone()
    }

    /**
     * After every change to the weights, and in its transaction. Weights dated after today
     * count here: the clock of a phone that has just started can be behind them, and the
     * ending they made has still been shown.
     */
    private suspend fun forgetEndingsUndone() {
        val plan = plan() ?: return
        val entries = entries()
        val day = listOfNotNull(LocalDate.now(), entries.lastOrNull()?.date).max()
        val before = settings()
        val after = before.withoutEndingsUndone(PlanMath.stats(plan, entries, day))
        if (after != before) db.settings().put(after.toRow())
    }

    /**
     * §3 pins the plan's start "when the plan is created". The pin settles at the end
     * of that day: a weight logged on the start date IS the starting weight, so the
     * plan line follows it. From the next day on the start is frozen, and the schedule
     * is measured against it. A Health Connect record for that day counts the same
     * way, as long as it is the record that ends up stored (see the merge rules).
     *
     * The start stays put where the plan could not have been started from that weight:
     * see [PlanMath.startedFrom].
     */
    private suspend fun repinPlanStartIfToday(date: LocalDate, kg: Float) {
        val today = LocalDate.now()
        if (date != today) return
        val plan = db.plans().get() ?: return
        if (plan.startDate != today.toEpochDay()) return
        if (plan.startKg == kg) return
        PlanMath.startedFrom(plan.toDomain(), kg)?.let { db.plans().put(it.toRow()) }
    }

    /**
     * §4 rule 4: editing a synced entry converts it to MANUAL, so later syncs stop
     * touching it.
     */
    suspend fun updateEntry(date: LocalDate, kg: Float) = saveManualEntry(date, kg)

    /**
     * §4 rule 5: deleting removes the entry locally and it must not be re-imported,
     * so the date keeps a tombstone.
     */
    suspend fun deleteEntry(date: LocalDate) = db.withTransaction {
        db.entries().deleteByDate(date.toEpochDay())
        db.tombstones().put(TombstoneRow(date.toEpochDay()))
        forgetEndingsUndone()
    }

    /**
     * Stores what [SyncMerge] takes from [incoming], which holds at most one reading per
     * day, and says what that changed. A day is updated where its figure is another one: the
     * same weight from a record with a new id, or rounded again after a change of unit, is
     * stored and is no news.
     *
     * In one transaction with the read it is judged on: a weight typed while a sync was
     * running used to be written over by the reading it had just replaced.
     */
    suspend fun mergeHealthConnectEntries(incoming: List<WeightEntry>): Merged = db.withTransaction {
        val stored = entries().associateBy { it.date }
        val unit = settings().unit
        val toStore = SyncMerge.toStore(
            incoming = incoming,
            stored = stored,
            deleted = db.tombstones().allDates().map(LocalDate::ofEpochDay).toSet(),
            unit = unit,
            plan = plan(),
        )
        db.entries().upsertAll(toStore.map { it.toRow() })
        toStore.lastOrNull()?.let { repinPlanStartIfToday(it.date, it.kg) }
        forgetEndingsUndone()
        Merged(
            added = toStore.count { it.date !in stored },
            updated = toStore.count { new ->
                stored[new.date]?.let { Units.asShown(it.kg, unit) != Units.asShown(new.kg, unit) } == true
            },
            changed = toStore.isNotEmpty(),
        )
    }

    /** Days that had no weight before, and days that show another one now. */
    data class Merged(
        val added: Int,
        val updated: Int,
        /** Whether anything was stored at all, which is what a backup asks. */
        val changed: Boolean = added + updated > 0,
    )

    // ---- plan --------------------------------------------------------------

    fun observePlan(): Flow<Plan?> = db.plans().observe().map { it?.toDomain() }

    suspend fun plan(): Plan? = db.plans().get()?.toDomain()

    suspend fun savePlan(plan: Plan) = db.plans().put(plan.toRow())

    /**
     * Puts [plan] in place of the one there was and saves the weight it starts from as that
     * day's. In one transaction: in between, that weight would be read against the old plan,
     * and could meet its goal.
     */
    suspend fun startPlan(plan: Plan) = db.withTransaction {
        savePlan(plan)
        saveManualEntry(plan.startDate, plan.startKg)
    }

    // ---- settings ----------------------------------------------------------

    /** What a phone without settings starts with, before and after "Delete all data" alike. */
    private fun firstSettings() = SettingsRow(unit = FirstUnit.ofPhone())

    fun observeSettings(): Flow<AppSettings> =
        db.settings().observe().map { (it ?: firstSettings()).toDomain() }

    suspend fun settings(): AppSettings = (db.settings().get() ?: firstSettings()).toDomain()

    /**
     * Read-modify-write in one transaction. Two writers used to interleave — the
     * sync's lastSyncAt landing a moment after the reminder switch was flipped
     * wrote the old switch back over the new one.
     */
    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        db.withTransaction {
            db.settings().put(transform(settings()).toRow())
        }
    }

    // ---- entitlement -------------------------------------------------------

    /** §3: a cached true stays true offline. Nothing here asks the network. */
    fun observeUnlock(): Flow<Unlock> =
        db.entitlement().observe().map { it.toDomain() }.distinctUntilChanged()

    fun observeUnlocked(): Flow<Boolean> =
        observeUnlock().map { it.unlocked }.distinctUntilChanged()

    suspend fun isUnlocked(): Boolean = db.entitlement().get().toDomain().unlocked

    /**
     * What Google Play has just said about the purchase, true where it holds it. Answers
     * whether that changed what the reader can use. The rule is [Unlock.afterPlay].
     */
    suspend fun noteFromPlay(owned: Boolean, now: Long = System.currentTimeMillis()): Boolean =
        db.withTransaction {
            val before = db.entitlement().get().toDomain()
            val after = before.afterPlay(owned, now)
            if (after != before) db.entitlement().put(after.toRow())
            after.unlocked != before.unlocked
        }

    /** The unlock without Play, for the debug build and the tests. */
    suspend fun setUnlocked(unlocked: Boolean) {
        val now = System.currentTimeMillis()
        db.entitlement().put(Unlock(unlocked, verifiedAt = now.takeIf { unlocked }).toRow())
    }

    // ---- backup ------------------------------------------------------------

    suspend fun tombstoneDates(): List<Long> = db.tombstones().allDates()

    /**
     * Restore replaces entries, tombstones and the plan wholesale — never merges.
     * Settings stay, because they describe this device rather than the data, with two
     * exceptions: [celebratedPlanKey] belongs to the plan, and the weights were entered and
     * rounded in [unit]. Null, in a copy from before it was kept, leaves the unit alone.
     *
     * All of it in one transaction: as separate commits, an interruption between
     * the deletes and the inserts left the phone holding less than either side
     * started with.
     */
    suspend fun replaceAllFromBackup(
        entries: List<WeightEntry>,
        tombstoneEpochDays: List<Long>,
        plan: Plan?,
        celebratedPlanKey: String?,
        unit: WeightUnit? = null,
    ) {
        db.withTransaction {
            db.entries().deleteAll()
            db.tombstones().deleteAll()
            db.plans().deleteAll()
            if (entries.isNotEmpty()) db.entries().upsertAll(entries.map { it.toRow() })
            tombstoneEpochDays.forEach { db.tombstones().put(TombstoneRow(it)) }
            plan?.let { db.plans().put(it.toRow()) }
            val settings = db.settings().get() ?: firstSettings()
            // The restored plan's ending has not been seen on this phone, whichever
            // way it ended; only the celebration travels, so the trophy cannot replay.
            db.settings().put(
                settings.copy(
                    celebratedPlanKey = celebratedPlanKey,
                    missedPlanKey = null,
                    unit = unit ?: settings.unit,
                )
            )
        }
    }

    // ---- destructive -------------------------------------------------------

    /**
     * §13: clears entries, plan and settings — but not the purchase entitlement.
     *
     * Whether onboarding has been seen is not really a setting; wiping it dropped the
     * user back into the first-run flow on the next launch, as if the app had been
     * reinstalled.
     */
    suspend fun deleteAllData() = db.withTransaction {
        val seenOnboarding = db.settings().get()?.onboardingComplete == true
        db.entries().deleteAll()
        db.plans().deleteAll()
        db.settings().deleteAll()
        db.tombstones().deleteAll()
        if (seenOnboarding) db.settings().put(firstSettings().copy(onboardingComplete = true))
    }

    companion object {
        @Volatile private var instance: WeightRepository? = null

        fun get(context: Context): WeightRepository = instance ?: synchronized(this) {
            instance ?: WeightRepository(AppDatabase.get(context)).also { instance = it }
        }
    }
}

// ---- mapping ---------------------------------------------------------------

private fun EntitlementRow?.toDomain() =
    if (this == null) Unlock() else Unlock(widgetsUnlocked, verifiedAt, missingSince)

private fun Unlock.toRow() = EntitlementRow(
    widgetsUnlocked = unlocked,
    verifiedAt = verifiedAt,
    missingSince = missingSince,
)

private fun EntryRow.toDomain() = WeightEntry(
    date = LocalDate.ofEpochDay(date),
    kg = kg,
    source = source,
    hcRecordId = hcRecordId,
    recordedAt = recordedAt,
)

private fun WeightEntry.toRow() = EntryRow(
    date = date.toEpochDay(),
    kg = kg,
    source = source,
    hcRecordId = hcRecordId,
    recordedAt = recordedAt,
)

private fun PlanRow.toDomain() = Plan(
    startDate = LocalDate.ofEpochDay(startDate),
    startKg = startKg,
    targetKg = targetKg,
    mode = mode,
    targetDate = targetDate?.let { LocalDate.ofEpochDay(it) },
    ratePerWeek = ratePerWeek,
)

private fun Plan.toRow() = PlanRow(
    startDate = startDate.toEpochDay(),
    startKg = startKg,
    targetKg = targetKg,
    mode = mode,
    targetDate = targetDate?.toEpochDay(),
    ratePerWeek = ratePerWeek,
)

private fun SettingsRow.toDomain() = AppSettings(
    unit = unit,
    theme = theme,
    healthConnectEnabled = healthConnectEnabled,
    backgroundSyncEnabled = backgroundSyncEnabled,
    lastSyncAt = lastSyncAt,
    reminderEnabled = reminderEnabled,
    reminderTime = LocalTime.ofSecondOfDay(reminderMinuteOfDay * 60L),
    quickLogFromNotification = quickLogFromNotification,
    onboardingComplete = onboardingComplete,
    signedInEmail = signedInEmail,
    backupEnabled = backupEnabled,
    celebratedPlanKey = celebratedPlanKey,
    missedPlanKey = missedPlanKey,
)

private fun AppSettings.toRow() = SettingsRow(
    unit = unit,
    theme = theme,
    healthConnectEnabled = healthConnectEnabled,
    backgroundSyncEnabled = backgroundSyncEnabled,
    lastSyncAt = lastSyncAt,
    reminderEnabled = reminderEnabled,
    reminderMinuteOfDay = reminderTime.hour * 60 + reminderTime.minute,
    quickLogFromNotification = quickLogFromNotification,
    onboardingComplete = onboardingComplete,
    signedInEmail = signedInEmail,
    backupEnabled = backupEnabled,
    celebratedPlanKey = celebratedPlanKey,
    missedPlanKey = missedPlanKey,
)
