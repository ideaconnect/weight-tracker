package tech.idct.weighttracker.e2e

import android.os.SystemClock
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.work.WorkManager
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.repo.ThemePrefs
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanState
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.Tone
import tech.idct.weighttracker.work.HealthSyncWorker
import tech.idct.weighttracker.work.Reminder
import java.time.LocalDate

/** Logging, the plan verdicts, and the finish line. */
class TrackingTest : E2eTestBase() {

    @Test
    fun manualEntry() {
        resetApp(seed = false)
        launchApp()
        waitFor("Log first weight")
        screenshot("day-one")

        tap("Log first weight")
        logWeightViaKeypad("82.4")
        waitFor("82.4", substring = true)
        // "The chart starts drawing itself. One number is enough to begin."
        waitFor("No goal yet")
        compose.onNodeWithTag("chart").assertExists()
        screenshot("first-entry")

        // The widgets are not mentioned to somebody who has none.
        waitFor("Logged 82.4 kg")

        // Same day, new number: one entry per day, replaced not appended, and the sheet says so.
        tapByDescription("Log weight")
        waitFor("Today is 82.4 kg. Saving replaces it.")
        logWeightViaKeypad("82.1")
        waitFor("Logged 82.1 kg")
        runBlocking {
            val entries = repo.entries()
            assertEquals(1, entries.size)
            assertEquals(82.1f, entries.single().kg, 0.001f)
            assertEquals(LocalDate.now(), entries.single().date)
        }
        screenshot("same-day-replaced")
    }

    /** §13: the wipe keeps the purchase and does not restart onboarding. */
    @Test
    fun deleteAllData() {
        resetApp(seed = true, unlock = true, reminder = true)
        runBlocking { repo.updateSettings { it.copy(theme = ThemeChoice.DARK) } }
        ThemePrefs.write(app, ThemeChoice.DARK)
        HealthSyncWorker.enable(app)
        pollUntil { pendingAlarm(Reminder.ACTION_SHOW) && backgroundSyncWaits() }
        launchApp()
        waitFor("79.2", substring = true)
        tapTab("Settings")
        tap("Delete all data")
        waitFor("Delete every entry and your plan?")
        waitFor("removed from this phone and cannot be recovered", substring = true)
        screenshot("confirm-wipe")
        tap("Keep my data")
        waitUntilGone("Delete every entry and your plan?")
        assertTrue("nothing was deleted", runBlocking { repo.entries().isNotEmpty() && repo.plan() != null })
        tap("Delete all data")
        tap("Delete everything")

        waitFor("All data deleted")
        tapTab("Home")
        waitFor("Log first weight")
        screenshot("day-one-again")
        assertEquals(0, runBlocking { repo.entries().size })
        // Onboarding is not a setting: it must not come back after a wipe.
        assertTrue(runBlocking { repo.settings().onboardingComplete })
        // §13 keeps the purchase.
        assertTrue(runBlocking { repo.isUnlocked() })
        // Nothing goes on for somebody who has no data here: no reminder tomorrow, no sync,
        // and no launch window in a colour that is not chosen any more.
        pollUntil { !pendingAlarm(Reminder.ACTION_SHOW) }
        pollUntil { !backgroundSyncWaits() }
        assertEquals(ThemeChoice.SYSTEM, ThemePrefs.read(app))
    }

    private fun backgroundSyncWaits(): Boolean = runBlocking {
        WorkManager.getInstance(app).getWorkInfosForUniqueWorkFlow("health-sync").first()
            .any { !it.state.isFinished }
    }

    @Test
    fun onTrack() {
        resetApp(seed = true)
        launchApp()
        waitFor("ahead", substring = true)
        screenshot("on-track-home")
        tapTab("Plan")
        waitFor("Lost so far")
        screenshot("on-track-plan")
    }

