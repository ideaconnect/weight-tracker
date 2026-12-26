package tech.idct.weighttracker.e2e

import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.work.DayChange
import tech.idct.weighttracker.work.Reminder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

/**
 * What the calendar does to this app, proved by moving the emulator's own clock.
 *
 * Every other scenario sees a single day, so it can only ever check that the
 * arithmetic is right once. But almost nothing here is a function of the data
 * alone: the plan line falls a little every day, so the same last weigh-in is
 * "0.4 kg ahead" one morning and "0.3 kg behind" a fortnight later, the daily
 * rate the plan asks for climbs as the days run out, and a weight from last month
 * stops being what the reader weighs. The reminder and the widgets have to follow
 * all of it while the app is not even running.
 *
 * So these three scenarios seed once and then only move the clock — no extra
 * seeding, no DAY_CHANGED broadcast, no manual reminder post. Whatever changes
 * afterwards, the app did by itself. See [DeviceClock] for how the clock moves
 * and how it is always given back.
 *
 * The fixture is pinned to the specification's worked example rather than to
 * "today": with the clock under the test's control the plan really can start on
 * 2026-07-01 at 82.4 kg and aim at 75.0 kg by 2026-11-30, and every number below
 * is the one section 5 works through, to the decimal.
 */
class TemporalTest : ReminderTestBase() {

    private companion object {
        /** §5's worked example: the plan starts here. */
        val PLAN_START: LocalDate = LocalDate.of(2026, 7, 1)
        val TARGET_DATE: LocalDate = LocalDate.of(2026, 11, 30)

        /** The reminder's time in these scenarios, and the minutes past midnight for it. */
        val REMINDER_AT: LocalTime = LocalTime.of(8, 0)
        const val REMINDER_MINUTE = 8 * 60
        val BEFORE_REMINDER: LocalTime = LocalTime.of(7, 55)
        val AFTER_REMINDER: LocalTime = LocalTime.of(8, 1)

        /**
         * Antialiasing means no two runs paint quite the same number of pixels, so
         * the status colours are matched with a little room and the counts are only
         * ever compared against a floor. A ring and a bar drawn in the status colour
         * cover a few thousand pixels; a launcher with none of it covers a few dozen.
         */
        const val COLOUR_TOLERANCE = 26
        const val STATUS_PIXELS = 600
    }

    /** Day [index] of the plan, as a date. Day 57 is the worked example's "today". */
    private fun day(index: Long): LocalDate = PLAN_START.plusDays(index)

    // ---------------------------------------------------------------- the plan

    /**
     * One fixture, six dates, and not a single row changed between the first five:
     * 0.4 kg ahead, 0.1 ahead, 0.3 behind, 0.7 behind, and then stopped — because the
     * plan line kept falling while the user's weight did not. Then one weigh-in on the
     * last date picks the plan up again, to show the verdict is not a ratchet.
     *
     * The app is sent to the background and brought back rather than relaunched:
     * the view model re-reads the day when the screen comes back, and that is the
     * path a real user takes when they open the app the next morning.
     */
    @Test
    fun planFollowsTheCalendar() {
        clock.travelTo(day(57))
        resetApp(seed = true)

        // The clock was moved before seeding, so the fixture is the worked example
        // itself and not merely its shape.
        runBlocking {
            val plan = repo.plan() ?: error("the fixture saved no plan")
            assertEquals("plan start", PLAN_START, plan.startDate)
            assertEquals("target date", TARGET_DATE, plan.targetDate)
            assertEquals("start weight", 82.4f, plan.startKg, 0.001f)
            assertEquals("target weight", 75.0f, plan.targetKg, 0.001f)
            assertEquals("today's entry", 79.2f, repo.entry(day(57))?.kg ?: 0f, 0.001f)
        }

        startAppByIntent()
        assertHome(target = "79.6", verdict = "0.4 kg ahead", chip = "−0.4 vs plan")
        assertNotVisible("behind")
        assertNotVisible("last logged")
        screenshot("day-57-2026-08-27-home-0.4-kg-ahead")

        tapTab("Plan")
        assertPlan(lost = "3.2 kg", left = "4.2 kg", perDay = "0.04 kg", pace = "2026-11-07")
        screenshot("day-57-2026-08-27-plan-0.04-kg-a-day")
        tapTab("Home")

        // A week later, nothing logged: the margin is nearly gone.
        travelAndResume(day(64))
        assertHome(target = "79.3", verdict = "0.1 kg ahead", chip = "−0.1 vs plan")
        assertNotVisible("behind")
        // The weight in the header is a week old, and the header says so.
        waitFor(", last logged 2026-08-27", substring = true)
        screenshot("day-64-2026-09-03-home-0.1-kg-ahead")

        // A week after that the plan line has crossed them, and §6's status colour
        // turns the whole screen amber without anything being logged or deleted.
        travelAndResume(day(71))
        assertHome(target = "78.9", verdict = "0.3 kg behind", chip = "+0.3 vs plan")
        waitFor("Actual · behind")
        // The last weigh-in is a fortnight old now, so there is no honest weekly
        // figure left to print.
        waitFor("—")
        screenshot("day-71-2026-09-10-home-0.3-kg-behind")

        // Three weeks on, outside the band for the third day. The weight has not
        // moved, so "lost so far" and "left to go" are frozen, and so is the finish the
        // weights project: nothing has been weighed that could move it. Only the plan
        // asks for more, 0.06 kg a day instead of 0.04.
        travelAndResume(day(81))
        assertHome(target = "78.5", verdict = "0.7 kg behind", chip = "+0.7 vs plan")
        screenshot("day-81-2026-09-20-home-0.7-kg-behind")

        tapTab("Plan")
        assertPlan(lost = "3.2 kg", left = "4.2 kg", perDay = "0.06 kg", pace = "2026-11-07")
        screenshot("day-81-2026-09-20-plan-0.06-kg-a-day")
        tapTab("Home")

        // The seventh day outside it is day 85, and the seven are only complete once
        // it is over. That morning the plan is still there; the next one it is not.
        travelAndResume(day(85))
        waitFor("0.9 kg behind")
        assertNotVisible("Suggested plan")
        travelAndResume(day(86))
        waitFor("Suggested plan")
        waitFor("75.0 kg by 2026-12-21")
        // Nobody has weighed in for a month, so nothing is said about where they are, and
        // the first thing offered is to find out.
        waitFor("Your last weight was 79.2 kg on 2026-08-27.", substring = true)
        assertNotVisible("you are at")
        assertTrue("log first", top("Log today's weight") < top("Start this plan"))
        compose.onNodeWithTag("chart").assertDoesNotExist()
        screenshot("day-86-2026-09-25-home-stopped")

        travelAndResume(day(92))
        waitFor("75.0 kg by 2026-12-27")
        screenshot("day-92-2026-10-01-home-still-stopped")

        // And it is not a ratchet: one weigh-in on the day the clock says it is,
        // and the same plan reads green again.
        tap("Log today's weight")
        logWeightViaKeypad("77.0")
        assertHome(target = "77.9", verdict = "0.9 kg ahead", chip = "−0.9 vs plan")
        assertNotVisible("behind")
        screenshot("day-92-2026-10-01-home-logged-77.0-back-ahead")

        runBlocking {
            assertEquals(
                "the entry is written on the date the device believes in",
                77.0f,
                repo.entry(day(92))?.kg ?: 0f,
                0.001f,
            )
        }
    }

