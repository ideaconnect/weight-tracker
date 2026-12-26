package tech.idct.weighttracker.e2e

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.StatusBarNotification
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.app.RemoteInput
import androidx.core.os.bundleOf
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import androidx.health.connect.client.units.Mass
import androidx.room.withTransaction
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import kotlin.math.abs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.data.db.AppDatabase
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.work.BootReceiver
import tech.idct.weighttracker.work.HealthSyncWorker
import tech.idct.weighttracker.work.Reminder
import tech.idct.weighttracker.work.ReminderReceiver
import tech.idct.weighttracker.work.ReminderSchedule
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * Section 9, end to end: the screen that switches the reminder on, the
 * notification itself with its real numbers, the inline reply both ways,
 * Snooze, and the tap that opens the log sheet.
 */
class ReminderTest : ReminderTestBase() {

    private val today: LocalDate get() = LocalDate.now()

    /** A plan, two months of weights and the reminder on, with nothing logged today. */
    private fun unansweredMorning() {
        grantReminders()
        resetApp(seed = true, reminder = true)
        runBlocking { repo.deleteEntry(today) }
    }

    private fun post(): StatusBarNotification {
        runBlocking { Reminder.post(app) }
        return waitForReminder { it.actionTitles().isNotEmpty() }
    }

    private fun todaysEntry() = runBlocking { repo.entry(today) }

    private fun send(action: String) =
        app.sendBroadcast(Intent(app, ReminderReceiver::class.java).setAction(action))

    private fun expectedBody(): String = runBlocking {
        Format.reminderBody(repo.entries(), repo.plan(), repo.settings().unit, LocalDate.now())
    }

    /**
     * Deleting today's entry has to reach a card already in the shade. "Logged 79.2 kg" stops
     * being true, but the card is a posted notification and not a screen, so nothing redraws
     * it unless somebody says so: the question comes back, and the field to answer it with.
     */
    @Test
    fun deletingTodaysEntryBringsTheQuestionBack() {
        unansweredMorning()
        post()
        replyInline("79.2")
        waitForReminder { it.title() == "Logged 79.2 kg" }
        shootTheShade("reminder-before-the-delete")

        launchApp()
        tapTab("History")
        waitFor("History")
        tap(today.format(Format.monthDay))
        waitFor("Edit entry")
        tapByDescription("Delete entry")
        waitFor("Delete $today?")
        tap("Delete this entry")
        waitUntilGone("Edit entry")
        assertNull("today is empty", todaysEntry())

        val asking = waitForReminder { it.actionTitles().isNotEmpty() }
        assertEquals(expectedBody(), asking.text())
        assertEquals(listOf("Log", "Open app", "Snooze 1h"), asking.actionTitles())
        shootTheShade("reminder-after-the-delete")
    }

    /** The row in Settings and what it says beside its name. */
    private fun waitForRow(value: String) = compose.waitUntil(15_000) {
        compose.onAllNodes(hasText("Daily reminder") and hasText(value) and hasClickAction())
            .fetchSemanticsNodes().isNotEmpty()
    }

    /** Settings → Daily reminder: switch it on, pick 21:00, preview it, and switch it off again. */
    @Test
    fun reminderScreen() {
        grantReminders()
        resetApp(seed = true)
        launchApp()
        tapTab("Settings")
        waitForRow("Off")
        tap("Daily reminder")
        waitFor("Remind me to weigh in")
        screenshot("reminder-off")

        compose.onNodeWithTag("reminderSwitch").performClick()
        pollUntil { runBlocking { repo.settings().reminderEnabled } }
        tap("21:00")
        val nine = LocalTime.of(21, 0)
        pollUntil { runBlocking { repo.settings().reminderTime } == nine }
        val next = ReminderSchedule.nextTrigger(LocalDateTime.now(), nine)
        pollUntil { dailyAlarm()?.at == next }
        assertTrue("to the minute, with the grant", dailyAlarm()!!.exact)
        screenshot("reminder-on-at-2100")

        // Today is logged, so the next card is tomorrow's, and that one asks.
        tap("Preview the notification")
        waitFor("Evening weigh-in")
        waitFor("Today's target is", substring = true)
        waitFor("Yesterday you were 79.2 kg.", substring = true)
        waitFor("Log")
        waitFor("21:00")
        screenshot("preview")
        device.pressBack()
        waitUntilGone("Evening weigh-in")

        compose.onNodeWithTag("quickLogSwitch").performScrollTo().performClick()
        pollUntil { runBlocking { !repo.settings().quickLogFromNotification } }
        tapInScroll("Preview the notification")
        waitFor("Evening weigh-in")
        assertTrue("no field without the switch", compose.onAllNodes(hasText("Log")).fetchSemanticsNodes().isEmpty())
        screenshot("preview-without-the-field")
        device.pressBack()
        waitUntilGone("Evening weigh-in")

        device.pressBack()
        waitForRow("21:00")
        screenshot("settings-row")

        tap("Daily reminder")
        compose.onNodeWithTag("reminderSwitch").performClick()
        pollUntil { dailyAlarm() == null }
        device.pressBack()
        waitForRow("Off")
    }

