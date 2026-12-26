package tech.idct.weighttracker.work

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.R
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.data.health.SyncService
import tech.idct.weighttracker.data.repo.WeightRepository
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.widget.WidgetUpdater
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Section 9: one daily notification at a user-set time, off by default until
 * enabled. The body carries real numbers.
 *
 * The alarm is a chain: each firing arms the next day's, so the order inside the
 * receiver matters — tomorrow is armed first, and only then is today's posted.
 * Everything that arms an alarm is awaited before the broadcast is finished,
 * because a process that has finished its broadcast can be killed at any moment.
 */
object Reminder {

    private const val TAG = "Reminder"

    const val CHANNEL_ID = "daily_reminder"
    const val NOTIFICATION_ID = 4201
    const val KEY_WEIGHT_INPUT = "weight_input"

    /** On a confirmation: the day it confirms, as an epoch day. */
    private const val EXTRA_CONFIRMS = "confirms_day"

    const val ACTION_SHOW = "tech.idct.weighttracker.SHOW_REMINDER"
    const val ACTION_SHOW_SNOOZED = "tech.idct.weighttracker.SHOW_SNOOZED_REMINDER"
    const val ACTION_LOG = "tech.idct.weighttracker.LOG_FROM_NOTIFICATION"
    const val ACTION_SNOOZE = "tech.idct.weighttracker.SNOOZE_REMINDER"

    /**
     * The activity intent's own action. PendingIntent identity ignores extras, so
     * without it the "Open app" intent was the same PendingIntent as the 4×2 bar
     * widget's pin callback (both request code 1), and whichever was created last
     * decided where the other one went.
     */
    const val ACTION_OPEN = "tech.idct.weighttracker.OPEN_FROM_REMINDER"

    // Request codes. The daily alarm and the snooze MUST differ: AlarmManager
    // replaces an alarm whose PendingIntent matches, and they used to share one, so
    // any process start — a widget refresh, the sync job, opening the app — quietly
    // replaced a pending snooze with tomorrow's alarm.
    private const val RC_DAILY = 0
    private const val RC_OPEN_LOG = 1
    private const val RC_SNOOZE = 2
    private const val RC_LOG = 3
    private const val RC_SNOOZED_SHOW = 4
    private const val RC_OPEN_HOME = 5

    private const val SNOOZE_HOURS = 1L

    /** The Health Connect sync before posting is best effort; the receiver has ~10 s. */
    private const val SYNC_BUDGET_MS = 6_000L

    // One supervised scope for everything the reminder does off the main thread. An
    // exception in a bare CoroutineScope(Dispatchers.IO).launch used to reach the
    // thread's uncaught handler and kill the process — from the background, silently,
    // with tomorrow's alarm not yet armed.
    private val handler = CoroutineExceptionHandler { _, error ->
        Log.w(TAG, "Reminder work failed", error)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + handler)

    internal fun launch(block: suspend CoroutineScope.() -> Unit): Job = scope.launch(block = block)