    @Test
    fun behind() {
        resetApp(seed = true, behind = true)
        launchApp()
        waitFor("behind", substring = true)
        // A good week is green on a plan that is behind: the figure is about the week.
        val stats = runBlocking { stats() }
        assertEquals("the fixture's week", Tone.GOOD, Format.weekTone(stats, WeightUnit.KG))
        assertEquals(colours.onTrack, colourOf(Format.weekChange(stats, WeightUnit.KG)))
        assertEquals(colours.behind, colourOf(Format.aheadLine(stats, WeightUnit.KG)))
        // The readings, their band and the mark on today, and nothing left in the other colour.
        val chart = compose.onNodeWithTag("chart").captureToImage().toPixelMap()
        val drawn = (0 until chart.height).flatMap { y -> (0 until chart.width).map { x -> chart[x, y] } }
        val under = drawn.groupingBy { it }.eachCount().maxBy { it.value }.key
        listOf(1f to "the readings", 0.8f to "the mark on today", 0.09f to "the band").forEach { (alpha, what) ->
            fun count(status: Color) = status.copy(alpha = alpha).compositeOver(under).let { ink ->
                drawn.count { abs(it.red - ink.red) + abs(it.green - ink.green) + abs(it.blue - ink.blue) < 0.012f }
            }
            assertTrue("$what in amber: ${count(colours.behind)} px", count(colours.behind) > 200)
            assertEquals("$what in green", 0, count(colours.onTrack))
        }
        screenshot("behind-home")
        tapTab("Plan")
        waitFor("Left to go")
        screenshot("behind-plan")
    }

    /**
     * §3: a plan is pinned to the weight the user is at on the day they set it, so
     * it cannot be started until today has one. With nothing logged, saving the
     * goal asks — and what the user answers becomes both the plan's origin and the
     * chart's first reading.
     */
    @Test
    fun startingAPlanAsksForTodaysWeight() {
        resetApp(seed = false)
        launchApp()
        waitFor("Set a goal")
        tap("Set a goal")
        waitFor("Target weight")
        waitFor("Starts today. You will be asked what you weigh.")
        screenshot("goal-with-nothing-logged")

        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        screenshot("asked-for-todays-weight")
        // The stepper opens at the fallback and moves in tenths.
        tap("+1.0")
        tap("Start from", substring = true)

        waitFor("Lost so far")
        runBlocking {
            val entries = repo.entries()
            assertEquals("the answer became today's entry", 1, entries.size)
            assertEquals(LocalDate.now(), entries.single().date)
            assertEquals(81.0f, entries.single().kg, 0.001f)
            val plan = repo.plan()!!
            assertEquals("and the plan's origin", LocalDate.now(), plan.startDate)
            assertEquals(81.0f, plan.startKg, 0.001f)
        }
        screenshot("plan-started-from-today")
    }

    /**
     * Weighed on the other side of the goal, the plan runs the other way. The dialog names the
     * plan it is now, as long as it is that one, and starts it: refused, somebody back over an
     * old goal had no way on.
     */
    @Test
    fun aPlanThatTurnsRoundSaysSo() {
        resetApp(seed = false)
        runBlocking {
            repo.saveManualEntry(LocalDate.now().minusDays(30), 80f)
        }
        launchApp()
        tapTab("Plan")
        tap("Set a goal")
        waitFor("Target weight")
        tapInScroll("Start this plan") // from 80.0, the goal opens at 75.0
        waitFor("What do you weigh today?")
        repeat(6) { tap("−1.0") }
        waitFor("Your goal is 75.0 kg, so from 74.0 kg this is a plan to gain 1.0 kg.")
        screenshot("a-plan-to-gain-now")
        // At the goal there is no plan, and past it again it is the one that was drawn up.
        tap("+1.0")
        waitFor("Target is the same as your starting weight.")
        tap("+1.0")
        waitFor("Start from 76.0 kg")
        assertNotVisible("Your goal is 75.0 kg")
        repeat(2) { tap("−1.0") }
        tap("Start a plan to gain 1.0 kg")
        waitFor("Left to go")
        runBlocking {
            assertEquals(74.0f, repo.plan()!!.startKg, 0.001f)
            assertEquals(75.0f, repo.plan()!!.targetKg, 0.001f)
        }
        screenshot("the-plan-to-gain-runs")
    }

