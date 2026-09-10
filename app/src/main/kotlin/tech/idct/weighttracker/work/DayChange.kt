package tech.idct.weighttracker.work

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import tech.idct.weighttracker.widget.WidgetUpdater
import java.time.LocalDate
import java.time.ZoneId

/**
 * A new calendar day changes every derived number without a single row changing:
 * the plan asks for a lower weight today than yesterday, so the same last entry
 * can be ahead one evening and behind the next morning. Section 8 lists the data
 * triggers that refresh the widgets; none of them fire at midnight, so a widget
 * placed by someone who has not opened the app for a few days went on showing
 * "0.4 kg ahead" in green against a plan line that had long since moved past them.
 *
 * The alarm is inexact and does not wake the device: a widget nobody is looking at
 * can wait until the phone is next awake. Each firing arms the next midnight; the
 * chain is (re)started on every process start and after a boot or a clock change.
 */
object DayChange {

    private const val TAG = "DayChange"
    private const val ACTION = "tech.idct.weighttracker.DAY_CHANGED"

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, DayChangeReceiver::class.java).setAction(ACTION),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** Arm, or re-arm, the refresh for a minute past the next local midnight. */
    fun arm(context: Context) {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val zone = ZoneId.systemDefault()
        val next = LocalDate.now().plusDays(1).atStartOfDay(zone).plusMinutes(1).toInstant().toEpochMilli()
        runCatching { alarms.set(AlarmManager.RTC, next, pending(context)) }
            .onFailure { Log.w(TAG, "Could not arm the day-change refresh", it) }
    }

    private val handler = CoroutineExceptionHandler { _, error ->
        Log.w(TAG, "Day-change refresh failed", error)
    }
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + handler)

    /**
     * The day, as somewhere a widget can listen to it.
     *
     * Asking WidgetUpdater to redraw is not enough on its own. Glance recomposes a
     * running session rather than calling provideGlance again, and the widget's
     * data is a combine over four Room flows — none of which emits merely because
     * it is tomorrow. So a redraw at 00:01 recomposed the same snapshot, complete
     * with yesterday's date, and the widget went on showing yesterday's verdict
     * for as long as the process and the session happened to live. Only a phone
     * whose app process had died overnight — the common case, which is why this
     * survived — came back with the right day.
     *
     * A StateFlow conflates equal values, so this emits once when the day really
     * turns and never on a refresh that changes nothing.
     */
    private val _today = MutableStateFlow(LocalDate.now())
    val today: StateFlow<LocalDate> = _today.asStateFlow()

    /**
     * Say what day it is, and nothing else.
     *
     * The whole of [refresh] minus the redraw, for callers that only need the app's
     * idea of the date brought up to now: the view model on every resume, and its
     * own midnight tick. A StateFlow conflates equal values, so calling this on a
     * day that has not changed costs nothing and wakes nobody.
     */
    fun markToday() {
        _today.value = LocalDate.now()
    }

    /** Everything that shows "today" outside the app: the widgets and a posted reminder. */
    suspend fun refresh(context: Context) {
        // First, and here rather than in the worker below: this is the source
        // WidgetData.flow listens to, so setting it is what makes the repaint a
        // repaint of the new day whenever it runs. The painting itself is asked for
        // rather than done, because the caller is usually an alarm's broadcast.
        _today.value = LocalDate.now()
        WidgetUpdater.requestRefresh(context)
        Reminder.refreshIfShowing(context)
        Log.i(TAG, "Widgets and reminder refreshed for ${LocalDate.now()}")
    }
}

class DayChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending: PendingResult? = goAsync()
        DayChange.scope.launch {
            try {
                DayChange.refresh(app)
            } finally {
                DayChange.arm(app)
                pending?.finish()
            }
        }
    }
}