    /**
     * The clock picker: cancelled it changes nothing, and what has been turned to survives the
     * screen being built again, which a change to dark mode at sunset does.
     */
    @Test
    fun theClockPickerKeepsWhatWasTurnedTo() {
        grantReminders()
        resetApp(seed = true, reminder = true)
        launchApp()
        tapTab("Settings")
        tap("Daily reminder")
        tapByDescription("Reminder time, 08:00")
        waitFor("Set")
        screenshot("clock-picker")
        tap("Cancel")
        waitUntilGone("Set")
        assertEquals(LocalTime.of(8, 0), runBlocking { repo.settings().reminderTime })

        tapByDescription("Reminder time, 08:00")
        waitFor("Set")
        turnTo("6 hours")
        turnTo("45 minutes")
        rebuildScreen()
        waitFor("Set")
        screenshot("clock-picker-after-the-rebuild")
        tap("Set")

        val picked = LocalTime.of(6, 45)
        pollUntil { runBlocking { repo.settings().reminderTime } == picked }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription("Reminder time, 06:45")).fetchSemanticsNodes().isNotEmpty()
        }
        val next = ReminderSchedule.nextTrigger(LocalDateTime.now(), picked)
        pollUntil { dailyAlarm()?.at == next }
        screenshot("reminder-at-0645")
    }

    /** A figure on the face of Material's clock, which names it for a screen reader. */
    private fun turnTo(figure: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasContentDescription(figure)).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onAllNodes(hasContentDescription(figure)).onFirst()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    /** The notification carries the real numbers; a bad reply is refused in words, a good one saves. */
    @Test
    fun postAndInlineLog() {
        unansweredMorning()
        val posted = post()
        assertTrue(posted.title(), posted.title().endsWith("weigh-in"))
        assertEquals(expectedBody(), posted.text())
        // The card carries the plan and not only the prompt. Nothing is logged today, so it is
        // the *morning* card, off yesterday's reading, and names today's target rather than
        // passing a verdict on it.
        assertTrue(posted.text(), posted.text().contains("Today's target is "))
        // Closed, which is how a silent notification is shown, it has both numbers too.
        assertEquals("both numbers: ${posted.line()}", 2, Regex("""\d+\.\d kg""").findAll(posted.line()).count())
        assertEquals(listOf("Log", "Open app", "Snooze 1h"), posted.actionTitles())
        shootTheShade("reminder-in-shade")

        // Section 9: low importance, and no sound.
        val channel = notifications.getNotificationChannel(posted.notification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull("a silent channel", channel.sound)
        assertFalse(channel.shouldVibrate())

        // Not a weight: the card says so, keeps the field, and writes nothing.
        replyInline("abc")
        val refused = waitForReminder { it.text().startsWith("Not saved") }
        assertTrue("and in the closed card", refused.line().startsWith("Not saved"))
        assertTrue(refused.actionTitles().contains("Log"))
        assertNull(todaysEntry())

        // A weight, with a comma: saved, confirmed, and the field is gone.
        replyInline("80,1")
        pollUntil { todaysEntry()?.kg == 80.1f }
        val confirmed = waitForReminder { it.title() == "Logged 80.1 kg" }
        assertEquals("Saved to $today.", confirmed.text())
        assertTrue(confirmed.actionTitles().isEmpty())
        shootTheShade("logged-confirmation")

        // The hourly refresh leaves it alone, on the day and after midnight, for as long as
        // the entry it confirms is there.
        runBlocking { Reminder.refreshIfShowing(app) }
        assertEquals("Logged 80.1 kg", waitForReminder { true }.title())
        val yesterday = today.minusDays(1)
        runBlocking {
            repo.saveManualEntry(yesterday, 80.4f)
            Reminder.postLogged(app, 80.4f, WeightUnit.KG, yesterday)
        }
        waitForReminder { it.title() == "Logged 80.4 kg" }
        runBlocking { Reminder.refreshIfShowing(app) }
        assertEquals("Logged 80.4 kg", waitForReminder { true }.title())

        // Today has its answer, so an alarm that still comes asks nothing and leaves it alone.
        send(Reminder.ACTION_SHOW)
        SystemClock.sleep(4_000)
        assertEquals("Logged 80.4 kg", waitForReminder { true }.title())
        runBlocking {
            repo.deleteEntry(yesterday)
            Reminder.refreshIfShowing(app)
        }
        pollUntil { reminder() == null }
    }

    /**
     * An hour later it is back, even where the phone was restarted in between, which takes
     * every alarm with it. Answered in the app meanwhile, it stays away.
     */
    @Test
    fun aSnoozeComesBackUnlessTheDayIsAnswered() {
        clock.travelTo(today, LocalTime.of(8, 5))
        unansweredMorning()
        val daily = dailyAlarm()
        assertEquals(LocalDateTime.of(today.plusDays(1), LocalTime.of(8, 0)), daily?.at)

        fun snooze(): LocalDateTime {
            val from = LocalDateTime.now()
            send(Reminder.ACTION_SNOOZE)
            pollUntil { reminder() == null && snoozeAlarm() != null }
            val until = snoozeAlarm()!!.at
            assertTrue("an hour from $from: $until", Duration.between(from, until).toMinutes() in 59..61)
            assertEquals("the daily one is untouched", daily, dailyAlarm())
            return until
        }

        post()
        val until = snooze()

        // A restart, as far as alarms are concerned, and the broadcast Android sends after it.
        app.getSystemService(AlarmManager::class.java).let { alarms ->
            listOf(Reminder.ACTION_SHOW to 0, Reminder.ACTION_SHOW_SNOOZED to 4).forEach { (action, code) ->
                alarms.cancel(
                    PendingIntent.getBroadcast(
                        app, code, Intent(app, ReminderReceiver::class.java).setAction(action),
                        PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
                    )!!
                )
            }
        }
        assertNull(dailyAlarm())
        assertNull(snoozeAlarm())
        listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED).forEach { action ->
            val told = app.packageManager.queryBroadcastReceivers(Intent(action).setPackage(app.packageName), 0)
            assertTrue(action, told.any { it.activityInfo.name == BootReceiver::class.java.name })
        }
        BootReceiver().onReceive(app, Intent(Intent.ACTION_BOOT_COMPLETED))
        pollUntil { dailyAlarm() == daily && snoozeAlarm()?.at == until }

        clock.travelTo(today, LocalTime.of(9, 6))
        assertEquals(expectedBody(), waitForReminder(40_000) { it.actionTitles().isNotEmpty() }.text())
        shootTheShade("an-hour-later")
        // It comes once: the next process start has nothing left to arm.
        runBlocking { Reminder.rescheduleNow(app) }
        assertNull(snoozeAlarm())

        // Snoozed again, and logged in the app before the hour is over.
        snooze()
        launchApp()
        tapByDescription("Log weight")
        logWeightViaKeypad("79.2")
        pollUntil { todaysEntry() != null }
        pollUntil { snoozeAlarm() == null }
        assertEquals(daily, dailyAlarm())
        screenshot("logged-during-the-hour")
        // And one that is on its way already says nothing either.
        send(Reminder.ACTION_SHOW_SNOOZED)
        assertNoReminderFor(5_000, "the day is answered")

        // Off: nothing is left behind, not even a snooze.
        runBlocking {
            Reminder.snooze(app)
            repo.updateSettings { it.copy(reminderEnabled = false) }
            Reminder.rescheduleNow(app)
        }
        pollUntil { snoozeAlarm() == null && dailyAlarm() == null }
    }

    /** The notification has a full keyboard, so people write the unit after the number. */
    @Test
    fun aReplyIsReadInTheUnitItNames() {
        unansweredMorning()
        post()
        replyInline("175 lb")
        waitForReminder { it.title() == "Logged 79.4 kg" }
        assertEquals("175 lb, as a phone in kilograms shows it", 79.4f, todaysEntry()?.kg)

        runBlocking {
            repo.updateSettings { it.copy(unit = WeightUnit.LB) }
            repo.deleteEntry(today)
        }
        val inPounds = post()
        assertEquals(expectedBody(), inPounds.text())
        assertEquals("both numbers: ${inPounds.line()}", 2, Regex("""\d+\.\d lb""").findAll(inPounds.line()).count())
        shootTheShade("reminder-in-pounds")
        replyInline("80 kg")
        waitForReminder { it.title() == "Logged 176.4 lb" }
        assertEquals(80f, todaysEntry()!!.kg, 0.05f)

        // No unit named: the one the app is set to.
        runBlocking { repo.deleteEntry(today) }
        post()
        replyInline("174.6")
        waitForReminder { it.title() == "Logged 174.6 lb" }
        assertEquals(174.6f, Units.toDisplay(todaysEntry()!!.kg, WeightUnit.LB), 0.01f)
        shootTheShade("logged-in-pounds")
    }

    /**
     * A weight logged from the shade goes where one logged in the app goes, with the app
     * closed: into Health Connect, to the widgets, and up to the cloud copy.
     */
    @Test
    fun aReplyReachesHealthConnectTheWidgetsAndTheBackup() {
        grantHealthPermissions()
        val email = testEmail("reminder")
        createConfirmedUser(email, "reminder-pass-1")
        grantReminders()
        resetApp(seed = true, reminder = true, signedIn = email to "reminder-pass-1")
        val health = HealthConnectManager(app)
        val before = repaints()
        runBlocking {
            repo.deleteEntry(today)
            health.client!!.deleteRecords(WeightRecord::class, theDay(today))
            repo.updateSettings { it.copy(healthConnectEnabled = true, backupEnabled = true) }
        }
        post()
        replyInline("78.4")
        waitForReminder { it.title() == "Logged 78.4 kg" }

        pollUntil(timeoutMs = 40_000) {
            runBlocking {
                health.client!!.readRecords(ReadRecordsRequest(WeightRecord::class, theDay(today)))
                    .records.map { it.weight.inKilograms }
            }.singleOrNull()?.let { abs(it - 78.4) < 0.01 } == true
        }
        pollUntil { (repaints() - before).isNotEmpty() }
        pollUntil(timeoutMs = 60_000) {
            serverBackup(email)?.getJSONObject("payload")?.getJSONArray("entries")
                ?.let { it.getJSONObject(it.length() - 1).getDouble("kg") } == 78.4
        }
    }

    private fun theDay(day: LocalDate) = ZoneId.systemDefault().let { zone ->
        TimeRangeFilter.between(
            day.atStartOfDay(zone).toInstant(), day.plusDays(1).atStartOfDay(zone).toInstant(),
        )
    }

    private fun repaints() = jobs("widget-refresh").map { it.id }.toSet()

    /**
     * Section 4 rule 6. The alarm asks Health Connect before the card is posted, and only
     * *asks* for the widgets to be painted, because all of it runs on a broadcast's clock.
     * The half-hourly job then keeps the card in step while it stands there.
     */
    @Test
    fun theCardHasWhatHealthConnectHas() {
        grantHealthPermissions()
        grantBackgroundRead()
        clock.travelTo(today, LocalTime.of(9, 0))
        grantReminders()
        resetApp(seed = true, reminder = true)
        val health = HealthConnectManager(app)

        // Unnamed, as another app writes it.
        suspend fun weighed(kg: Double, hour: Int) {
            val at = today.atTime(hour, 0).atZone(ZoneId.systemDefault())
            health.client!!.insertRecords(
                listOf(WeightRecord(at.toInstant(), at.offset, Mass.kilograms(kg), Metadata.manualEntry()))
            )
        }
        runBlocking {
            AppDatabase.get(app).entries().deleteByDate(today.toEpochDay())
            health.client!!.deleteRecords(WeightRecord::class, theDay(today))
            weighed(78.4, hour = 7)
            repo.updateSettings { it.copy(healthConnectEnabled = true, backgroundSyncEnabled = true) }
        }
        val before = repaints()
        send(Reminder.ACTION_SHOW)
        waitForReminder(30_000) { it.text().startsWith("Health Connect has 78.4 kg for today.") }
        assertEquals(EntrySource.HEALTH_CONNECT, todaysEntry()?.source)
        assertTrue("the repaint is handed on", (repaints() - before).isNotEmpty())
        shootTheShade("what-health-connect-has")

        // An earlier reading arrives late, and the earliest of the day counts.
        runBlocking { weighed(78.1, hour = 6) }
        WorkManager.getInstance(app).enqueue(OneTimeWorkRequestBuilder<HealthSyncWorker>().build())
        waitForReminder(40_000) { it.text().startsWith("Health Connect has 78.1 kg for today.") }

        runBlocking { health.client!!.deleteRecords(WeightRecord::class, theDay(today)) }
        HealthSyncWorker.cancel(app)
    }

    /**
     * Health Connect is asked first, but nobody waits for it longer than a few seconds. Here its
     * answer cannot be stored, because the history is being written to by something that hangs.
     */
    @Test
    fun aSyncThatHangsDoesNotHoldTheCard() {
        grantHealthPermissions()
        grantBackgroundRead()
        unansweredMorning()
        runBlocking { repo.updateSettings { it.copy(healthConnectEnabled = true, backgroundSyncEnabled = true) } }
        val letGo = CompletableDeferred<Unit>()
        runBlocking {
            val held = CompletableDeferred<Unit>()
            val writing = launch(Dispatchers.IO) {
                AppDatabase.get(app).withTransaction {
                    held.complete(Unit)
                    letGo.await()
                }
            }
            held.await()
            val asked = SystemClock.elapsedRealtime()
            Reminder.syncBeforePosting(app)
            val waited = SystemClock.elapsedRealtime() - asked
            assertTrue("it was asked and did not answer: $waited ms", waited in 5_000..9_000)
            Reminder.post(app)
            waitForReminder { it.actionTitles().isNotEmpty() }
            letGo.complete(Unit)
            writing.join()
        }
        HealthSyncWorker.cancel(app)
    }

    /**
     * Android can mute the one kind of notification this app has and leave the permission alone.
     * Every place that says "on" says that nothing will arrive, until it is allowed again.
     */
    @Test
    fun aMutedChannelIsSaidToBeBlocked() {
        grantReminders()
        resetApp(seed = true, reminder = true)
        Reminder.ensureChannel(app)
        launchApp()
        tapTab("Settings")
        waitForRow("08:00")
        flipTheChannel()
        try {
            pollUntil { !Reminder.canDeliver(app) }
            compose.waitUntil(15_000) {
                compose.onAllNodes(hasText("Daily reminder") and hasContentDescription("08:00, notifications blocked"))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            tap("Daily reminder")
            waitFor("Notifications are turned off for Weight Tracker, so this will not arrive.")
            screenshot("muted-channel")
            runBlocking { Reminder.post(app) }
            assertNull("nothing reaches the shade", reminder())
        } finally {
            flipTheChannel()
        }
        pollUntil { Reminder.canDeliver(app) }
        waitUntilGone("Open settings")
        runBlocking { repo.deleteEntry(today) }
        post()
    }

    /**
     * §9: low importance and no sound. Asked of the channel before Android has it: one that
     * is registered, or was before, keeps the settings of the first install on this phone.
     */
    @Test
    fun theChannelIsQuiet() {
        val channel = Reminder.channel()
        assertEquals("Daily reminder", channel.name)
        assertEquals(NotificationManager.IMPORTANCE_LOW, channel.importance)
        assertNull(channel.sound)
        assertFalse(channel.shouldVibrate())

        val manager = app.getSystemService(NotificationManager::class.java)
        manager.deleteNotificationChannel(Reminder.CHANNEL_ID)
        assertNull(manager.getNotificationChannel(Reminder.CHANNEL_ID))
        Reminder.ensureChannel(app)
        assertEquals(channel.name, manager.getNotificationChannel(Reminder.CHANNEL_ID).name)
    }

    /** The switch on Android's own page about the channel, and back. */
    private fun flipTheChannel() {
        app.startActivity(
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, app.packageName)
                .putExtra(Settings.EXTRA_CHANNEL_ID, Reminder.CHANNEL_ID)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        val switch = device.wait(Until.findObject(By.pkg("com.android.settings").checkable(true)), 15_000)
        screenshot("channel-settings")
        checkNotNull(switch) { "Android's page has no switch" }.click()
        device.waitForIdle()
        device.pressBack()
        assertTrue("back in the app", device.wait(Until.hasObject(By.pkg(app.packageName)), 15_000))
    }

    /** What is changed in the app reaches the card in the shade, and a card left over writes nothing. */
    @Test
    fun theCardFollowsTheSettings() {
        unansweredMorning()
        post()
        launchApp()
        tapTab("Settings")
        tap("Pounds")
        waitForReminder { it.text() == expectedBody() && it.text().contains(" lb") }
        tap("Kilograms")
        waitForReminder { it.text() == expectedBody() && it.text().contains(" kg") }

        tapInScroll("Daily reminder")
        compose.onNodeWithTag("quickLogSwitch").performScrollTo().performClick()
        waitForReminder { it.actionTitles() == listOf("Open app", "Snooze 1h") }
        screenshot("logging-from-the-notification-off")
        shootTheShade("the-card-without-the-field")
        // A reply already on its way when the field was taken away.
        replyInline("78.0")
        SystemClock.sleep(3_000)
        assertNull("the field was gone", todaysEntry())
        assertEquals(listOf("Open app", "Snooze 1h"), waitForReminder { true }.actionTitles())
        compose.onNodeWithTag("quickLogSwitch").performClick()
        waitForReminder { it.actionTitles().contains("Log") }

        compose.onNodeWithTag("reminderSwitch").performScrollTo().performClick()
        pollUntil { reminder() == null && dailyAlarm() == null }
        replyInline("78.0")
        SystemClock.sleep(3_000)
        assertNull("the reminder was off", todaysEntry())
        assertNull(reminder())
    }

    /** The numbers on a card are the plan's, so a change of the plan is one of the card's too. */
    @Test
    fun theCardFollowsThePlan() {
        unansweredMorning()
        val first = post().text()
        launchApp()
        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        repeat(4) { tapByDescription("Lower by 0.5") }
        tapInScroll("Save plan")
        val changed = waitForReminder { it.text() != first }
        assertEquals("of the plan as it is now", expectedBody(), changed.text())
        assertEquals("quietly, with everything it had", listOf("Log", "Open app", "Snooze 1h"), changed.actionTitles())
        shootTheShade("the-card-of-the-changed-plan")

        waitFor("Left to go")
        tap("Edit")
        waitFor("Target weight")
        tapInScroll("Remove goal")
        waitFor("Remove your goal of 73.0 kg?")
        compose.onAllNodes(hasText("Remove goal") and hasClickAction())
            .let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        waitFor("No plan yet")
        val without = waitForReminder { it.text() != changed.text() }
        assertEquals("and without one", expectedBody(), without.text())
        assertFalse(without.text(), "target" in without.text())
        shootTheShade("the-card-without-a-plan")
    }

    /**
     * The reported bug, end to end: a reminder that says the weight has already
     * been provided on a morning when it has not.
     *
     * The fixture is exactly the reported situation — today's reading came from
     * Health Connect, which the reminder syncs from before it posts (§4 rule 6) —
     * and the card must name the record for what it is rather than claim the user
     * entered it, and must keep the inline field so the real number can go in.
     */
    @Test
    fun aSyncedWeightIsNotTheUsersOwnWeighIn() {
        grantReminders()
        resetApp(seed = true, syncedToday = true)
        runBlocking {
            repo.updateSettings { it.copy(reminderEnabled = true) }
            Reminder.post(app)
        }
        val posted = waitForReminder { it.actionTitles().isNotEmpty() }
        assertEquals(expectedBody(), posted.text())
        assertTrue(
            posted.text(),
            posted.text().startsWith("Health Connect has 79.2 kg for today."),
        )
        assertEquals("0.4 kg ahead, 79.2 kg synced", posted.line())
        assertFalse(
            "the app must not say the user logged what Health Connect supplied",
            posted.text().contains("Already logged"),
        )
        assertEquals(
            "the field stays, so the real weight can go in over it",
            listOf("Log", "Open app", "Snooze 1h"),
            posted.actionTitles(),
        )
        shootTheShade("synced-today-attributed")

        // Logging by hand over it is the answer.
        replyInline("79.0")
        pollUntil { todaysEntry() == todaysEntry()?.copy(kg = 79.0f, source = EntrySource.MANUAL) }
        waitForReminder { it.title() == "Logged 79.0 kg" }
    }

    /**
     * This app's MainActivity records in the task list, e.g.
     * "ActivityRecord{1a2b3c u0 tech.idct.weighttracker.debug/tech.idct.weighttracker.MainActivity t42}"
     * — anchored on the component, since other apps' MainActivity tasks may be in Recents too.
     */
    private fun activityRecords(): List<String> {
        val component = Regex.escape("${app.packageName}/${MainActivity::class.java.name}")
        return Regex("""\* Hist\s+#\d+: (ActivityRecord\{[0-9a-f]+ u0 $component[^}]*\})""")
            .findAll(device.executeShellCommand("dumpsys activity activities"))
            .map { it.groupValues[1] }
            .toList()
    }

    /** A real tap on the card in the shade. */
    private fun tapTheCard(title: String) {
        device.openNotification()
        val card = checkNotNull(device.wait(Until.findObject(By.text(title)), 10_000)) { "no \"$title\" in the shade" }
        card.click()
    }

    /**
     * Where a tap leads: the card that asks opens the log sheet, on the one activity there is,
     * and the confirmation opens Home. The sheet is opened once: the intent stays with the
     * activity, and every rebuild of the screen used to follow it again.
     *
     * Launched by intent rather than through ActivityScenario: the scenario cannot
     * follow an activity that a later intent re-delivers into, and its teardown
     * used to fail after the test had passed.
     */
    @Test
    fun theTapOpensTheLogSheetOnce() {
        unansweredMorning()
        // Nothing of the app is on screen or behind it.
        val card = post()
        tapTheCard(card.title())
        waitFor("Log weight")
        assertEquals("one MainActivity from a cold tap", 1, activityRecords().size)
        screenshot("tapped-with-the-app-closed")
        pollUntil { reminder() == null }

        device.pressBack()
        waitUntilGone("Log weight")
        instrumentation.runOnMainSync {
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).single().recreate()
        }
        waitForHome()
        SystemClock.sleep(1_000)
        assertTrue("the sheet came back", compose.onAllNodes(hasText("Log weight")).fetchSemanticsNodes().isEmpty())

        // From another screen, with the app in the background.
        tapTab("Plan")
        val before = activityRecords()
        device.pressHome()
        SystemClock.sleep(800)
        tapTheCard(post().title())
        waitFor("Log weight")
        screenshot("tapped-with-the-app-in-the-background")
        assertEquals("the same instance, re-delivered and not recreated", before.single(), activityRecords().single())

        // The confirmation has nothing to ask.
        device.pressBack()
        waitUntilGone("Log weight")
        tapTab("Plan")
        device.pressHome()
        SystemClock.sleep(800)
        post()
        replyInline("79.2")
        waitForReminder { it.title() == "Logged 79.2 kg" }
        tapTheCard("Logged 79.2 kg")
        waitForHome()
        waitUntilGone("Log weight")
        assertEquals(1, activityRecords().size)
        screenshot("tapped-the-confirmation")

        // And the button that says so.
        runBlocking { repo.deleteEntry(today) }
        device.pressHome()
        SystemClock.sleep(800)
        tapOpenApp(post().title())
        waitFor("Log weight")
        assertEquals(1, activityRecords().size)
        screenshot("tapped-open-app")
    }

    /** The card shows its buttons once it is opened, which the arrow at its corner does. */
    private fun tapOpenApp(title: String) {
        device.openNotification()
        val card = checkNotNull(device.wait(Until.findObject(By.text(title)), 10_000)) { "no \"$title\" in the shade" }
        val button = By.text("Open app").pkg("com.android.systemui")
        if (!device.hasObject(button)) {
            generateSequence(card) { it.parent }
                .firstNotNullOf { it.findObject(By.res("android:id/expand_button")) }.click()
        }
        screenshot("the-opened-card")
        checkNotNull(device.wait(Until.findObject(button), 10_000)) { "no button on the card" }.click()
    }
}
