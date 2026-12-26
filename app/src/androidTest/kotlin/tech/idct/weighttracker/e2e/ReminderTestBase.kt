package tech.idct.weighttracker.e2e

import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import tech.idct.weighttracker.work.Reminder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** What the scenarios about the reminder share: the card as Android holds it, its alarms, and the jobs. */
abstract class ReminderTestBase : E2eTestBase() {

    protected val notifications: NotificationManager
        get() = app.getSystemService(NotificationManager::class.java)

    protected fun reminder(): StatusBarNotification? =
        notifications.activeNotifications.firstOrNull { it.id == Reminder.NOTIFICATION_ID }

    private fun StatusBarNotification.extra(key: String) =
        notification.extras.getCharSequence(key)?.toString()

    protected fun StatusBarNotification.title() = extra(Notification.EXTRA_TITLE).orEmpty()

    /** The one line of the card while it is collapsed, which is how the shade shows it. */
    protected fun StatusBarNotification.line() = extra(Notification.EXTRA_TEXT).orEmpty()

    /** The sentences of the opened card. A confirmation has only its line. */
    protected fun StatusBarNotification.text() = extra(Notification.EXTRA_BIG_TEXT) ?: line()

    protected fun StatusBarNotification.actionTitles() =
        notification.actions.orEmpty().map { it.title.toString() }

    /**
     * The notification permission, and exact alarms with it. Without those Android may hold
     * the 08:00 alarm for an hour, which is what the app promises then and longer than any
     * scenario waits: the reminder came or not depending on the emulator.
     */
    protected fun grantReminders() {
        if (Build.VERSION.SDK_INT >= 33) {
            device.executeShellCommand("pm grant ${app.packageName} android.permission.POST_NOTIFICATIONS")
        }
        grantExactAlarms()
    }

    protected fun grantExactAlarms() {
        if (Build.VERSION.SDK_INT >= 31) {
            device.executeShellCommand("appops set ${app.packageName} SCHEDULE_EXACT_ALARM allow")
        }
    }

    /** Waits for a card in the shade that satisfies [condition]. */
    protected fun waitForReminder(
        timeoutMs: Long = 20_000,
        condition: (StatusBarNotification) -> Boolean,
    ): StatusBarNotification {
        var found: StatusBarNotification? = null
        pollUntil(timeoutMs, 500) {
            found = reminder()?.takeIf(condition)
            found != null
        }
        return found!!
    }

    /** For [ms], no card: for what must not come, or must not come back. */
    protected fun assertNoReminderFor(ms: Long, why: String) {
        val until = SystemClock.uptimeMillis() + ms
        while (SystemClock.uptimeMillis() < until) {
            reminder()?.let { throw AssertionError("$why, but a card came: \"${it.text()}\"") }
            SystemClock.sleep(250)
        }
    }

    /** The shade itself, since a report reader cannot see a StatusBarNotification. */
    protected fun shootTheShade(name: String) {
        device.openNotification()
        SystemClock.sleep(1_200)
        screenshot(name)
        device.pressBack()
        SystemClock.sleep(400)
    }

    protected data class Alarm(val at: LocalDateTime, val exact: Boolean)

    /**
     * The alarm pending under [action], read out of AlarmManager rather than inferred. Only a
     * pending entry has its `tag=` line followed by the `type=… origWhen=` line; the removal
     * history repeats the tag the other way round, so this cannot read a cancelled alarm as a
     * live one.
     */
    protected fun alarm(action: String): Alarm? {
        val dump = device.executeShellCommand("dumpsys alarm")
        val (day, time, window) = Regex(
            """tag=\*w?alarm\*:${Regex.escape(action)}\s*\n\s*""" +
                """type=RTC(?:_WAKEUP)? origWhen=(\d{4}-\d{2}-\d{2}) (\d{2}:\d{2}:\d{2})\S* window=(\S+)"""
        ).find(dump)?.destructured ?: return null
        return Alarm(LocalDateTime.of(LocalDate.parse(day), LocalTime.parse(time)), exact = window == "0")
    }

    protected fun dailyAlarm(): Alarm? = alarm(Reminder.ACTION_SHOW)

    protected fun snoozeAlarm(): Alarm? = alarm(Reminder.ACTION_SHOW_SNOOZED)

    /** The jobs WorkManager has, or had, under [name]. */
    protected fun jobs(name: String): List<WorkInfo> = runBlocking {
        WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow(name).first()
    }

    /** Those of them that are still to come. */
    protected fun waiting(name: String): List<WorkInfo> = jobs(name).filterNot { it.state.isFinished }

    protected fun grantBackgroundRead() {
        device.executeShellCommand(
            "pm grant ${app.packageName} android.permission.health.READ_HEALTH_DATA_IN_BACKGROUND"
        )
    }
}