    /** Once at the goal exactly, back over it now, and the same goal again. */
    @Test
    fun theSameGoalCanBeSetFromTheWeightItWasLeftAt() {
        resetApp(seed = false)
        val left = LocalDate.now().minusDays(30)
        runBlocking {
            repo.saveManualEntry(left, 75f)
            repo.savePlan(
                Plan(left.minusDays(60), 80f, 75f, PlanMode.BY_DATE, left, null)
            )
            // The trophy was shown when it was reached.
            repo.updateSettings { it.copy(celebratedPlanKey = "${left.minusDays(60)}|75.0|BY_DATE") }
        }
        launchApp()
        tapTab("Plan")
        tap("New plan")
        waitFor("A new plan")
        // Reached, it offers the goal after it. The old one is a few taps away.
        waitFor("73.0")
        repeat(4) { tapByDescription("Raise by 0.5") }
        waitFor("75.0")
        assertNotVisible("0.00")
        screenshot("the-goal-is-the-last-weight")
        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        repeat(2) { tap("+1.0") }
        tap("+0.5")
        waitFor("A plan to lose 2.5 kg by ", substring = true)
        tap("Start from 77.5 kg")
        waitFor("Left to go")
        assertEquals(77.5f, runBlocking { repo.plan()!!.startKg }, 0.001f)
    }

    /**
     * The same gate over a weight Health Connect supplied: it is offered for
     * confirmation, never taken, because a synced record may be this morning's
     * scale reading or another app echoing a figure from weeks ago.
     */
    @Test
    fun aSyncedWeightIsConfirmedBeforeItBecomesAPlansOrigin() {
        // Only a synced reading for today, and no plan: exactly the state a
        // background sync leaves behind before anybody has set a goal.
        resetApp(seed = false)
        runBlocking {
            repo.mergeHealthConnectEntries(
                listOf(
                    WeightEntry(LocalDate.now(), 79.2f, EntrySource.HEALTH_CONNECT, recordedAt = 1L)
                )
            )
        }
        launchApp()
        tapTab("Plan")
        tap("Set a goal")
        waitFor("Target weight")
        tapInScroll("Start this plan")

        waitFor("What do you weigh today?")
        waitFor("Health Connect has 79.2 kg for today", substring = true)
        screenshot("synced-weight-offered")
        tap("Start from 79.2 kg")

        waitFor("Lost so far")
        runBlocking {
            val entry = repo.entry(LocalDate.now())!!
            assertEquals("confirming makes it the user's own entry", EntrySource.MANUAL, entry.source)
            assertEquals(79.2f, repo.plan()!!.startKg, 0.001f)
        }
        screenshot("plan-started-from-synced-weight")
    }