    /** Notification channel: low importance, no sound by default. */
    fun ensureChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) manager.createNotificationChannel(channel())
    }

    /** What a new install gets. Afterwards it is the reader's: Android keeps what they changed. */
    internal fun channel() =
        NotificationChannel(CHANNEL_ID, "Daily reminder", NotificationManager.IMPORTANCE_LOW).apply {
            description = "A single daily nudge to weigh in."
            setSound(null, null)
            enableVibration(false)
        }

    // ---- what Android will let us do -----------------------------------------

    /**
     * Whether a posted reminder would actually reach the shade: the runtime
     * permission (Android 13+), the app-level switch, and the channel not muted.
     * Settings shows "On" only while this is true; before, the switch stayed on
     * for months after the user had blocked notifications, and every morning the
     * alarm woke the process to post nothing.
     */
    fun canDeliver(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        val compat = NotificationManagerCompat.from(context)
        if (!compat.areNotificationsEnabled()) return false
        val channel = compat.getNotificationChannel(CHANNEL_ID) ?: return true
        return channel.importance != NotificationManagerCompat.IMPORTANCE_NONE
    }

    /**
     * Android 12+ gates exact alarms behind "Alarms & reminders", which Android 14
     * denies by default. Without it the reminder still arrives, within the hour
     * after the chosen time rather than on the minute; the Reminder screen says so
     * and offers the settings page.
     */
    fun canScheduleExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return false
        return alarms.canScheduleExactAlarms()
    }

    /** What is in the shade right now: the reminder, or the confirmation that took its place. */
    private fun showing(context: Context): Notification? = runCatching {
        NotificationManagerCompat.from(context).activeNotifications
            .firstOrNull { it.id == NOTIFICATION_ID }?.notification
    }.getOrNull()

    fun isShowing(context: Context): Boolean = showing(context) != null

    fun dismiss(context: Context) {
        NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
    }

    /**
     * Today has a weight typed by hand, so there is nothing left to ask: not on the card in
     * the shade, and not when a snooze ends.
     */
    suspend fun answered(context: Context) {
        dismiss(context)
        alarmLock.withLock { dropSnooze(context) }
    }

    /** The day a confirmation is about, or null on a card that asks. */
    private fun Notification.confirms(): LocalDate? =
        if (extras.containsKey(EXTRA_CONFIRMS)) LocalDate.ofEpochDay(extras.getLong(EXTRA_CONFIRMS)) else null

    /**
     * Rebuild a reminder that is already showing, so a settings change — the unit,
     * the quick-log switch — or a background sync is reflected in the shade rather
     * than tomorrow.
     *
     * A confirmation is not a reminder, though it stands in its place. It says what was
     * logged and stays while that is so: rebuilt, it turned into a card asking to be
     * snoozed within the hour, and after midnight into a prompt for the new day.
     */
    suspend fun refreshIfShowing(context: Context) {
        val card = showing(context) ?: return
        val day = card.confirms() ?: return post(context)
        when {
            Format.loggedByHandToday(WeightRepository.get(context).entries(), day) -> Unit
            day == LocalDate.now() -> post(context)
            else -> dismiss(context)
        }
    }

    // ---- intents ---------------------------------------------------------------

    private fun broadcast(context: Context, requestCode: Int, action: String, mutable: Boolean = false) =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, ReminderReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or
                (if (mutable) PendingIntent.FLAG_MUTABLE else PendingIntent.FLAG_IMMUTABLE),
        )

    private fun dailyIntent(context: Context) = broadcast(context, RC_DAILY, ACTION_SHOW)

    private fun snoozedIntent(context: Context) = broadcast(context, RC_SNOOZED_SHOW, ACTION_SHOW_SNOOZED)

    /**
     * Opens the app at [route]. SINGLE_TOP together with the activity's singleTop
     * launch mode delivers the route to the running instance through onNewIntent;
     * without both, a tap while the app was in the background stacked a second
     * MainActivity — and a second view model, billing client and session — on top
     * of the first.
     */
    private fun openIntent(context: Context, requestCode: Int, route: String) = PendingIntent.getActivity(
        context,
        requestCode,
        Intent(context, MainActivity::class.java)
            .setAction(ACTION_OPEN)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
            )
            .putExtra(MainActivity.EXTRA_ROUTE, route),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    // ---- scheduling ------------------------------------------------------------

    /**
     * Arm, or cancel, the two alarms to match the settings — awaited. One caller at
     * a time: Application.onCreate and a receiver can both ask on the same cold
     * start, and an alarm and its mirror must be written as one step.
     */
    suspend fun rescheduleNow(context: Context) = alarmLock.withLock { rescheduleLocked(context) }

    private val alarmLock = Mutex()

    private suspend fun rescheduleLocked(context: Context) {
        val settings = runCatching { WeightRepository.get(context).settings() }
            .getOrElse { error ->
                Log.w(TAG, "Could not read settings; leaving the alarm as it is", error)
                return
            }
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return
        val daily = dailyIntent(context)
        if (!settings.reminderEnabled) {
            alarms.cancel(daily)
            alarms.cancel(snoozedIntent(context))
            // Cancelling the alarm left an already-posted notification in the shade,
            // still showing the numbers from before the switch was turned off — or
            // from before Delete-all-data wiped them.
            dismiss(context)
            ReminderPrefs.clear(context)
            return
        }
        val now = LocalDateTime.now()
        val trigger = ReminderSchedule.nextTrigger(
            now = now,
            time = settings.reminderTime,
            armedAt = ReminderPrefs.armedAt(context),
            deliveredAt = ReminderPrefs.deliveredAt(context),
        )
        arm(context, alarms, trigger, daily)
        ReminderPrefs.setArmedAt(context, trigger)

        val snoozed = ReminderSchedule.snoozeTrigger(now, ReminderPrefs.snoozedUntil(context))
        if (snoozed != null) arm(context, alarms, snoozed, snoozedIntent(context)) else dropSnooze(context)
    }

    /** The fire-and-forget form, for call sites that are not already suspended. */
    fun reschedule(context: Context) {
        scope.launch { rescheduleNow(context) }
    }

    private fun arm(context: Context, alarms: AlarmManager, at: LocalDateTime, pending: PendingIntent) {
        val triggerAt = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val exact = runCatching {
            if (!canScheduleExact(context)) return@runCatching false
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            true
        }.getOrDefault(false)
        if (!exact) {
            // Without the exact-alarm grant the alarm is inexact and allow-while-idle:
            // Android delivers it within the hour after the chosen time, and still
            // in Doze. (setWindow would be tighter but is not allow-while-idle, and a
            // phone that sat idle all night would hold it until the next maintenance
            // window — later, not earlier.)
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
        }
    }

    /**
     * An hour from now. The snooze has its own alarm, so the daily one is left exactly as it
     * was, and it is written down, because a restart of the phone takes every alarm with it.
     */
    suspend fun snooze(context: Context) = alarmLock.withLock {
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return@withLock
        val until = LocalDateTime.now().plusHours(SNOOZE_HOURS)
        ReminderPrefs.setSnoozedUntil(context, until)
        arm(context, alarms, until, snoozedIntent(context))
    }

    private fun dropSnooze(context: Context) {
        context.getSystemService(AlarmManager::class.java)?.cancel(snoozedIntent(context))
        ReminderPrefs.setSnoozedUntil(context, null)
    }

    /**
     * Called the moment the daily alarm reaches the receiver, before anything can fail.
     * Returns the day it was for, which is yesterday where Android held an evening's alarm
     * until after midnight.
     */
    internal fun markDelivered(context: Context): LocalDate? =
        ReminderSchedule.delivered(LocalDateTime.now(), ReminderPrefs.armedAt(context))
            ?.also { ReminderPrefs.setDeliveredAt(context, it) }
            ?.toLocalDate()

    /** The same for the snooze, which comes once. */
    internal fun markSnoozeDelivered(context: Context) = ReminderPrefs.setSnoozedUntil(context, null)

    // ---- content ---------------------------------------------------------------

    /** A 21:00 reminder is not a morning weigh-in. */
    fun title(at: LocalTime): String = when (at.hour) {
        in 0..11 -> "Morning weigh-in"
        in 12..17 -> "Afternoon weigh-in"
        else -> "Evening weigh-in"
    }

    /**
     * Section 4 rule 6: with background sync granted, the reminder shows this
     * morning's weight — so it asks Health Connect first, briefly and best effort.
     * Nothing here may delay or prevent the notification. The widgets are only asked to
     * repaint: this runs on the clock of the alarm's broadcast.
     */
    suspend fun syncBeforePosting(context: Context) {
        val repo = WeightRepository.get(context)
        val settings = repo.settings()
        if (!settings.wantsBackgroundSync) return
        withTimeoutOrNull(SYNC_BUDGET_MS) {
            runCatching {
                SyncService(context, repo, HealthConnectManager(context))
                    .syncNow(repaint = WidgetUpdater::requestRefresh)
            }
                .onFailure { Log.w(TAG, "Sync before the reminder failed", it) }
        }
    }

    /**
     * Post the reminder with today's numbers, unless today has its answer already, or the day
     * the reminder was [due] on. Only the user's own entry is one: a record that sync filled in is Health Connect's word, so the
     * card comes, says whose word it is, and has the field for the real number.
     *
     * [note] is prepended when an inline reply could not be saved, with the rejected text
     * kept visible as the reply history so the user sees what was refused rather than an
     * unchanged card.
     */
    suspend fun post(
        context: Context,
        note: String? = null,
        rejectedInput: String? = null,
        due: LocalDate? = null,
    ) {
        ensureChannel(context)
        if (!canDeliver(context)) {
            Log.w(TAG, "Notifications are blocked; reminder not posted")
            return
        }

        val repo = WeightRepository.get(context)
        val settings = repo.settings()
        if (!settings.reminderEnabled) {
            Log.w(TAG, "Reminder is off; nothing posted")
            return
        }
        val entries = repo.entries()
        val today = LocalDate.now()
        if (listOfNotNull(today, due).any { Format.loggedByHandToday(entries, it) }) {
            // A card still asking is out of date now. The confirmation of the answer is not.
            if (showing(context)?.confirms() == null) dismiss(context)
            return
        }
        val plan = repo.plan()
        val body = Format.reminderBody(entries, plan, settings.unit, today)
        val lastKnown = entries.lastOrNull { !it.date.isAfter(today) }?.kg

        val openLog = openIntent(context, RC_OPEN_LOG, MainActivity.ROUTE_LOG)
        val snoozePending = broadcast(context, RC_SNOOZE, ACTION_SNOOZE)

        // Titled by the scheduled time, as the preview is: a card rebuilt at 14:30 by
        // a unit change or the sync must not turn into an "Afternoon weigh-in".
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title(settings.reminderTime))
            // The channel is silent, so the shade shows the card collapsed, with one line.
            .setContentText(note ?: Format.reminderLine(entries, plan, settings.unit, today))
            .setStyle(NotificationCompat.BigTextStyle().bigText(listOfNotNull(note, body).joinToString(" ")))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openLog)
        if (rejectedInput != null) builder.setRemoteInputHistory(arrayOf(rejectedInput))

        // With quick logging on, an inline input — its hint the last known weight —
        // writes the entry without opening the app.
        if (settings.quickLogFromNotification) {
            val remoteInput = RemoteInput.Builder(KEY_WEIGHT_INPUT)
                .setLabel(
                    lastKnown?.let { Units.formatWithUnit(it, settings.unit) } ?: settings.unit.label
                )
                .build()
            val logPending = broadcast(context, RC_LOG, ACTION_LOG, mutable = true)
            builder.addAction(
                NotificationCompat.Action.Builder(R.drawable.ic_notification, "Log", logPending)
                    .addRemoteInput(remoteInput)
                    .setAllowGeneratedReplies(false)
                    .build()
            )
        }
        builder.addAction(R.drawable.ic_notification, "Open app", openLog)
        builder.addAction(R.drawable.ic_notification, "Snooze 1h", snoozePending)

        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }.onFailure { Log.w(TAG, "Could not post the daily reminder", it) }
    }

    /**
     * What an inline reply gets back. Posting under the same id is what stops the
     * shade's sending spinner; simply cancelling left it spinning on some builds,
     * and gave no sign the number had been saved. It clears on tap, and the next
     * reminder replaces it. (No platform timeout: before Android 15 a timeout set
     * on this id outlived the next post under it and took that one down too.)
     */
    fun postLogged(context: Context, kg: Float, unit: WeightUnit, date: LocalDate) {
        if (!canDeliver(context)) return
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("Logged ${Units.formatWithUnit(kg, unit)}")
            .setContentText("Saved to ${date.format(Format.isoDate)}.")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setContentIntent(openIntent(context, RC_OPEN_HOME, MainActivity.ROUTE_HOME))
            .addExtras(Bundle().apply { putLong(EXTRA_CONFIRMS, date.toEpochDay()) })
        runCatching {
            NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, builder.build())
        }.onFailure { Log.w(TAG, "Could not post the confirmation", it) }
    }

    // ---- the inline reply ------------------------------------------------------

    internal suspend fun handleInlineLog(context: Context, intent: Intent) {
        val raw = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(KEY_WEIGHT_INPUT)
            ?.toString()
        val repo = WeightRepository.get(context)
        val settings = repo.settings()
        // A notification that outlived the setting (or the database it was built
        // from) must not write into it.
        if (!settings.reminderEnabled) {
            dismiss(context)
            return
        }
        // The field outlived the quick-log switch: rebuild the card without it.
        if (!settings.quickLogFromNotification) {
            post(context)
            return
        }
        val typed = raw?.let(Units::parseDisplayWeight)
        val typedIn = typed?.unit ?: settings.unit
        if (typed == null || !Units.isPlausible(typed.value, typedIn)) {
            post(context, note = Format.rejectedWeight(settings.unit), rejectedInput = raw)
            return
        }
        val today = LocalDate.now()
        val kg = Units.fromDisplay(typed.value, typedIn)
        repo.saveManualEntry(today, kg)
        postLogged(context, Units.asShown(kg, settings.unit), settings.unit, today)
        alarmLock.withLock { dropSnooze(context) }
        // Section 4: the same optional write-back the in-app log sheet does.
        SyncService(context, repo, HealthConnectManager(context)).writeBack(today, kg)
        // A notification action runs inside a receiver. The card above already shows
        // the new weight, so nothing here is waiting on the launcher.
        WidgetUpdater.requestRefresh(context)
        // The view model's auto-backup only runs while the app is alive.
        BackupWorker.enqueue(context)
    }
}