    private fun top(button: String): Float =
        compose.onAllNodes(hasText(button) and hasClickAction()).onFirst().fetchSemanticsNode().positionInRoot.y

    // ------------------------------------------------------------ the reminder

    /**
     * Section 9's alarm chain, run for real across four days. Nothing in this
     * scenario posts a notification or sends a broadcast: it arms the reminder
     * once, then only moves the clock past 08:00 and waits.
     *
     * Each day proves a different thing. Day 58 is the plain case. Day 59 shows
     * the body is rebuilt from that day's arithmetic, not repeated — a different
     * margin, and "yesterday" giving way to a date once the last weigh-in is older
     * than that. Day 71 is the phone that was away for a week and a half: the
     * chain catches up, and the reminder that arrives says the user is behind, off
     * exactly the same fixture that said "ahead" on day 58.
     */
    @Test
    fun theReminderArrivesEveryDayAndKnowsWhatDayItIs() {
        grantReminders()
        clock.travelTo(day(57))
        resetApp(seed = true, reminder = true, reminderMinute = REMINDER_MINUTE)

        // 09:00 on day 57: this morning's 08:00 is past, so the chain starts at
        // tomorrow's.
        assertEquals(LocalDateTime.of(day(58), REMINDER_AT), armedDailyAlarm())
        assertNull("nothing has been posted yet", reminder())

        val first = awaitReminderOn(day(58))
        assertEquals("Morning weigh-in", first.title())
        // PLAN/02: the morning after a weigh-in, the card states the two numbers
        // and judges nothing — the scale has not been stepped on yet.
        assertEquals(
            "Today's target is 79.6 kg. Yesterday you were 79.2 kg.",
            first.text(),
        )
        assertEquals("and both of them in the line of a closed card", "Target 79.6 kg, 79.2 kg yesterday", first.line())
        assertEquals(listOf("Log", "Open app", "Snooze 1h"), first.actionTitles())
        shootTheShade("day-58-2026-08-28-reminder-todays-target")

        // The chain armed tomorrow's before it posted today's.
        assertEquals(LocalDateTime.of(day(59), REMINDER_AT), armedDailyAlarm())

        // Day 59: the last weigh-in is no longer "yesterday", so the verdict comes
        // back — the drift is now the news rather than the calendar.
        val second = awaitReminderOn(day(59))
        assertEquals(
            "You're 0.3 kg ahead of plan. Last logged 79.2 kg on 2026-08-27.",
            second.text(),
        )

        // Eleven days later, the same fixture, the opposite verdict.
        val late = awaitReminderOn(day(71))
        assertEquals(
            "You're 0.3 kg behind plan. Last logged 79.2 kg on 2026-08-27.",
            late.text(),
        )
        shootTheShade("day-71-2026-09-10-reminder-0.3-kg-behind")

        assertEquals(LocalDateTime.of(day(72), REMINDER_AT), armedDailyAlarm())
        assertEquals(
            "the alarm-side mirror records the trigger that was delivered",
            LocalDateTime.of(day(71), REMINDER_AT),
            delivered(),
        )
    }

    // -------------------------------------------------------------- the widgets

    /**
     * Section 8's widgets have no screen to be resumed on and no user to open
     * them: the only thing that tells them a day has passed is the day-change
     * refresh, and §6 says every ring, bar and percentage on the launcher turns
     * amber the moment the plan line crosses the user.
     *
     * So this places the ring and the bar, photographs the launcher, moves the
     * clock a fortnight and photographs it again — and reads the launcher's own
     * pixels to prove the widgets really redrew rather than sitting on the colour
     * they were pinned with.
     */
    @Test
    fun widgetsFollowTheCalendar() {
        clock.travelTo(day(57))
        resetApp(seed = true, unlock = true)

        // An empty launcher, so both widgets land on the first page and the shot
        // shows them rather than a page of somebody else's icons.
        emptyLauncher()

        launchApp()
        openWidgetGallery()
        placeWidget("RING")
        launchApp()
        openWidgetGallery()
        placeWidget("BAR")
        val widgets = placed("RING") to placed("BAR")

        // The one press of Home: pinning leaves the launcher on the page it put the
        // widgets on, and pressing Home again would scroll back to the default page,
        // where there are none. Everything from here on photographs this page.
        device.pressHome()
        SystemClock.sleep(2_500)
        awaitLauncher("the ring and the bar in the on-track green") {
            it.onTrack > STATUS_PIXELS && it.behind < STATUS_PIXELS
        }
        screenshot("day-57-2026-08-27-launcher-widgets-on-track")

        // Not only the colour: the bar prints what the plan asks for, and on day 57
        // with 95 days left that is 4.2 kg / 95 ≈ 0.044 kg a day, or 370 kcal.
        assertTrue("the bar should be asking for 370 kcal a day", onLauncher("−370 kcal / day"))
        assertEquals("the day the widgets are drawing", day(57), DayChange.today.value)
        assertTrue("the fixture is on track on day 57", !runBlocking { WidgetData.load(app) }.behind)

        // The clock, and nothing else. No app launch, no logging, no DAY_CHANGED
        // broadcast: the widgets have to notice on their own.
        clock.travelTo(day(71))

        awaitLauncher("every ring and bar turned amber, and none of it still green") {
            it.behind > STATUS_PIXELS && it.onTrack < STATUS_PIXELS
        }
        screenshot("day-71-2026-09-10-launcher-widgets-behind")

        // Fourteen fewer days to do the same 4.2 kg in, so the widget now asks for
        // 440 kcal a day rather than 370 — the arithmetic moved, not just the colour.
        assertTrue("the bar should have raised its figure to 440 kcal", onLauncher("−440 kcal / day"))
        assertEquals(
            "the day the widgets are drawing, which is what used to stay stuck",
            day(71),
            DayChange.today.value,
        )
        assertTrue("the same fixture is behind on day 71", runBlocking { WidgetData.load(app) }.behind)

        // Still bound, so what changed on the launcher was the drawing and not the
        // widgets falling off it.
        assertEquals("the ring and the bar must still be placed", widgets, placed("RING") to placed("BAR"))
    }

    // ------------------------------------------------------- the axioms of time