    /**
     * §13's other ending: the target date goes by with the goal not reached. The
     * app says so once, with a calendar struck out rather than a scolding, and
     * offers the same goal on a schedule that starts today.
     */
    @Test
    fun missedPlan() {
        resetApp(seed = true, missed = true)
        launchApp()
        waitFor("Time is up")
        assertFigures("STARTED AT" to "82.4", "LOST" to "6.7", "STILL TO GO" to "0.7")
        screenshot("time-is-up")
        runBlocking { repo.updateSettings { it.copy(unit = WeightUnit.LB) } }
        waitFor("165.3 lb", substring = true)
        assertFigures("STARTED AT" to "181.7", "LOST" to "14.8", "STILL TO GO" to "1.5")
        runBlocking { repo.updateSettings { it.copy(unit = WeightUnit.KG) } }

        val target = runBlocking { repo.plan()!!.targetKg }
        assertEquals(75.0f, target, 0.001f)
        val suggested = runBlocking { PlanMath.suggest(stats()).plan }

        compose.onNodeWithTag("missed-new-plan").performClick()
        waitFor("A new plan")
        // The original goal is carried over, and the start begins again from today, at a
        // pace worked out from what is left: weeks for 0.7 kg, not two months.
        waitFor(suggested.targetDate!!.format(Format.isoDate), substring = true)
        waitFor("A plan to lose 0.7 kg. Starts today, from the 75.7 kg you logged.")
        screenshot("new-plan-for-the-same-goal")
        tapInScroll("Start this plan")

        waitFor("Lost so far")
        runBlocking {
            val plan = repo.plan()!!
            assertEquals("the same goal", 75.0f, plan.targetKg, 0.001f)
            assertEquals("a schedule that starts today", LocalDate.now(), plan.startDate)
            assertEquals("to the date suggested", suggested.targetDate, plan.targetDate)
            assertEquals(
                "from today's weight, not the old plan's",
                repo.entry(LocalDate.now())!!.kg,
                plan.startKg,
                0.001f,
            )
        }
        screenshot("restarted-plan")

        // Once: the ending does not replay on the next launch.
        launchApp()
        waitFor("Today's target")
        assertNotVisible("Time is up")
    }

    /** Dismissing the ending leaves the way forward on Home and on the Plan screen. */
    @Test
    fun aMissedPlanKeepsItsWayForward() {
        resetApp(seed = true, missed = true)
        launchApp()
        waitFor("Time is up")
        tap("Keep tracking")

        waitFor("Target date passed")
        waitFor("New plan for 75.0 kg")
        // What is left, and not a target for a today the plan does not have.
        waitFor("To the goal")
        assertNotVisible("Today's target")
        screenshot("missed-card-on-home")
        tapTab("Plan")
        waitFor("Target date passed")
        screenshot("missed-card-on-plan")
    }

    /**
     * A plan lost for a week stops. The plan to start instead stands where the chart
     * was, on Home and on the Plan screen, and taking it is one tap: the chart comes
     * back on the same screen, drawn over the new plan.
     */
    @Test
    fun aStoppedPlanMakesWayForTheNextOne() {
        resetApp(seed = true, stopped = true)
        launchApp()
        waitForHome()
        waitFor("Suggested plan")
        waitFor("0.25 kg a week from 81.3 kg, gentler than before.")
        compose.onNodeWithTag("chart").assertDoesNotExist()
        waitFor("To the goal")
        assertNotVisible("Today's target")
        screenshot("stopped-home")

        tapTab("Plan")
        waitFor("Suggested plan")
        waitFor("New plan")
        screenshot("stopped-plan")

        // The editor opens on the suggestion and not on the plan that failed.
        val suggested = runBlocking { stats().suggestion!!.plan }
        tapInScroll("Change it")
        waitFor("A new plan")
        waitFor(suggested.targetDate!!.format(Format.isoDate), substring = true)
        screenshot("stopped-change-it")
        device.pressBack()
        compose.waitForIdle()

        // The gallery previews the plan that would run, not the one nobody follows.
        tapTab("Settings")
        tapInScroll("Widgets", substring = true)
        waitFor("These show the suggested one.", substring = true)
        galleryPictures()
        screenshot("stopped-gallery")

        tapTab("Home")
        tapInScroll("Start this plan")
        waitUntilGone("Suggested plan")
        compose.onNodeWithTag("chart").assertExists()
        waitFor("Starts from today")
        runBlocking {
            assertEquals("the plan that was offered is the plan that runs", suggested, repo.plan())
            assertEquals(PlanState.RUNNING, stats().state)
        }
        screenshot("stopped-new-plan-running")
    }

    /** And it is not final: a weight back inside the band picks the old plan up again. */
    @Test
    fun aWeightBackInTheBandResumesAStoppedPlan() {
        resetApp(seed = true, stopped = true)
        launchApp()
        waitFor("Suggested plan")
        tapByDescription("Log weight")
        logWeightViaKeypad("79.9")
        waitUntilGone("Suggested plan")
        waitFor("0.3 kg behind")
        compose.onNodeWithTag("chart").assertExists()
        screenshot("stopped-resumed")
    }

