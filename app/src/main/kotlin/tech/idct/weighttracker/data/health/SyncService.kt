package tech.idct.weighttracker.data.health

import android.content.Context
import android.util.Log
import tech.idct.weighttracker.data.repo.WeightRepository
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.widget.WidgetUpdater
import tech.idct.weighttracker.work.BackupWorker
import java.time.LocalDate

/**
 * Section 4: autosync runs on every app open, silently. Background sync, when
 * granted, runs every half hour and updates widgets and the reminder body.
 */
class SyncService(
    private val context: Context,
    private val repo: WeightRepository,
    private val health: HealthConnectManager,
) {

    data class Result(val ran: Boolean, val imported: Int, val reason: String? = null)

    /**
     * Section 4: the optional write-back of a manual entry, on whenever the write
     * grant exists. Every way of logging — the sheet, a correction from History and the
     * notification's inline field — comes through here, so they cannot diverge again. Fails quietly: the
     * local database is the source of truth and already holds the entry.
     */
    suspend fun writeBack(date: LocalDate, kg: Float): Boolean = runCatching {
        val settings = repo.settings()
        if (!settings.healthConnectEnabled) return@runCatching false
        health.writeWeight(date, Units.asShown(kg, settings.unit))
    }.getOrElse { error ->
        Log.w("SyncService", "Health Connect write-back failed", error)
        false
    }

    /**
     * [repaint] is what puts new weights on the launcher. A caller on a broadcast's clock
     * passes [WidgetUpdater.requestRefresh].
     */
    suspend fun syncNow(repaint: suspend (Context) -> Unit = WidgetUpdater::updateAll): Result {
        val settings = repo.settings()
        if (!settings.healthConnectEnabled) return Result(false, 0, "Health Connect is off")
        if (!health.isAvailable) return Result(false, 0, "Health Connect is unavailable")

        // Every sync re-reads a whole year, and further back still if the plan is
        // older than that: a diet runs for months, records arrive late, and edits
        // made in other apps can touch any day of it. A fortnight used to be the
        // window after the first sync, which silently dropped anything older — and
        // the first sync with a plan never looked before the plan at all, so the
        // history a scale already held was left behind. Reading is cheap: a year
        // of weigh-ins is a few hundred rows, paged.
        //
        // What comes back is less than a year on a new connection. Health Connect gives
        // an app nothing other apps wrote more than 30 days before its first grant,
        // unless it holds READ_HEALTH_DATA_HISTORY, which this one does not ask for.
        val plan = repo.plan()
        val from = listOfNotNull(
            LocalDate.now().minusYears(1),
            plan?.startDate?.minusDays(1),
        ).min()

        // Asked for in here because the Health Connect app on Android 13 and older can fail
        // to answer, while Play updates it for one. Outside, that closed this app as it opened.
        return runCatching {
            if (!health.hasReadPermission()) {
                return@runCatching Result(false, 0, "Read permission not granted")
            }
            val incoming = health.readWeights(from, LocalDate.now())
            // Everything may have been deleted while that was being read.
            if (!repo.settings().healthConnectEnabled) {
                return@runCatching Result(false, 0, "Health Connect is off")
            }
            store(incoming, repaint)
        }.getOrElse { error ->
            Log.w("SyncService", "Health Connect sync failed", error)
            Result(false, 0, error.message ?: "Sync failed")
        }
    }

    /** What was read goes into the history, and from there to the widgets and the backup. */
    internal suspend fun store(
        incoming: List<WeightEntry>,
        repaint: suspend (Context) -> Unit = WidgetUpdater::updateAll,
    ): Result {
        val merged = repo.mergeHealthConnectEntries(incoming)
        repo.updateSettings { it.copy(lastSyncAt = System.currentTimeMillis()) }
        repaint(context)
        // Most syncs run with the app closed, and then nobody else notices a new weight.
        if (BackupWorker.due(merged.changed, repo.settings())) BackupWorker.enqueue(context)
        return Result(true, merged.newDays)
    }
}
