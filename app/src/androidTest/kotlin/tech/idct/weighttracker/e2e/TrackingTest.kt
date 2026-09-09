package tech.idct.weighttracker.e2e

import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.WeightEntry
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
        resetApp(seed = true, unlock = true)
        launchApp()
        waitFor("79.2", substring = true)
        tapTab("Settings")
        tap("Delete all data")
        waitFor("Delete every entry and your plan?")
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

        // By tag: the card behind the takeover offers the same words, and the
        // first match in the tree is that one.
        compose.onNodeWithTag("missed-new-plan").performClick()
        waitFor("A new plan")
        // The original goal is carried over, and the start begins again from today.
        screenshot("new-plan-for-the-same-goal")
        tapInScroll("Start this plan")

        waitFor("Lost so far")
        runBlocking {
            val plan = repo.plan()!!
            assertEquals("the same goal", 75.0f, plan.targetKg, 0.001f)
            assertEquals("a schedule that starts today", LocalDate.now(), plan.startDate)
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
