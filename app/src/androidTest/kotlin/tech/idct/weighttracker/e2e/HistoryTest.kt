package tech.idct.weighttracker.e2e

import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import tech.idct.weighttracker.data.health.HealthConnectManager
import tech.idct.weighttracker.data.health.SyncService
import tech.idct.weighttracker.debug.SeedData
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.widget.WidgetData

/**
 * The History screen, which had never been photographed.
 *
 * PLAN/09: the seven- and fifteen-day arcs photographed Home, the widgets, the Plan
 * screen, the reminder and both endings every morning, and the audit that followed
 * found six things to fix. History was not among them — and it is where entries are
 * edited and deleted, and it holds the §4 rule with the most room for surprise: a
 * deleted day keeps a tombstone so Health Connect does not fill it back in, and a
 * manual save lifts it.
 *
 * Nothing in the app said so. That is the finding these two scenarios exist to make
 * visible in the report rather than only true in the code.
 */
class HistoryTest : E2eTestBase() {

    @Before
    fun grantPermissions() {
        grantHealthPermissions()
    }

    /**
     * An edit made from the list reaches everything derived from it. Day 57 is §5's
     * own weigh-in, 79.2 kg against a plan line of 79.6, so Home reads 0.4 kg ahead;
     * corrected to 79.0 it reads 0.6.
     */
    @Test
    fun editingAnEntryFromTheListMovesEverythingDerivedFromIt() {
        resetApp(seed = true, unlock = true)
        launchApp()
        waitFor("79.2", substring = true)

        tapTab("History")
        waitFor("History")
        waitFor("Manual")
        screenshot("history-before-the-edit")

        val today = LocalDate.now()
        tap(today.format(tech.idct.weighttracker.ui.Format.monthDay))
        waitFor("Edit entry")
        waitFor(today.toString())
        // §4 rule 4: the sheet says the source consequence in plain words.
        waitFor(tech.idct.weighttracker.ui.Format.sourceNote(EntrySource.MANUAL, HealthConnectManager(app).isAvailable))
        screenshot("history-edit-sheet")

        // 79.2 down to 79.0, two taps of the 0.1 stepper.
        repeat(2) { tapByDescription("Lower by 0.1") }
        waitFor("79.0", substring = true)
        tap("Save changes")
        waitUntilGone("Edit entry")

        waitFor("Entry saved")
        runBlocking {
            assertEquals("the row was corrected", 79.0f, repo.entry(today)!!.kg, 0.001f)
            assertEquals("and is still the user's own", EntrySource.MANUAL, repo.entry(today)!!.source)
        }
        screenshot("history-after-the-edit")

        // And Home followed: 0.4 kg ahead of the line becomes 0.6.
        tapTab("Home")
        waitFor("0.6 kg ahead")
        waitFor("−0.6 vs plan")
        screenshot("home-after-the-edit")

        // And so did the widgets. Not by placing one — `temporal-widgets` and the
        // fortnight arcs already watch real widgets redraw, and a placement here
        // would buy flake rather than coverage — but by reading the snapshot a
        // widget draws from, which is the thing `WidgetUpdater` refreshes.
        runBlocking {
            val drawn = WidgetData.load(app)
            assertEquals("the widgets draw the corrected weight", 79.0f, drawn.stats!!.currentKg, 0.001f)
        }
    }

    /**
     * §4's tombstone, end to end and on screen: a day Health Connect holds is
     * deleted, a sync runs, and the day stays empty — then it is logged by hand and
     * comes back as the user's own.
     *
     * The dialog that now stands in front of the delete is half the point. It was a
     * single tap on a bin icon, irreversible, with a toast saying "Entry removed"
     * and nothing at all about the day being held empty from then on.
     */
    @Test
    fun aDeletedDayStaysEmptyUntilItIsLoggedByHand() {
        resetApp(seed = true, unlock = true)
        val yesterday = LocalDate.now().minusDays(1)
        runBlocking {
            // Records from earlier runs would take part in §4 rule 3's earliest-of-day
            // pick and change the number this asserts.
            HealthConnectManager(app).client?.deleteRecords(
                androidx.health.connect.client.records.WeightRecord::class,
                androidx.health.connect.client.time.TimeRangeFilter.between(
                    LocalDate.now().minusDays(14)
                        .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant(),
                    java.time.Instant.now(),
                ),
            )
            SeedData.hcWrite(app)
            repo.updateSettings { it.copy(healthConnectEnabled = true) }
        }
        launchApp() // §4 rule 1: autosync on open brings the record in.
        pollUntil(timeoutMs = 40_000) { runBlocking { repo.entry(yesterday) } != null }

        tapTab("History")
        waitFor("History")
        // The row's badge. It says "Sync" where the sheet, the reminder and the
        // spoken form all say "Health Connect" — see the ticket; the badge is a
        // chip at the end of a row that already carries three figures, and the
        // sheet one tap away spells it out.
        waitFor("Sync")
        screenshot("history-with-a-synced-day")

        // Delete it — and be asked first, with the consequence in the sentence.
        tap(yesterday.format(tech.idct.weighttracker.ui.Format.monthDay))
        waitFor("Edit entry")
        waitFor("Came from Health Connect.", substring = true)
        tapByDescription("Delete entry")
        waitFor("Delete ${yesterday}?")
        waitFor("Health Connect will not fill it back in", substring = true)
        screenshot("history-delete-asks-first")

        // "Keep it" keeps it, which is the other half of asking — and it puts the
        // sheet back rather than closing everything, because there is one overlay
        // slot and the confirmation replaced the sheet it was opened from.
        tap("Keep it")
        waitUntilGone("Delete ${yesterday}?")
        waitFor("Edit entry")
        runBlocking { assertNotNull("nothing was deleted", repo.entry(yesterday)) }

        tapByDescription("Delete entry")
        waitFor("Delete ${yesterday}?")
        tap("Delete this entry")
        waitUntilGone("Edit entry")
        waitFor("the day stays empty", substring = true)
        runBlocking { assertNull("the row is gone", repo.entry(yesterday)) }
        screenshot("history-after-the-delete")

        // The tombstone: a sync runs and the day is not filled back in, even though
        // Health Connect still holds the record it came from. Run directly rather
        // than by backgrounding the app — §4 rule 1's on-open sync is the same call,
        // and this scenario is holding an ActivityScenario, which cannot follow the
        // activity out and back (see E2eTestBase).
        runBlocking {
            val before = repo.entries().size
            SyncService(app, repo, HealthConnectManager(app)).syncNow()
            assertNull("§4: a deleted day is not refilled by sync", repo.entry(yesterday))
            assertNotNull("but the day beside it is still there", repo.entry(yesterday.minusDays(1)))
            assertEquals("and nothing else appeared either", before, repo.entries().size)
        }
        compose.waitForIdle()
        screenshot("history-tombstone-survives-a-sync")

        // And logging it by hand lifts the tombstone: the day comes back, as MANUAL.
        runBlocking { repo.saveManualEntry(yesterday, 80.5f) }
        pollUntil(timeoutMs = 20_000) { runBlocking { repo.entry(yesterday) } != null }
        runBlocking {
            val back = repo.entry(yesterday)!!
            assertEquals("logged by hand", 80.5f, back.kg, 0.001f)
            assertEquals("and it is the user's own", EntrySource.MANUAL, back.source)
        }
        waitFor("80.5", substring = true)
        screenshot("history-logged-by-hand-again")
    }

