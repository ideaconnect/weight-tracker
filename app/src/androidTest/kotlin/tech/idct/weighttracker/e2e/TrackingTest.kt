package tech.idct.weighttracker.e2e

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.work.WorkManager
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
import tech.idct.weighttracker.ui.Format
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
        screenshot("first-entry")

        // Same day, new number: one entry per day, replaced not appended.
        tapByDescription("Log weight")
        logWeightViaKeypad("82.1")
        waitFor("82.1", substring = true)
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
     * plan it is now, and starts that: refused, somebody back over an old goal had no way on.
     */
    @Test
    fun aPlanThatTurnsRoundAsksOnce() {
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
        tap("Start from 74.0 kg")
        waitFor("Your goal is 75.0 kg, so from 74.0 kg this is a plan to gain 1.0 kg.")
        assertEquals("not started yet", null, runBlocking { repo.plan() })
        screenshot("a-plan-to-gain-now")
        tap("Start a plan to gain 1.0 kg")
        waitFor("Left to go")
        runBlocking {
            assertEquals(74.0f, repo.plan()!!.startKg, 0.001f)
            assertEquals(75.0f, repo.plan()!!.targetKg, 0.001f)
        }
        screenshot("started-on-the-second-tap")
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
        screenshot("the-goal-is-the-last-weight")
        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        repeat(2) { tap("+1.0") }
        tap("+0.5")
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
        waitFor("Target date passed")
        screenshot("time-is-up")

        val target = runBlocking { repo.plan()!!.targetKg }
        assertEquals(75.0f, target, 0.001f)
        val suggested = runBlocking { PlanMath.suggest(stats()).plan }

        // By tag: the card behind the takeover offers the same words, and the
        // first match in the tree is that one.
        compose.onNodeWithTag("missed-new-plan").performClick()
        waitFor("A new plan")
        // The original goal is carried over, and the start begins again from today, at a
        // pace worked out from what is left: weeks for 0.7 kg, not two months.
        waitFor(suggested.targetDate!!.format(Format.isoDate), substring = true)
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
        screenshot("plan-draft-steady")

        // Down to a pace more than most guidance suggests, one 0.5 kg step at a time.
        repeat(26) { tap("−") }
        waitFor("more than most guidance suggests", substring = true)
        assertNotVisible("Most likely impossible")
        screenshot("plan-draft-steep")

        // And past what the app will put a number on at all.
        repeat(36) { tap("−") }
        waitFor("Most likely impossible", substring = true)
        waitFor("The soonest date that would work is", substring = true)
        screenshot("plan-draft-out-of-reach")

        // So far below the plan's own line that it would start again from today, which
        // is what the button says. Refused: the button is there and does nothing, and the plan is untouched.
        val before = runBlocking { repo.plan()!! }
        tapInScroll("Start this plan")
        waitFor("Most likely impossible", substring = true)
        runBlocking {
            assertEquals("the plan was not changed", before.targetKg, repo.plan()!!.targetKg, 0.001f)
        }

        // Back inside the threshold, and it saves.
        repeat(36) { tap("+") }
        assertNotVisible("Most likely impossible")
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
        screenshot("trophy")

        tap("Keep tracking")
        waitFor("75.0", substring = true)
        screenshot("after-celebration")
    }
}