    private suspend fun stats() = PlanMath.stats(repo.plan()!!, repo.entries(), LocalDate.now())

    /**
     * An edit keeps the plan's first day, and a much lower goal is one the last weeks
     * were never on course for: saved as an edit, the plan would stop on the spot. The
     * editor says so and starts it today instead. And a second weigh-in on that first
     * day moves the start only to where the plan could have started.
     */
    @Test
    fun aGoalTooFarForAnEditStartsAgainFromToday() {
        resetApp(seed = true)
        launchApp()
        waitFor("79.2", substring = true)
        val today = LocalDate.now()

        tapTab("Plan")
        tap("Edit")
        waitFor("Your goal")
        // Twenty taps of the 0.5 stepper: 75.0 becomes 65.0.
        repeat(20) { tap("−") }
        waitFor("this plan would already be over, so it starts again from today.", substring = true)
        screenshot("plan-edit-starts-again")
        tapInScroll("Start this plan")
        waitFor("Lost so far")
        runBlocking {
            val plan = repo.plan()!!
            assertEquals(today, plan.startDate)
            assertEquals(79.2f, plan.startKg, 0.001f)
            assertEquals(65.0f, plan.targetKg, 0.001f)
        }

        // A second reading the same morning is the better baseline, and moves it.
        tapByDescription("Log weight")
        logWeightViaKeypad("79.0")
        pollUntil { runBlocking { repo.plan()!!.startKg == 79.0f } }
        // One already past the goal is not a baseline: the goal has been met.
        tapByDescription("Log weight")
        logWeightViaKeypad("64.8")
        waitFor("You did it", substring = true)
        runBlocking { assertEquals("still a plan to lose", 79.0f, repo.plan()!!.startKg, 0.001f) }
        screenshot("plan-edit-reached-on-day-one")
    }

    /**
     * §3 pins startDate and startKg when the plan is created, so *editing* a plan
     * leaves both alone and asks nothing: the start-weight gate is for a plan that
     * is being started, not for one that is already running.
     */
    @Test
    fun editingAPlanKeepsItsOriginAndAsksNothing() {
        resetApp(seed = true)
        launchApp()
        waitFor("79.2", substring = true)
        val before = runBlocking { repo.plan()!! }

        tapTab("Plan")
        tap("Edit")
        waitFor("Your goal")
        waitFor("Starting from 82.4 kg on ${before.startDate}", substring = true)
        // Two taps of the 0.5 stepper: 75.0 becomes 74.0.
        tap("−")
        tap("−")
        assertNotVisible("What do you weigh today?")
        tapInScroll("Save plan")

        waitFor("Lost so far")
        runBlocking {
            val after = repo.plan()!!
            assertEquals("the goal moved", 74.0f, after.targetKg, 0.001f)
            assertEquals("the origin did not", before.startDate, after.startDate)
            assertEquals(before.startKg, after.startKg, 0.001f)
        }
        screenshot("plan-edited")
    }