    /** 97.2 typed for 79.2 was 180 taps away from right. */
    @Test
    fun aWrongWeightIsCorrectedByTypingIt() {
        resetApp(seed = true)
        val yesterday = LocalDate.now().minusDays(1)
        runBlocking { repo.saveManualEntry(yesterday, 97.2f) }
        launchApp()
        tapTab("History")
        tap(yesterday.format(tech.idct.weighttracker.ui.Format.monthDay))
        waitFor("Edit entry")
        compose.onNodeWithTag("edited-weight").performClick()
        typeOnKeypad("7")
        compose.onNodeWithText("Save changes").assertIsNotEnabled()
        waitFor("Type the weight in kg")
        typeOnKeypad("92")
        waitFor("Enter a weight between 20 and 400 kg")
        screenshot("no-weight-yet")

        // Put away, the keypad leaves the weight there was. The steps go on from what is typed.
        compose.onNodeWithTag("edited-weight").performClick()
        compose.onNodeWithTag("edited-weight").assertTextContains("97.2")
        compose.onNodeWithTag("edited-weight").performClick()
        typeOnKeypad("79.4\u232b3")
        screenshot("typed")
        tapByDescription("Lower by 0.1")
        compose.onNodeWithTag("edited-weight").assertTextContains("79.2")
        tap("Save changes")
        waitUntilGone("Edit entry")
        pollUntil { runBlocking { repo.entry(yesterday)?.kg } == 79.2f }
    }

    /**
     * The figure somebody types in pounds is the figure they get back, from every place a
     * weight goes in. Stored to 0.1 kg, more than half of them came back as another weight
     * and the 0.1 steppers did nothing at all.
     */
    @Test
    fun poundsComeBackAsTheyWereTyped() {
        resetApp(seed = false)
        val today = LocalDate.now()
        fun shownInPounds(kg: Float) = Units.format(kg, WeightUnit.LB)
        runBlocking { repo.updateSettings { it.copy(unit = WeightUnit.LB) } }
        launchApp()

        // Paces are round figures in pounds, not kilograms converted.
        tapTab("Plan")
        tap("Set a goal")
        waitFor("Target weight")
        tap("At a pace")
        waitFor("1.50")
        tap("1.00")
        screenshot("plan-editor-in-pounds")
        tapInScroll("Start this plan")

        // 80 kg is where the dialog opens with nothing logged: 176.4 lb.
        waitFor("What do you weigh today?")
        waitFor("176.4")
        tapByDescription("Raise by 0.1")
        waitFor("176.5")
        tap("+1.0")
        waitFor("177.5")
        screenshot("start-weight-in-pounds")
        tap("Start from 177.5 lb")
        waitFor("Lost so far")
        runBlocking {
            assertEquals("177.5", shownInPounds(repo.entry(today)!!.kg))
            assertEquals("the plan starts at the entry", repo.entry(today)!!.kg, repo.plan()!!.startKg, 0f)
        }

        // The band is named in the unit too, and the keypad takes one decimal.
        tapTab("Home")
        waitForHome()
        compose.onNodeWithContentDescription("plus or minus 1.3 band", useUnmergedTree = true).assertExists()
        tapByDescription("Log weight")
        logWeightViaKeypad("176.55")
        waitFor("176.5")
        runBlocking { assertEquals("176.5", shownInPounds(repo.entry(today)!!.kg)) }

        tapTab("History")
        tap(today.format(tech.idct.weighttracker.ui.Format.monthDay))
        waitFor("Edit entry")
        tapByDescription("Raise by 0.1")
        waitFor("176.6")
        screenshot("edit-in-pounds")
        tap("Save changes")
        waitUntilGone("Edit entry")
        runBlocking { assertEquals("176.6", shownInPounds(repo.entry(today)!!.kg)) }
    }
}