    /**
     * §3's pin, watched over the one boundary that matters: the end of day zero.
     *
     * The plan is started through the app's own flow, on a phone that has never
     * logged anything, so the weight the dialog asks for is the only number the
     * plan can have been pinned to. Then the clock crosses midnight once and the
     * same two facts are read again: a weight logged on the start date still moves
     * the origin, a weight logged the day after does not, and the schedule that
     * could not judge anybody on day zero is judging them by day one.
     */
    @Test
    fun aPlanIsPinnedOnTheDayItStartsAndTheScheduleBeginsTomorrow() {
        clock.travelTo(PLAN_START)
        resetApp(seed = false)
        // By intent, not ActivityScenario: this scenario crosses a midnight with the
        // app in the background, and the scenario cannot follow it back (E2eTestBase).
        startAppByIntent()

        // Nothing logged, so the plan has nothing to start from until it asks.
        waitFor("Set a goal")
        tap("Set a goal")
        waitFor("Target weight")
        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        tap("+1.0")
        tap("+1.0")
        tap("Start from 82.0 kg")
        waitFor("Lost so far")
        screenshot("day-0-2026-07-01-plan-started-from-82.0")

        runBlocking {
            val plan = repo.plan() ?: error("no plan was started")
            assertEquals("§3 pins the start to the day it was created", PLAN_START, plan.startDate)
            assertEquals("and to the weight the dialog asked for", 82.0f, plan.startKg, 0.001f)
            assertEquals(
                "which is today's entry as well, not a second number",
                82.0f,
                repo.entry(PLAN_START)?.kg ?: 0f,
                0.001f,
            )
        }

        // Day zero is the baseline, not a day of the schedule: there is nothing yet
        // to be ahead or behind of, and the app does not pretend otherwise.
        tapTab("Home")
        waitFor("Starts from today")
        assertNotVisible("vs plan")
        assertNotVisible("ahead")
        assertNotVisible("behind")
        screenshot("day-0-2026-07-01-home-starts-from-today")

        // Still day zero: the pin settles at the end of it, so a second weigh-in
        // today IS the starting weight and the plan line follows it.
        tapByDescription("Log weight")
        logWeightViaKeypad("81.5")
        waitFor("81.5", substring = true)
        runBlocking {
            assertEquals(
                "a weight logged on the start date is the start weight",
                81.5f,
                repo.plan()!!.startKg,
                0.001f,
            )
        }
        screenshot("day-0-2026-07-01-repinned-to-81.5")

        // One midnight later the schedule is running, and the origin is frozen.
        travelAndResume(day(1))
        // The chip carries a number, so it is never the bare words.
        waitFor("vs plan", substring = true)
        assertNotVisible("Starts from today")
        screenshot("day-1-2026-07-02-home-the-schedule-has-begun")

        tapByDescription("Log weight")
        logWeightViaKeypad("81.0")
        waitFor("81.0", substring = true)
        runBlocking {
            val plan = repo.plan()!!
            assertEquals("the origin does not move on day one", PLAN_START, plan.startDate)
            assertEquals("nor does the weight it was pinned to", 81.5f, plan.startKg, 0.001f)
            assertEquals(
                "the day-one weigh-in is its own entry",
                81.0f,
                repo.entry(day(1))?.kg ?: 0f,
                0.001f,
            )
        }
        screenshot("day-1-2026-07-02-origin-frozen")
    }

    /**
     * §13's deadline, crossed one day at a time.
     *
     * The target date has not passed on the target date — the plan has until the
     * end of it — so the daily rate is still asked for that morning and no ending
     * is shown. The morning after, both change at once. The ending is then shown
     * exactly once: the next day it is a card, not a screen.
     */
    @Test
    fun theDeadlineTurnsOverOnItsOwnDayAndTheEndingIsShownOnce() {
        clock.travelTo(day(9))
        resetApp(seed = false)
        seedShortPlan()
        startAppByIntent()

        // The day before: a plan with a day left to run.
        waitFor("kg / day needed", substring = true)
        assertNotVisible("Target date has passed")
        assertNotVisible("Time is up")
        screenshot("day-9-2026-07-10-a-day-left")

        // The target date itself. §13 says the plan has not lapsed until the day
        // after it, so the rate is still quoted and no ending has happened.
        travelAndResume(day(10))
        waitFor("kg / day needed", substring = true)
        assertNotVisible("Target date has passed")
        assertNotVisible("Time is up")
        screenshot("day-10-2026-07-11-the-target-date-itself")

        // The morning after. The plan is over, the other way.
        backgroundApp()
        clock.travelTo(day(11))
        foregroundApp()
        waitFor("Time is up")
        waitFor("1.0 kg short of 80.0 kg", substring = true)
        screenshot("day-11-2026-07-12-time-is-up")

        tap("Keep tracking")
        waitFor("Target date passed")
        waitFor("New plan for 80.0 kg")
        // No rate is left to ask for once the date has gone by.
        waitFor("Target date has passed")
        screenshot("day-11-2026-07-12-the-way-forward")

        // And once means once: another day goes by and it is still only the card.
        travelAndResume(day(12))
        assertNotVisible("Time is up")
        waitFor("Target date passed")
        screenshot("day-12-2026-07-13-still-only-the-card")
    }

    /**
     * §6's chart, over the same plan on three different days.
     *
     * The frame is the plan and does not move; what moves is the marker on today.
     * That is the whole point of framing it this way — a window pinned to today
     * draws the same picture every morning, which is what made the chart look as
     * though it had stopped. Read out of the chart's own accessibility description,
     * so this is the window the chart really drew.
     */
    /**
     * PLAN/01: the day is not a side effect of having been away long enough.
     *
     * `ui` is shared with `WhileSubscribed(5_000)`, and the view model used to keep
     * its own date flow with a comment saying "re-subscription on resume restarts
     * the flow". A return inside those five seconds never unsubscribes and never
     * re-subscribes, so nothing restarted and the screen kept the day it had — which
     * is a person switching apps for a moment across midnight, and a phone
     * correcting its clock while the app sits in the recents.
     *
     * Two seconds away, and everything on the screen has to have moved on: the
     * card, the chip, the chart's own marker, and the launcher.
     */
    @Test
    fun aMomentAwayIsLongEnoughToCrossMidnight() {
        clock.travelTo(day(57))
        resetApp(seed = true, unlock = true)
        startAppByIntent()
        assertHome(target = "79.6", verdict = "0.4 kg ahead", chip = "−0.4 vs plan")
        assertEquals("the chart starts on day 57", day(57), chartFrame().today)
        screenshot("day-57-2026-08-27-before-a-moment-away")

        // Not seven seconds, which is the grace the old design needed. Two.
        backgroundApp(pauseMs = 2_000)
        clock.travelTo(day(71))
        foregroundApp()

        // The same rows, a fortnight later: the plan line has crossed the reader.
        assertHome(target = "78.9", verdict = "0.3 kg behind", chip = "+0.3 vs plan")
        assertEquals("and the chart's marker moved with it", day(71), chartFrame().today)
        screenshot("day-71-2026-09-10-a-moment-was-enough")
    }