    /**
     * PLAN/03: a plan is graded while it can still be changed.
     *
     * The app used to accept a one-kilo week without comment and only speak up on
     * day five, when the *catch-up* rate had run past what it will put a number on.
     * The plan's own rate says the same thing on the morning it is drawn, so the
     * editor says it there: nothing for a steady pace beyond the figure, a plain
     * amber sentence for a steep one, and a refusal — with the soonest date that
     * would work — for one nobody could keep.
     */
    @Test
    fun aPlanIsGradedWhileItCanStillBeChanged() {
        resetApp(seed = true)
        launchApp()
        waitFor("79.2", substring = true)

        tapTab("Plan")
        tap("Edit")
        waitFor("Your goal")
        // §5's own worked example: 7.4 kg over 152 days. Nothing to warn about, and
        // the figure is the plan's own rate rather than Home's catch-up one.
        waitFor("a steady pace", substring = true)
        waitFor("0.04 kg per day from today")
        waitFor("The plan line runs at 0.34 kg a week", substring = true)
        screenshot("plan-draft-steady")

        // From 82.4 and now at 79.2, a goal of 79.5 is met: no rate from today, and none of nought.
        repeat(9) { tap("+") }
        waitFor("Goal reached")
        listOf("per day from today", "per week from today", "kcal").forEach(::assertNotVisible)
        screenshot("plan-draft-goal-met")
        tapInScroll("At a pace")
        waitFor("Goal reached")
        tapInScroll("By a date")
        repeat(9) { tap("−") }
        waitFor("a steady pace", substring = true)

        // Down to a pace more than most guidance suggests, one 0.5 kg step at a time.
        repeat(26) { tap("−") }
        waitFor("more than most guidance suggests", substring = true)
        assertNotVisible("Out of reach")
        screenshot("plan-draft-steep")

        // And past what the app will put a number on at all.
        repeat(36) { tap("−") }
        waitFor("Out of reach", substring = true)
        waitFor("The soonest date that would work is", substring = true)
        screenshot("plan-draft-out-of-reach")

        val said = compose.onNode(hasText("Out of reach", substring = true))
            .fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        assertTrue("$said is read as symbols", said.none(Speech::readsAsSymbols))

        // So far below the plan's own line that it would start again from today, which
        // is what the button says. Refused: the button is there and does nothing, and the plan is untouched.
        val before = runBlocking { repo.plan()!! }
        tapInScroll("Start this plan")
        runBlocking {
            assertEquals("the plan was not changed", before.targetKg, repo.plan()!!.targetKg, 0.001f)
        }

        // Back inside the threshold, and it saves.
        repeat(36) { tap("+") }
        assertNotVisible("Out of reach")
        tapInScroll("Start this plan")
        waitFor("Lost so far")
        runBlocking {
            assertTrue("the steep plan saved", repo.plan()!!.targetKg < before.targetKg)
        }
        screenshot("plan-draft-steep-saved")
    }

    @Test
    fun finishPlan() {
        resetApp(seed = true)
        launchApp()
        waitFor("79.2", substring = true)
        screenshot("almost-there")

        tapByDescription("Log weight")
        logWeightViaKeypad("75.0")
        waitFor("You did it")
        // The message about the weight would lie on the button.
        val until = SystemClock.uptimeMillis() + 3_000
        while (SystemClock.uptimeMillis() < until) assertNotVisible("Logged")
        assertFigures("STARTED AT" to "82.4", "NOW" to "75.0", "DAYS" to "57")
        screenshot("trophy")

        tap("Keep tracking")
        waitFor("75.0", substring = true)
        screenshot("after-celebration")
    }

    /**
     * The goal was met on day 57 by a reading that came in with a sync, and nobody opened
     * the app until ten days later. The trophy counts to the day it was met. In pounds,
     * and on to the next goal from the trophy's own button.
     */
    @Test
    fun theTrophyCountsToTheDayTheGoalWasMet() {
        resetApp(seed = false)
        val today = LocalDate.now()
        savePlan(startKg = 82.4f, targetKg = 75f, startedDaysAgo = 67)
        runBlocking {
            repo.saveManualEntry(today.minusDays(67), 82.4f)
            repo.mergeHealthConnectEntries(
                listOf(WeightEntry(today.minusDays(10), 75f, EntrySource.HEALTH_CONNECT, recordedAt = 1L))
            )
            repo.updateSettings { it.copy(unit = WeightUnit.LB) }
        }
        launchApp()
        waitFor("You did it")
        waitFor("165.3 lb", substring = true)
        assertFigures("STARTED AT" to "181.7", "NOW" to "165.3", "DAYS" to "57")
        screenshot("trophy-in-pounds")

        compose.onNodeWithTag("success-new-goal").performClick()
        waitFor("A new plan")
        assertNotVisible("You did it")
        // 5 lb further, on a half: 75.0 kg is 165.3 lb.
        waitFor("160.5")
        screenshot("the-next-goal")
        assertEquals("shown once", runBlocking { repo.plan()!!.key }, runBlocking { repo.settings().celebratedPlanKey })
    }

