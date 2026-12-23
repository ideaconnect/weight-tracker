package tech.idct.weighttracker.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import tech.idct.weighttracker.widget.WidgetUpdater

/**
 * Painting the widgets, off whatever woke the app up.
 *
 * §8 lists six triggers and they arrive by every route the platform has: a tap in
 * the app, a completed sync, an alarm at a minute past midnight, a reminder's inline
 * reply, and a cold start whose only reason for existing is one of those. Three of
 * those are a broadcast or a process start, and a broadcast has a clock.
 *
 * What has to happen inside it is not small. Six Glance compositions, each painting
 * a chart or a ring into a bitmap at the cell's real pixel size, measured at about
 * 1.3 seconds the first time in a process and 30-150 ms once the sessions are warm.
 * On 2026-09-07, with the host machine starving the emulator, placing two widgets
 * made the system kill the app outright: "ANR in tech.idct.weighttracker.debug,
 * Reason: Process ProcessRecord failed to complete startup". A slow phone with a
 * full page of widgets is the same shape, and it is not a shape the app can measure
 * its way out of — the only safe answer is not to be on that clock at all.
 *
 * So the receivers and the cold-start path record that a repaint is wanted and this
 * runs it.
 *
 * Unique, and [ExistingWorkPolicy.APPEND_OR_REPLACE] rather than `KEEP`. `KEEP` was
 * the obvious choice and it is wrong, for a reason that only shows up about one run
 * in three: it drops a request when one is *running*, not only when one is queued,
 * and a paint already in flight has already read its data. Move the clock forward
 * while a repaint is running and the new day's request is the one that gets dropped,
 * so the launcher keeps yesterday's colour until the next hourly beat — which is
 * exactly what `temporal-widgets` caught, both widgets still green forty seconds
 * after the day turned. Appending costs a second pass instead, and a second pass
 * over unchanged data is nearly free: [WidgetUpdater.updateAll] skips it.
 *
 * It does not replace the direct call. Anything already holding a background thread
 * with time to spend — a worker, the view model, the debug fixture loader — still
 * calls [WidgetUpdater.updateAll], because the app's own paths need the paint to
 * have happened before they say so ("widgets updated" is in the toast).
 *
 * It also does not touch the midnight rule. [DayChange.today] is set by
 * [DayChange.refresh] before this is ever enqueued, and it is a source of
 * `WidgetData.flow`, so the paint this worker runs is a paint of the new day
 * whenever it gets to run.
 */
class WidgetRefreshWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        WidgetUpdater.updateAll(applicationContext)
        return Result.success()
    }

    companion object {
        private const val NAME = "widget-refresh"

        fun enqueue(context: Context) {
            val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