/** The alarm-side mirror: what [ReminderSchedule] needs to know besides the clock. */
private object ReminderPrefs {

    private const val FILE = "reminder"
    private const val ARMED_AT = "armed_at"
    private const val DELIVERED_AT = "delivered_at"
    private const val SNOOZED_UNTIL = "snoozed_until"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // Kept as moments and read in the zone the phone is in now, like the alarms themselves.
    private fun read(context: Context, key: String): LocalDateTime? =
        prefs(context).getLong(key, -1L).takeIf { it > 0 }
            ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime() }

    // Synchronous on purpose: what the receiver records must be there for whoever starts the
    // process next.
    private fun write(context: Context, key: String, at: LocalDateTime?) {
        prefs(context).edit().apply {
            if (at == null) remove(key)
            else putLong(key, at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli())
        }.commit()
    }

    fun armedAt(context: Context) = read(context, ARMED_AT)
    fun setArmedAt(context: Context, at: LocalDateTime) = write(context, ARMED_AT, at)

    fun deliveredAt(context: Context) = read(context, DELIVERED_AT)
    fun setDeliveredAt(context: Context, at: LocalDateTime) = write(context, DELIVERED_AT, at)

    fun snoozedUntil(context: Context) = read(context, SNOOZED_UNTIL)
    fun setSnoozedUntil(context: Context, at: LocalDateTime?) = write(context, SNOOZED_UNTIL, at)

    fun clear(context: Context) {
        prefs(context).edit().clear().commit()
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val action = intent.action
        // Each alarm is marked off by itself: a snooze that fires after midnight is last
        // night's card, and taken for today's it would let the next process start move
        // today's still-pending alarm to tomorrow.
        var due: LocalDate? = null
        when (action) {
            null, Reminder.ACTION_SHOW -> due = Reminder.markDelivered(app)
            Reminder.ACTION_SHOW_SNOOZED -> Reminder.markSnoozeDelivered(app)
        }
        // goAsync() is only non-null when the system dispatched us; a direct call
        // from a test has nothing to finish.
        val pending: PendingResult? = goAsync()
        Reminder.launch {
            try {
                when (action) {
                    Reminder.ACTION_LOG -> Reminder.handleInlineLog(app, intent)

                    Reminder.ACTION_SNOOZE -> {
                        Reminder.dismiss(app)
                        Reminder.snooze(app)
                    }

                    else -> {
                        // Tomorrow first: if posting fails, the chain must not.
                        Reminder.rescheduleNow(app)
                        Reminder.syncBeforePosting(app)
                        Reminder.post(app, due = due)
                    }
                }
            } catch (error: Throwable) {
                Log.w("Reminder", "Reminder broadcast failed", error)
            } finally {
                pending?.finish()
            }
        }
    }
}

/**
 * Boot, package replace, a clock or time-zone change, and the exact-alarm grant
 * arriving: bring the alarms back in line with the settings, re-arm the midnight
 * widget refresh, and redraw the widgets — a clock change can move "today", and
 * every number they show hangs off it. The daily sync job is not touched here —
 * WorkManager keeps it across reboots on its own, and Application.onCreate
 * reconciles it with the setting on the same start.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending: PendingResult? = goAsync()
        Reminder.launch {
            try {
                Reminder.rescheduleNow(app)
                DayChange.arm(app)
                if (intent.action == Intent.ACTION_TIME_CHANGED ||
                    intent.action == Intent.ACTION_TIMEZONE_CHANGED
                ) {
                    DayChange.refresh(app)
                }
            } finally {
                pending?.finish()
            }
        }
    }
}