    /**
     * Somebody else on the scale: 62.0 kg meets the goal, the trophy is closed and the day
     * is corrected. The plan runs on, so its real finish is still to be celebrated.
     */
    @Test
    fun aFinishThatWasTakenBackIsCelebratedWhenItComes() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        tapByDescription("Log weight")
        logWeightViaKeypad("62.0")
        waitFor("You did it")
        tap("Keep tracking")
        waitFor("Holding")

        tapByDescription("Log weight")
        logWeightViaKeypad("79.2")
        waitFor("0.4 kg ahead")
        assertNotVisible("You did it")
        screenshot("running-again")

        tapByDescription("Log weight")
        logWeightViaKeypad("75.0")
        waitFor("You did it")
        assertFigures("NOW" to "75.0")
        screenshot("the-real-finish")
        tap("Keep tracking")
        waitFor("Holding")

        // Deleting the day takes it back too, and so does a sync that finds an earlier
        // reading for a day it had filled.
        runBlocking {
            val today = LocalDate.now()
            fun fromScale(kg: Float, on: LocalDate = today) =
                listOf(WeightEntry(on, kg, EntrySource.HEALTH_CONNECT, recordedAt = 1L))
            val key = repo.plan()!!.key
            assertEquals(key, repo.settings().celebratedPlanKey)
            repo.deleteEntry(today)
            assertEquals("deleted", null, repo.settings().celebratedPlanKey)

            resetApp(seed = true, syncedToday = true)
            repo.mergeHealthConnectEntries(fromScale(74.8f))
            repo.updateSettings { it.copy(celebratedPlanKey = key) }
            repo.mergeHealthConnectEntries(fromScale(74.9f))
            assertEquals("still reached", key, repo.settings().celebratedPlanKey)
            repo.mergeHealthConnectEntries(fromScale(79.2f))
            assertEquals("synced over", null, repo.settings().celebratedPlanKey)

            // A phone that has just started can have its clock behind the day of the finish.
            repo.mergeHealthConnectEntries(fromScale(74.8f, on = today.plusDays(1)))
            repo.updateSettings { it.copy(celebratedPlanKey = key) }
            repo.mergeHealthConnectEntries(emptyList())
            assertEquals("the clock is behind", key, repo.settings().celebratedPlanKey)
        }
    }

    /** No date: no target for today, no rate and no line to be ahead of, until it is reached. */
    @Test
    fun aPlanWithoutADeadlineSaysWhatIsLeft() {
        resetApp(seed = false)
        val today = LocalDate.now()
        savePlan(startKg = 82.4f, targetKg = 75f, startedDaysAgo = 57, days = null)
        runBlocking {
            repo.saveManualEntry(today.minusDays(57), 82.4f)
            repo.saveManualEntry(today, 79.2f)
        }
        launchApp()
        waitForHome()
        waitFor("To the goal")
        waitFor("4.2")
        waitFor("No deadline set")
        waitFor("Open-ended goal")
        waitFor("Target 75.0 kg")
        waitFor("No daily rate — no date set")
        assertNotVisible("Today's target")
        assertNotVisible("vs plan")
        screenshot("no-deadline-home")
        tapTab("Plan")
        waitFor("no date")
        waitFor("Without a date there is no daily rate", substring = true)
        screenshot("no-deadline-plan")

        tapByDescription("Log weight")
        logWeightViaKeypad("75.0")
        waitFor("You did it")
        tap("Keep tracking")
        waitFor("Against the goal")
        waitFor("On target")
        waitFor("You reached your goal of 75.0 kg on $today. You're holding it.", substring = true)
        screenshot("no-deadline-reached-plan")
        tapTab("Home")
        waitFor("Holding")
        screenshot("no-deadline-reached-home")
    }

    /**
     * A plan to gain is the same maths the other way round, and every sign on screen is
     * the weight's own: over the line is "+" and good, under the goal is "−" and not.
     */
    @Test
    fun aPlanToGainReadsTheOtherWayRound() {
        val today = LocalDate.now()
        fun seed(vararg weights: Pair<Long, Float>, days: Long = 152) {
            resetApp(seed = false)
            savePlan(startKg = 60f, targetKg = 68f, startedDaysAgo = 57, days = days)
            runBlocking { weights.forEach { (ago, kg) -> repo.saveManualEntry(today.minusDays(ago), kg) } }
            launchApp()
        }

        seed(57L to 60f, 0L to 64f)
        waitFor("+1.0 vs plan")
        waitFor("1.0 kg ahead")
        assertEquals("over the line is good", colours.onTrack, colourOf("+1.0 vs plan"))
        // The card over a held finger says the same of the same day.
        compose.onNodeWithTag("range-D30").performClick()
        compose.onNodeWithTag("chart").performTouchInput {
            down(Offset(width * 0.8f, height * 0.5f))
            moveBy(Offset(width * 0.1f, 0f))
        }
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasTestTag("scrub") and hasText("+1.0 vs plan")).fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("gain-home")
        compose.onNodeWithTag("chart").performTouchInput { up() }
        tapTab("Plan")
        waitFor("Gained so far")
        assertEquals(colours.onTrack, colourOf("4.0 kg"))
        screenshot("gain-plan")

        // Less than at the start: ground given back, and said in amber.
        tapByDescription("Log weight")
        logWeightViaKeypad("59.5")
        waitFor("−0.5 kg")
        assertEquals(colours.behind, colourOf("−0.5 kg"))

        seed(57L to 60f, 1L to 68f, 0L to 67.6f)
        waitFor("You did it")
        assertFigures("STARTED AT" to "60.0", "NOW" to "67.6", "DAYS" to "56")
        screenshot("gain-reached")
        tap("Keep tracking")
        waitFor("−0.4 vs goal")
        waitFor("0.4 kg under")
        assertEquals("slipping back is not", colours.behind, colourOf("0.4 kg under"))
        screenshot("gain-under-the-goal")
        tapTab("Plan")
        waitFor("Against the goal")
        waitFor("You're 0.4 kg under it today.", substring = true)

        seed(57L to 60f, 8L to 67.5f, 0L to 67.5f, days = 50)
        waitFor("Time is up")
        assertFigures("STARTED AT" to "60.0", "GAINED" to "7.5", "STILL TO GO" to "0.5")
        screenshot("gain-time-is-up")
    }

    private fun savePlan(startKg: Float, targetKg: Float, startedDaysAgo: Long, days: Long? = 152) = runBlocking {
        val start = LocalDate.now().minusDays(startedDaysAgo)
        repo.savePlan(
            Plan(
                startDate = start,
                startKg = startKg,
                targetKg = targetKg,
                mode = if (days == null) PlanMode.NO_DEADLINE else PlanMode.BY_DATE,
                targetDate = days?.let(start::plusDays),
                ratePerWeek = null,
            )
        )
    }

    /** The figures across an ending, each looked for right under its own label. */
    private fun assertFigures(vararg expected: Pair<String, String>) {
        fun boxes(text: String) = compose.onAllNodes(hasText(text), useUnmergedTree = true)
            .fetchSemanticsNodes().map { it.boundsInRoot }
        val reach = with(compose.density) { 48.dp.toPx() }
        expected.forEach { (label, figure) ->
            waitFor(label)
            val above = boxes(label).single()
            assertTrue(
                "$label is not $figure",
                boxes(figure).any { it.top in above.top..above.top + reach && abs(it.center.x - above.center.x) < reach },
            )
        }
    }
}
