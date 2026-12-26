package tech.idct.weighttracker.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.SystemClock
import android.util.Log
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.work.WidgetRefreshWorker

/**
 * Section 8 update triggers: manual save, completed sync (foreground or
 * background), plan change, unit change, theme change, and the daily background
 * job. Everything funnels through here so no trigger is forgotten.
 *
 * Two ways through, and which one a caller wants is a question about whose clock it is
 * on rather than about the widgets. [updateAll] starts the repaint now;
 * [requestRefresh] hands the job to a worker and is for anything on a broadcast's clock
 * or on a cold start's critical path.
 */
object WidgetUpdater {

    private const val TAG = "WidgetUpdater"

    /** Long enough that it is worth a line in the log; well under an ANR's ten seconds. */
    private const val SLOW_REFRESH_MS = 1_500L

    /** How long an unchanged picture may be taken on trust. See [canSkip]. */
    private const val SKIP_WINDOW_MS = 10_000L

    /**
     * Start a repaint of every placed widget.
     *
     * It does not wait for the pictures: Glance composes in a session of its own, on the
     * main thread, and painting is part of composing. What runs here is loading the data
     * and starting six sessions, which is still too much for a broadcast's clock or for
     * the path a cold start has to finish: those go through [requestRefresh].
     *
     * Timed, at a threshold rather than always, because the fault this guards against
     * does not reproduce on a machine that is not struggling: when a run does go slow
     * the log says by how much, which is the evidence the next reader needs.
     */
    suspend fun updateAll(context: Context) = withContext(Dispatchers.Default) {
        val startedAt = SystemClock.elapsedRealtime()
        val fingerprint = runCatching { WidgetData.load(context).fingerprint() }.getOrNull()
        if (fingerprint != null && canSkip(fingerprint, startedAt)) {
            Log.d(TAG, "Widget refresh skipped: same data, same day, ${SKIP_WINDOW_MS} ms window")
            return@withContext
        }
        WidgetKind.entries.forEach { kind ->
            runCatching { kind.widget(null).updateAll(context) }
                .onFailure { Log.w(TAG, "Widget refresh failed", it) }
        }
        if (fingerprint != null) {
            lastPainted = fingerprint
            lastPaintedAt = SystemClock.elapsedRealtime()
        }
        val took = SystemClock.elapsedRealtime() - startedAt
        // Always at debug level, so the cost can be read off any run; a warning only
        // when it is long enough to be the fault this was moved off the broadcast
        // path to avoid.
        Log.d(TAG, "Widget refresh took $took ms")
        if (took >= SLOW_REFRESH_MS) Log.w(TAG, "Widget refresh took $took ms")
    }

    /** Whether a launcher holds one of the widgets, of any kind. */
    fun anyPlaced(context: Context): Boolean {
        val manager = AppWidgetManager.getInstance(context) ?: return false
        return WidgetKind.entries.any { manager.getAppWidgetIds(ComponentName(context, it.receiver)).isNotEmpty() }
    }

    /**
     * Ask for a repaint without waiting for one.
     *
     * For anything on a broadcast's clock or on the path a cold start has to finish:
     * see [tech.idct.weighttracker.work.WidgetRefreshWorker], which explains why
     * those two must never paint inline.
     */
    fun requestRefresh(context: Context) {
        runCatching { WidgetRefreshWorker.enqueue(context) }
            .onFailure {
                Log.w(TAG, "Could not enqueue a widget refresh", it)
            }
    }

    /**
     * The phone went dark or its text size changed. Neither asks anything of the app, so
     * the widgets have to be told. Android says it at once only to an app that is in use:
     * one that is closed in the background hears it when it is next woken, and until then
     * [WidgetLook] is what turns a widget dark.
     */
    fun onPhoneChanged(context: Context, config: Configuration) {
        val look = PhoneLook.of(config)
        if (PhoneLook.now.value == look) return
        PhoneLook.now.value = look
        requestRefresh(context)
    }

    /**
     * The same data, the same day, moments ago: whatever this would paint is what is
     * already on the launcher.
     *
     * §8's triggers overlap — a save syncs, a sync backs up, each of them asks for a
     * repaint — and one run of the E2E's widget scenarios showed six full repaints
     * inside twelve seconds, five of them drawing pixel-for-pixel what was already
     * there. Skipping those is most of the cost on the paths that cannot afford it.
     *
     * The window is what makes it safe rather than clever. This state is in memory
     * only, so a fresh process always paints; and even within one process a match
     * older than [SKIP_WINDOW_MS] is repainted anyway, so the very worst a wrong
     * fingerprint could cost is a few seconds of staleness rather than the open-ended
     * kind this app has been bitten by before (CLAUDE.md, "Redrawing a widget does
     * not move it on to a new day"). The day is in the fingerprint for that reason.
     */
    private fun canSkip(fingerprint: String, now: Long): Boolean =
        fingerprint == lastPainted && now - lastPaintedAt < SKIP_WINDOW_MS

    @Volatile
    private var lastPainted: String? = null

    @Volatile
    private var lastPaintedAt: Long = 0L

    /** Whether the launcher takes widgets from an app, for tests: every emulator's does. */
    internal var pinsForTests: Boolean? = null

    /**
     * Section 8: the second of the two documented routes to adding a widget — tapping
     * one inside the app and adding it from there via requestPinAppWidget.
     */
    fun requestPin(context: Context, kind: WidgetKind): Boolean {
        val manager = context.getSystemService(AppWidgetManager::class.java) ?: return false
        if (!(pinsForTests ?: manager.isRequestPinAppWidgetSupported)) return false
        val provider = ComponentName(context, kind.receiver)
        // Handing control back lands on the gallery the pin started from, which is
        // also where the next size is added. The home screen itself is one press away
        // and shows the real widget, so the app no longer draws a picture of one.
        val callback = PendingIntent.getActivity(
            context,
            kind.ordinal,
            Intent(context, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_ROUTE, MainActivity.ROUTE_WIDGETS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return runCatching { manager.requestPinAppWidget(provider, null, callback) }.getOrDefault(false)
    }
}