    @Test
    fun theChartFramesThePlanWhileTodayMovesThroughIt() {
        clock.travelTo(day(57))
        resetApp(seed = true)
        startAppByIntent()
        waitFor("79.2", substring = true)

        val early = chartFrame()
        assertEquals("the frame opens on the plan's first day", PLAN_START.minusDays(2), early.from)
        assertTrue(
            "and reaches the target date: ${early.to}",
            !early.to.isBefore(TARGET_DATE),
        )
        assertEquals("today is named in it", day(57), early.today)
        // §6's colour, for a reader who cannot see it.
        assertEquals("and so is the verdict", "0.4 kg ahead of plan", early.verdict)
        screenshot("day-57-2026-08-27-chart-frames-the-plan")

        // A fortnight on, nothing logged: the same frame, a moved marker.
        travelAndResume(day(71))
        val later = chartFrame()
        assertEquals("the frame does not move with the day", early.from, later.from)
        assertEquals("nor does its far end", early.to, later.to)
        assertEquals("only today does", day(71), later.today)
        assertEquals(
            "the same drawing, the other verdict",
            "0.3 kg behind plan",
            later.verdict,
        )
        screenshot("day-71-2026-09-10-chart-same-frame-today-moved")

        // Past the deadline, the frame follows today rather than stopping at a date
        // in the past: a plan that ran out of days still shows where it got to. Kept
        // near its line until then, because one left alone would have stopped.
        runBlocking {
            val plan = repo.plan()!!
            (78L..150L step 6).forEach { d ->
                repo.saveManualEntry(day(d), Units.asShown(PlanMath.planKgAt(plan, d.toInt()) + 0.3f, WeightUnit.KG))
            }
        }
        backgroundApp()
        clock.travelTo(day(160))
        foregroundApp()
        // The ending takes the whole screen, and what is behind it is not there to tap.
        waitFor("Time is up")
        tap("Keep tracking")
        waitUntilGone("Time is up")
        val late = chartFrame()
        assertEquals("the plan still starts where it started", early.from, late.from)
        assertTrue("the frame now reaches past the deadline", late.to.isAfter(early.to))
        assertEquals(day(160), late.today)
        assertEquals(
            "a month past the deadline the ending is named, not the margin",
            "target date passed, 0.4 kg to go",
            late.verdict,
        )
        screenshot("day-160-2026-12-08-chart-past-the-deadline")
    }

    /**
     * The two endings are exclusive, and time cannot turn one into the other: a
     * plan whose target was reached is never reported as missed, however long the
     * clock runs past its date.
     */
    @Test
    fun aReachedGoalIsNeverAMissedPlan() {
        clock.travelTo(day(57))
        resetApp(seed = true)
        startAppByIntent()
        waitFor("79.2", substring = true)

        tapByDescription("Log weight")
        logWeightViaKeypad("75.0")
        waitFor("You did it")
        screenshot("day-57-2026-08-27-reached")
        tap("Keep tracking")

        // Well past the deadline, with nothing logged since.
        travelAndResume(day(160))
        assertNotVisible("Time is up")
        assertNotVisible("New plan for")
        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertTrue("the date has gone by", stats.targetDatePassed)
            assertTrue("the goal was reached", stats.reached)
            assertTrue("so the plan was never missed", !stats.missed)
        }
        // PLAN/04: this long after it, the app offers a successor rather than keeping a
        // finished plan on screen with nothing to do about it. Nobody has weighed in
        // since, so it is not called held.
        waitFor("Reached over 14 weeks ago")
        waitFor("Your last weight was 75.0 kg on 2026-08-27.", substring = true)
        assertNotVisible("Held")
        waitFor("Set a new goal")
        screenshot("day-160-2026-12-08-reached-stays-reached")

        // And a bounce back over the goal is a margin, not a reversal: the plan is
        // still reached, still never missed, and the colour follows the reader.
        tapByDescription("Log weight")
        logWeightViaKeypad("75.6")
        waitUntilGone("Log weight")
        waitFor("0.6 kg over")
        assertNotVisible("Time is up")
        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertTrue("still reached — it happened", stats.reached)
            assertFalse("and still never missed", stats.missed)
            assertTrue("but amber, because it is over the goal", stats.behind)
        }
        // 0.6 kg is still inside the band, so the goal is still being held.
        waitFor("Held for over 14 weeks")
        waitFor("Holding")
        screenshot("day-160-2026-12-08-over-the-goal-is-not-a-missed-plan")

        // Six kilograms over it is not. The plan stays reached, and nothing says "held".
        tapByDescription("Log weight")
        logWeightViaKeypad("81.0")
        waitUntilGone("Log weight")
        waitFor("Reached over 14 weeks ago")
        waitFor("Reached on 2026-08-27")
        waitFor("6.0 kg over")
        assertNotVisible("Hold")
        assertNotVisible("Held")
        screenshot("day-160-2026-12-08-put-back-on")
    }

    /**
     * §9's card asks for today's weight, so a day that has one typed by hand gets none. The
     * alarm comes all the same, says nothing, and the next day asks again.
     *
     * A weight that Health Connect supplied is no answer. The card says whose it is, for as
     * long as that is today's: at midnight it moves on by itself, with the app closed.
     */
    @Test
    fun aDayThatIsAnsweredGetsNoReminder() {
        grantReminders()
        clock.travelTo(day(57), BEFORE_REMINDER)
        resetApp(seed = true, reminder = true, reminderMinute = REMINDER_MINUTE)
        assertEquals(LocalDateTime.of(day(57), REMINDER_AT), armedDailyAlarm())

        clock.travelTo(day(57), AFTER_REMINDER)
        pollUntil { delivered() == LocalDateTime.of(day(57), REMINDER_AT) }
        assertNoReminderFor(6_000, "79.2 kg is logged by hand today")
        assertEquals(LocalDateTime.of(day(58), REMINDER_AT), armedDailyAlarm())

        val asking = awaitReminderOn(day(58))
        assertEquals("Today's target is 79.6 kg. Yesterday you were 79.2 kg.", asking.text())

        // The half-hourly sync brings a weight for today, and the card in the shade says so.
        runBlocking {
            repo.mergeHealthConnectEntries(listOf(WeightEntry(day(58), 79.0f, EntrySource.HEALTH_CONNECT)))
            Reminder.refreshIfShowing(app)
        }
        val synced = waitForReminder { it.text().startsWith("Health Connect has 79.0 kg for today.") }
        assertTrue("still a question", synced.actionTitles().contains("Log"))
        shootTheShade("day-58-2026-08-28-health-connect-has-one")

        // Midnight, with the app closed and nothing posted by hand.
        clock.travelTo(day(59), BEFORE_REMINDER)
        val tomorrow = waitForReminder { !it.text().startsWith("Health Connect") }
        assertEquals("Today's target is 79.5 kg. Yesterday you were 79.0 kg.", tomorrow.text())
        shootTheShade("day-59-2026-08-29-the-day-is-unanswered-again")
    }

    /**
     * An evening reminder that Android holds until after midnight, which it may do for an hour
     * without the exact-alarm grant. It is the evening's, so it comes once: taken for the new
     * day's it was armed again in the past, and every few seconds it was back.
     *
     * The time was moved there in the morning, after that morning's card had come: one card
     * for each time that was set, and not one for the day.
     */
    @Test
    fun anEveningReminderAfterMidnightComesOnce() {
        val evening = LocalTime.of(23, 30)
        grantReminders()
        clock.travelTo(day(57))
        resetApp(seed = true, reminder = true, reminderMinute = REMINDER_MINUTE)
        awaitReminderOn(day(58))
        runBlocking {
            repo.updateSettings { it.copy(reminderTime = evening) }
            Reminder.rescheduleNow(app)
        }
        assertEquals("still today", LocalDateTime.of(day(58), evening), armedDailyAlarm())
        emptyTheShade()

        clock.travelTo(day(59), LocalTime.of(0, 20))
        assertEquals("Evening weigh-in", waitForReminder(40_000) { true }.title())
        pollUntil { armedDailyAlarm() == LocalDateTime.of(day(59), evening) }
        assertEquals("what came is the evening's", LocalDateTime.of(day(58), evening), delivered())
        shootTheShade("day-59-2026-08-29-0020-the-evening-reminder")

        emptyTheShade()
        assertNoReminderFor(20_000, "it was swiped away")
        assertEquals(LocalDateTime.of(day(59), evening), armedDailyAlarm())

        // The next evening is answered before its reminder, which is held over midnight again.
        runBlocking { repo.saveManualEntry(day(59), 79.0f) }
        clock.travelTo(day(60), LocalTime.of(0, 20))
        pollUntil(40_000) { delivered() == LocalDateTime.of(day(59), evening) }
        assertNoReminderFor(20_000, "the evening it was for had its weight")
    }

    /**
     * A flight: the moment is the same and the local time is not. 20:00 in Warsaw is 06:00 the
     * next morning in Auckland, so the day moves on and the reminder is due there in two hours,
     * at 08:00 on the phone's own clock.
     */
    @Test
    fun aFlightMovesTheReminderAndTheDay() {
        clock.flyTo(ZoneId.of("Europe/Warsaw"))
        clock.travelTo(day(57), LocalTime.of(20, 0))
        resetApp(seed = true, reminder = true, reminderMinute = REMINDER_MINUTE)
        assertEquals(LocalDateTime.of(day(58), REMINDER_AT), armedDailyAlarm())
        startAppByIntent()
        waitFor("79.2", substring = true)
        assertEquals(day(57), chartFrame().today)

        clock.flyTo(ZoneId.of("Pacific/Auckland"))
        assertEquals("the same moment, ten hours on", LocalDateTime.of(day(58), LocalTime.of(6, 0)),
            LocalDateTime.now().withMinute(0).withSecond(0).withNano(0))
        pollUntil { armedDailyAlarm() == LocalDateTime.of(day(58), REMINDER_AT) }
        pollUntil { DayChange.today.value == day(58) }
        compose.waitUntil(10_000) { chartFrame().today == day(58) }
        screenshot("day-58-2026-08-28-in-auckland")

        // And back, which is yesterday evening again.
        clock.flyTo(ZoneId.of("Europe/Warsaw"))
        pollUntil { DayChange.today.value == day(57) }
        pollUntil { armedDailyAlarm() == LocalDateTime.of(day(58), REMINDER_AT) }
    }

    /**
     * The app left open over midnight, and nobody touching the clock. No alarm is due before
     * 00:01, so it is the screen itself that has to notice.
     */
    @Test
    fun theOpenAppNoticesMidnight() {
        clock.travelTo(day(57), LocalTime.of(23, 58, 30))
        resetApp(seed = true)
        startAppByIntent()
        waitFor("79.2", substring = true)
        assertEquals("before midnight", day(57), chartFrame().today)

        // The sheet to log on goes along: what is saved is for the day it names.
        tapByDescription("Log weight")
        waitFor("${day(57)} · 23:5", substring = true)
        waitFor("${day(58)} · 00:0", substring = true, timeoutMs = 120_000)
        assertTrue("before the midnight alarm", LocalTime.now() < LocalTime.of(0, 1))
        waitFor("Yesterday you were 79.2 kg")
        device.pressBack()
        waitUntilGone("Save")
        assertEquals(day(58), chartFrame().today)
        screenshot("day-58-2026-08-28-a-minute-after-midnight")
    }

    // ------------------------------------------------- fifteen days, lived out

    /**
     * A fortnight of using the app, a day at a time, on a plan that works out.
     *
     * Nothing is seeded but the first morning. Every day after it the clock moves
     * on by one, the app is opened the way somebody opens it after breakfast, and
     * that day's weight is typed in on the keypad — fifteen mornings, fifteen
     * entries, one chart growing a day at a time with the marker on today walking
     * across the plan behind it. A 4x2 chart widget sits on the launcher through
     * all of it and is photographed without the app in the foreground, because
     * that is where most people actually read this.
     *
     * The last morning crosses the target and earns §12's one celebration.
     */
    @Test
    fun fifteenDaysThatReachTheGoal() {
        val weights = listOf(
            82.0f, 81.8f, 81.6f, 81.5f, 81.3f, 81.2f, 81.0f, 80.9f,
            80.7f, 80.6f, 80.4f, 80.3f, 80.1f, 80.1f, 79.8f,
        )
        liveThrough(weights, targetDay = 14)

        // The fifteenth morning: the target is crossed and the trophy is earned.
        waitFor("You did it")
        waitFor("80.0 kg", substring = true)
        screenshot("day-14-2026-07-15-finish-you-did-it")
        tap("Keep tracking")

        waitForHome()
        screenshot("day-14-2026-07-15-app-chart-finished")
        shootWidget("day-14-2026-07-15-widget-chart-finished")
        shootPlan("day-14-2026-07-15-plan-finished")

        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertEquals("fifteen mornings, fifteen entries", 15, repo.entries().size)
            assertTrue("the goal was reached", stats.reached)
            assertTrue("and never behind on the last day", !stats.behind)
        }
    }

    /**
     * The same fortnight, the same effort at the start, and a plan that runs out
     * of days: the weights stall around 81 kg while the line keeps falling, the
     * app turns amber on the fifth morning and stays there, and the morning after
     * the target date it says so.
     */
    @Test
    fun fifteenDaysThatRunOutOfTime() {
        val weights = listOf(
            82.0f, 81.7f, 81.5f, 81.4f, 81.3f, 81.3f, 81.2f,
            81.2f, 81.1f, 81.1f, 81.0f, 81.0f, 80.9f, 80.9f,
        )
        liveThrough(weights, targetDay = 13)

        // The deadline morning itself: the fourteenth weigh-in, the plan still
        // running, and a catch-up rate the app has stopped putting a number on. The
        // shared fortnight leaves the last morning to the caller because on the
        // other plan it ends under a trophy; here it is the most extreme picture of
        // the whole run, and it was going unphotographed.
        waitFor("Out of reach")
        screenshot("day-13-2026-07-14-app-chart-deadline")
        shootWidget("day-13-2026-07-14-widget-chart-deadline")
        shootPlan("day-13-2026-07-14-plan-deadline")

        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertTrue("the last day of the plan is behind it", stats.behind)
            assertTrue("but the date has not passed yet", !stats.targetDatePassed)
            assertTrue("and nothing has ended", !stats.missed)
        }

        // The fifteenth morning is the one after the deadline. Nothing is logged
        // and nothing is tapped: opening the app is enough.
        backgroundApp()
        clock.travelTo(day(14))
        foregroundApp()
        // The card that morning: the deadline has gone by and nothing was logged.
        val after = waitForReminder(25_000) { it.actionTitles().isNotEmpty() }.text()
        assertTrue("\"$after\" should say the date has passed", after.contains("target date has passed"))
        assertTrue("\"$after\" should carry what is left", after.contains("0.9 kg to your goal"))
        assertTrue("\"$after\" should name yesterday", after.endsWith("Yesterday you were 80.9 kg."))
        shootTheShade("day-14-2026-07-15-reminder-after-the-deadline")
        waitFor("Time is up")
        waitFor("0.9 kg short of 80.0 kg", substring = true)
        screenshot("day-14-2026-07-15-finish-time-is-up")
        tap("Keep tracking")

        waitFor("Target date passed")
        screenshot("day-14-2026-07-15-app-chart-lapsed")
        shootWidget("day-14-2026-07-15-widget-chart-lapsed")
        shootPlan("day-14-2026-07-15-plan-lapsed")

        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertEquals("fourteen mornings logged, the fifteenth not", 14, repo.entries().size)
            assertTrue("the plan was missed", stats.missed)
            assertTrue("and not reached", !stats.reached)
        }
    }

    // ------------------------------------------------- seven days, lived out

    /**
     * A week, a day at a time, on a plan that works out: 82.0 kg to 81.0 kg in
     * seven days, about 1200 kcal a day, met on the seventh morning. Half the
     * fortnight's length and none of its slack: three of the mornings land within
     * the threshold of the line, where the app says "on plan" rather than putting
     * a word on 0.0 kg.
     */
    @Test
    fun sevenDaysThatReachTheGoal() {
        val weights = listOf(82.0f, 81.8f, 81.7f, 81.5f, 81.4f, 81.2f, 81.1f, 80.9f)
        liveThrough(weights, targetDay = 7, targetKg = 81.0f, every = 3)

        waitFor("You did it")
        waitFor("81.0 kg", substring = true)
        screenshot("day-07-2026-07-08-finish-you-did-it")
        tap("Keep tracking")

        waitForHome()
        screenshot("day-07-2026-07-08-app-chart-finished")
        shootWidget("day-07-2026-07-08-widget-chart-finished")
        shootPlan("day-07-2026-07-08-plan-finished")

        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertEquals("eight mornings, eight entries", 8, repo.entries().size)
            assertTrue("the goal was reached", stats.reached)
            assertTrue("and not behind on the last day", !stats.behind)
        }

        // PLAN/04: the plan does not stop here, it becomes a plan to hold. Three
        // more mornings — under the goal, back over it, under again — because the
        // app used to show the same finished race on all three.
        listOf(
            Triple(8L, "80.9", "0.1 kg under"),
            Triple(9L, "81.3", "0.3 kg over"),
            Triple(10L, "80.8", "0.2 kg under"),
        ).forEach { (offset, weight, expected) ->
            travelAndResume(day(offset))
            tapByDescription("Log weight")
            logWeightViaKeypad(weight)
            waitUntilGone("Log weight")
            waitFor(expected)
            waitFor("Holding")
            assertNotVisible("Time is up")
            screenshot("day-%02d-%s-holding-%s".format(offset, day(offset), expected.replace(" ", "-")))
            shootWidget("day-%02d-%s-widget-holding".format(offset, day(offset)))
        }

        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertTrue("holding is still reached", stats.reached)
            assertTrue("and under the goal on the last of them", stats.overGoalKg < 0)
            assertFalse("so it is not amber", stats.behind)
            assertNull("and there is nothing left to project to", stats.projectedFinish)
        }

        // The morning it went over, §6's colour said so.
        runBlocking {
            val over = PlanMath.stats(repo.plan()!!, repo.entries(), day(9))
            assertTrue("0.3 kg over the goal is amber", over.behind)
            assertTrue(over.overGoal)
        }
    }

    /**
     * The same week with the weights stalling: on plan on the first morning,
     * amber from the second, the energy figure out of reach on the fifth, and
     * the morning after the target date the app says time is up, 0.6 kg short.
     */
    @Test
    fun sevenDaysThatRunOutOfTime() {
        val weights = listOf(82.0f, 81.9f, 81.8f, 81.8f, 81.7f, 81.7f, 81.6f, 81.6f)
        liveThrough(weights, targetDay = 7, targetKg = 81.0f, every = 3)

        // The deadline morning: logged and behind. 0.6 kg in no days is a rate nobody can
        // act on, and it is also what a body moves overnight, so there is no energy line.
        waitFor("0.6 kg behind")
        assertNotVisible("Out of reach")
        assertNotVisible("kcal")
        screenshot("day-07-2026-07-08-app-chart-deadline")
        shootWidget("day-07-2026-07-08-widget-chart-deadline")
        shootPlan("day-07-2026-07-08-plan-deadline")

        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertTrue("the last day of the plan is behind it", stats.behind)
            assertTrue("but the date has not passed yet", !stats.targetDatePassed)
            assertTrue("and nothing has ended", !stats.missed)
        }

        // The morning after: nothing logged, nothing tapped, and the card says so.
        backgroundApp()
        clock.travelTo(day(8))
        foregroundApp()
        val after = waitForReminder(25_000) { it.actionTitles().isNotEmpty() }.text()
        assertEquals(
            "The target date has passed — 0.6 kg to your goal. Yesterday you were 81.6 kg.",
            after,
        )
        shootTheShade("day-08-2026-07-09-reminder-after-the-deadline")
        waitFor("Time is up")
        waitFor("0.6 kg short of 81.0 kg", substring = true)
        screenshot("day-08-2026-07-09-finish-time-is-up")
        tap("Keep tracking")

        waitFor("Target date passed")
        screenshot("day-08-2026-07-09-app-chart-lapsed")
        shootWidget("day-08-2026-07-09-widget-chart-lapsed")
        shootPlan("day-08-2026-07-09-plan-lapsed")

        runBlocking {
            val stats = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())
            assertEquals("eight mornings logged, the ninth not", 8, repo.entries().size)
            assertTrue("the plan was missed", stats.missed)
            assertTrue("and not reached", !stats.reached)
        }
    }

    /**
     * The shared fortnight: seed only the first morning, put a chart widget on the
     * launcher, then live each day — move the clock on, open the app, weigh in,
     * and photograph what the day looks like. Leaves the app open on the last day
     * given, so the caller can go on to whatever that day ends in.
     */
    private fun liveThrough(
        weights: List<Float>,
        targetDay: Int,
        targetKg: Float = 80.0f,
        /** Every how many mornings the launcher and the Plan screen are photographed. */
        every: Int = 5,
    ) {
        grantReminders()
        clock.travelTo(day(0))
        resetApp(seed = false)
        runBlocking {
            repo.savePlan(
                Plan(
                    startDate = PLAN_START,
                    startKg = weights.first(),
                    targetKg = targetKg,
                    mode = PlanMode.BY_DATE,
                    targetDate = day(targetDay.toLong()),
                    ratePerWeek = null,
                )
            )
            repo.saveManualEntry(PLAN_START, weights.first())
            // The reminder is on, at its default 08:00. The card is the first thing
            // most people read each morning, so the fortnight reads it too: each
            // day arrives at 09:00, the alarm is overdue and posts on arrival.
            repo.updateSettings { it.copy(onboardingComplete = true, reminderEnabled = true) }
            // §8: the widgets are the paid feature, and this scenario is about
            // reading the plan from the launcher.
            repo.setUnlocked(true)
            Reminder.rescheduleNow(app)
        }

        // An empty launcher, so the widget lands on the page Home returns to.
        emptyLauncher()

        // By intent: this scenario leaves and re-enters the app fifteen times, and
        // ActivityScenario cannot follow an activity through that (E2eTestBase).
        startAppByIntent()
        openWidgetGallery()
        placeWidget("CHART")
        // And the 4x4 under it: the one widget that prints the plan's own figures —
        // left, per day, finish — beside its chart, and the one never watched a day
        // at a time before.
        startAppByIntent()
        openWidgetGallery()
        placeWidget("BIG")
        foregroundApp()
        tapTab("Home")

        waitFor("Today's target")
        screenshot("day-00-${day(0)}-app-chart")
        shootWidget("day-00-${day(0)}-widget-chart")

        for (d in 1 until weights.size) {
            travelAndResume(day(d.toLong()))
            // The morning's card, before the weigh-in.
            assertMorningCard(d, yesterdayKg = weights[d - 1])
            if (d == 1 || d == 3 || d % every == 0 || d == weights.lastIndex) {
                shootTheShade("day-%02d-%s-reminder".format(d, day(d.toLong())))
            }
            tapByDescription("Log weight")
            logWeightViaKeypad(Units.format(weights[d], WeightUnit.KG))
            // Gone before anything is photographed. The weight alone was satisfied
            // by the keypad's own display, and two of the mornings were photographed
            // with the sheet still up.
            waitUntilGone("Log weight")
            waitFor(Units.format(weights[d], WeightUnit.KG), substring = true)
            // A weigh-in clears the card that asked for it.
            pollUntil { reminder() == null }
            // The last morning is the caller's to photograph: on a plan that gets
            // there, the trophy is already over the chart by now.
            if (d < weights.lastIndex) {
                // The toast is the proof that the save and the widget redraw behind
                // it have both finished. An ending suppresses it, which is the other
                // reason the last morning is left to the caller.
                waitFor("Logged ${Units.format(weights[d], WeightUnit.KG)} kg", substring = true)
                screenshot("day-%02d-%s-app-chart".format(d, day(d.toLong())))
                if (d % every == 0) {
                    shootWidget("day-%02d-%s-widget-chart".format(d, day(d.toLong())))
                    shootPlan("day-%02d-%s-plan".format(d, day(d.toLong())))
                }
            }
        }
    }

    /**
     * The card the morning opens with, before the weigh-in: yesterday's weight by
     * name, and today's margin against the plan line measured from it — or, within
     * the threshold that decides "behind", no margin at all. The figure is the
     * app's own arithmetic (PlanTimelineTest and the expected table pin that); the
     * sentence around it is spelled out here.
     */
    private fun assertMorningCard(d: Int, yesterdayKg: Float) {
        val card = waitForReminder(25_000) { it.actionTitles().isNotEmpty() }
        assertEquals("day $d: the morning's card", "Morning weigh-in", card.title())
        val stats = runBlocking { PlanMath.stats(repo.plan()!!, repo.entries(), day(d.toLong())) }
        // PLAN/02: this is the card *before* the weigh-in, off yesterday's reading,
        // so it states today's target and passes no verdict. It used to carry one —
        // and on these arcs, at 0.14 kg a day, that verdict was "behind" on every
        // morning of a week walked exactly down the line.
        val target = "Today's target is ${Units.format(stats.planKgToday, WeightUnit.KG)} kg."
        val yesterday = "Yesterday you were ${Units.format(yesterdayKg, WeightUnit.KG)} kg."
        assertEquals("day $d", "$target $yesterday", card.text())
    }

    /** The Plan tab, photographed, and Home again. */
    private fun shootPlan(name: String) {
        tapTab("Plan")
        waitFor("Target")
        screenshot(name)
        tapTab("Home")
        waitForHome()
    }

    /**
     * The launcher's own copy of the chart, with the app out of the way. The
     * widget is the only thing on a cleared launcher, so Home returns to it; the
     * wait is for the widget's own rendered words rather than a blind sleep.
     */
    private fun shootWidget(name: String) {
        val today = LocalDate.now()
        val weight = runBlocking { repo.entries() }.last { it.date <= today }.kg
        device.pressHome()
        SystemClock.sleep(2_000)
        // The weight and not the goal: which of the two widgets is on the page that Home
        // returns to is the launcher's choice, and the 4x4 writes its goal into the picture.
        pollUntil(timeoutMs = 30_000, intervalMs = 1_000) {
            device.wait(Until.hasObject(By.textStartsWith(Units.format(weight, WeightUnit.KG))), 10_000) == true
        }
        screenshot(name)
        foregroundApp()
        compose.waitForIdle()
    }

    // ------------------------------------------------------------------ fixtures

    /**
     * A plan short enough that its whole life fits in a few clock jumps: ten days
     * from 82.0 kg to 80.0 kg, with a weigh-in two days before the end that leaves
     * it a kilogram short. Written straight to the repository, because what is
     * under test here is the calendar rather than the flow that creates a plan.
     */
    private fun seedShortPlan() = runBlocking {
        repo.savePlan(
            Plan(
                startDate = PLAN_START,
                startKg = 82.0f,
                targetKg = 80.0f,
                mode = PlanMode.BY_DATE,
                targetDate = day(10),
                ratePerWeek = null,
            )
        )
        repo.saveManualEntry(PLAN_START, 82.0f)
        repo.saveManualEntry(day(8), 81.0f)
        repo.updateSettings { it.copy(onboardingComplete = true) }
    }

    /** What the chart says it is showing, and where today falls inside it. */
    private data class ChartFrame(
        val from: LocalDate,
        val to: LocalDate,
        val today: LocalDate?,
        /** What the colour is saying, which is the half of the drawing a reader gets. */
        val verdict: String,
    )

    private fun chartFrame(): ChartFrame {
        val description = compose.onNodeWithTag("chart")
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription].first().toString()
        val dates = Regex("""\d{4}-\d{2}-\d{2}""").findAll(description).toList()
        check(dates.size >= 2) { "unexpected chart description: $description" }
        val days = dates.map { LocalDate.parse(it.value) }
        // Everything past the last date, which is the verdict and may itself hold a
        // comma ("target date passed, 4.2 kg to go").
        val verdict = description.substring(dates.last().range.last + 1).removePrefix(", ")
        return ChartFrame(days[0], days[1], days.getOrNull(2), verdict)
    }

    // ------------------------------------------------------------------ helpers

    /** Home's three verdicts: the plan's weight for today, the margin, and the chip. */
    private fun assertHome(target: String, verdict: String, chip: String) {
        waitFor(verdict)
        waitFor(chip)
        waitFor(target)
    }

    private fun assertPlan(lost: String, left: String, perDay: String, pace: String) {
        waitFor("Lost so far")
        waitFor(lost)
        waitFor(left)
        waitFor(perDay)
        waitFor(pace)
    }

    /**
     * The day changing under an app that is sitting in the background — which is
     * what actually happens overnight — and the user opening it again in the
     * morning.
     */
    private fun travelAndResume(date: LocalDate) {
        backgroundApp()
        clock.travelTo(date)
        foregroundApp()
        // The app comes back on the tab it left on, and every verdict below is
        // Home's.
        tapTab("Home")
    }

    // ---- the reminder ----

    /**
     * Wake up on [date] and wait for that morning's reminder to arrive by itself.
     *
     * The clock stops at 07:55 first and the shade is emptied there, so that the
     * notification which turns up afterwards can only be the one the alarm posted
     * on crossing 08:00 — the test never sends anything itself.
     *
     * Emptying it is not tidiness. Skipping a stretch of days leaves an alarm
     * overdue by however long the jump was, and AlarmManager delivers it on
     * arrival; that catch-up is section 9 working as designed, but it is not the
     * firing under test. Waiting for the chain to settle on this morning's alarm
     * proves the catch-up has already run, and the quiet moment after the shade is
     * cleared proves nothing is still in flight.
     */
    private fun awaitReminderOn(date: LocalDate): StatusBarNotification {
        // Whether the jump goes past the alarm that is armed now. If so, arrival is
        // a storm: the overdue alarm fires and posts a catch-up card, and the
        // overdue midnight refresh fires with it — from DayChange's own alarm and
        // again from the hourly worker — and rebuilds whatever card is showing
        // once the widgets are redrawn, a second or two later. The receiver
        // re-arms *before* it posts ("tomorrow first"), so the chain reads as
        // today's while all of that is still in flight. Clearing the shade once at
        // that moment left a rebuild to land inside the window below that must
        // stay empty — the scenario's second way to fail, beside the stall
        // CLAUDE.md describes. So the storm is waited out: the shade is cleared
        // until it stays clear, and only then is the window asserted. Cleared on
        // every pass, not once — a card only ever leaves the shade by being
        // dismissed, so a rebuild that lands after a single dismissal would sit
        // there for good and a wait for it to leave on its own never ends.
        val overdue = armedDailyAlarm()?.isBefore(LocalDateTime.of(date, BEFORE_REMINDER)) == true
        clock.travelTo(date, BEFORE_REMINDER)
        pollUntil { armedDailyAlarm() == LocalDateTime.of(date, REMINDER_AT) }
        if (overdue) pollUntil(timeoutMs = 15_000, intervalMs = 250) { reminder() != null }
        emptyTheShade()
        assertNull("nothing may be posted before ${date}T$REMINDER_AT", reminder())

        clock.travelTo(date, AFTER_REMINDER)
        var posted: StatusBarNotification? = null
        pollUntil(timeoutMs = 30_000, intervalMs = 500) {
            posted = reminder()?.takeIf { it.actionTitles().isNotEmpty() }
            posted != null
        }
        return posted!!
    }

    /** Clears the card until it stays away: a rebuild may still be on its way. */
    private fun emptyTheShade() {
        val settleBy = SystemClock.uptimeMillis() + 20_000
        do {
            Reminder.dismiss(app)
            SystemClock.sleep(2_000)
        } while (reminder() != null && SystemClock.uptimeMillis() < settleBy)
    }

    private fun armedDailyAlarm(): LocalDateTime? = dailyAlarm()?.at

    /** The alarm-side mirror's record of the last trigger that really landed. */
    private fun delivered(): LocalDateTime? =
        app.getSharedPreferences("reminder", android.content.Context.MODE_PRIVATE)
            .getLong("delivered_at", -1L)
            .takeIf { it > 0 }
            ?.let { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDateTime() }

    // ---- the launcher's own pixels ----

    /**
     * How much of the launcher is painted in each of §6's two status colours.
     *
     * A screenshot in the report shows a reader that the widgets turned amber; this
     * is how the test sees it. Both counts come from the top of the screen, above
     * the dock and the search bar, so the wallpaper and the app icons — which carry
     * plenty of yellows of their own — cannot be mistaken for a status colour.
     */
    /**
     * Photographs the launcher until it shows [what], so nothing has to sleep
     * blind. It never touches the launcher, only looks at it: a press of Home
     * scrolls back to the default page, and the widgets are not on it.
     *
     * The condition has to describe the whole launcher, both colours at once.
     * Asking only "is any of it amber yet" passed on the frame where the ring had
     * repainted and the bar had not, and the green half of that frame then failed
     * the assertion that followed.
     */
    private fun awaitLauncher(what: String, settled: (StatusPixels) -> Boolean): StatusPixels {
        var last = StatusPixels(0, 0)
        try {
            pollUntil(timeoutMs = 40_000, intervalMs = 1_500) {
                last = statusPixels()
                settled(last)
            }
        } catch (timeout: IllegalStateException) {
            throw IllegalStateException("the launcher never showed $what; last read $last", timeout)
        }
        return last
    }

}
