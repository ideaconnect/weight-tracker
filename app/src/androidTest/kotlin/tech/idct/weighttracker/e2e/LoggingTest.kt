package tech.idct.weighttracker.e2e

import android.content.Intent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.work.Reminder
import java.time.LocalDate

/** The log sheet: which day it saves to, and what it says about the figure before it does. */
class LoggingTest : ReminderTestBase() {

    private val today get() = LocalDate.now()

    private fun stored(day: LocalDate): WeightEntry? = runBlocking { repo.entry(day) }

    private fun shown(kg: Float) = Units.format(kg, WeightUnit.KG)

    private fun openTheSheet() {
        tapByDescription("Log weight")
        waitFor("Save")
    }

    private fun saveButton() = compose.onNode(hasText("Save") and hasClickAction())

    private fun assertFigure(figure: String) {
        compose.onNodeWithTag("typed-weight").assertTextContains(figure)
    }

    /** Yesterday was missed and this morning is not logged yet: the first is no answer for the second. */
    @Test
    fun aMissedDayIsLoggedFromTheSheet() {
        val missed = today.minusDays(1)
        grantReminders()
        resetApp(seed = true, reminder = true)
        runBlocking {
            repo.deleteEntry(today)
            repo.deleteEntry(missed)
            Reminder.post(app)
        }
        waitForReminder { it.actionTitles().isNotEmpty() }
        val plan = runBlocking { repo.plan()!! }
        val before = runBlocking { repo.entries().last() }
        launchApp()
        waitForHome()

        openTheSheet()
        assertFigure(shown(before.kg))
        compose.onNodeWithTag("log-day").performClick()
        waitFor("Choose")
        inTheCalendar(today.plusDays(1)).assertIsNotEnabled()
        screenshot("the-days-to-choose-from")
        tap("Cancel")
        chooseDay(missed)
        waitFor("No weight yet. ${before.date} was ${shown(before.kg)} kg.")
        typeOnKeypad("80.5")
        waitFor("Saves to $missed")
        screenshot("a-day-gone-by")
        rebuildScreen()
        waitFor("Saves to $missed")
        tap("Save")
        waitFor("Logged 80.5 kg for $missed")
        screenshot("logged-for-that-day")
        assertEquals(80.5f, stored(missed)!!.kg)
        assertEquals(EntrySource.MANUAL, stored(missed)!!.source)
        assertNull("today is still to come", stored(today))
        // The card goes on asking, and knows about yesterday.
        waitForReminder { it.actionTitles().isNotEmpty() && "Yesterday you were 80.5 kg" in it.text() }

        // The reminder asks about today, whatever day was chosen on the sheet it finds open.
        openTheSheet()
        chooseDay(missed)
        typeOnKeypad("80.1")
        onActivity {
            it.startActivity(
                Intent(it, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, MainActivity.ROUTE_LOG),
            )
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasTestTag("log-day") and hasText("$today", substring = true)).fetchSemanticsNodes().any()
        }
        assertFigure("80.5")
        waitFor("Yesterday you were 80.5 kg")
        device.pressBack()
        waitUntilGone("Save")

        // The plan's own first day, weeks later: the plan line starts at the corrected weight.
        openTheSheet()
        chooseDay(plan.startDate)
        waitFor("${plan.startDate} has ${shown(plan.startKg)} kg. Saving replaces it.")
        assertFigure(shown(plan.startKg))
        logWeightViaKeypad("83.1")
        waitFor("Logged 83.1 kg for ${plan.startDate}")
        assertEquals(83.1f, stored(plan.startDate)!!.kg)
        assertEquals(plan.copy(startKg = 83.1f), runBlocking { repo.plan() })

        // Every sheet begins on today again.
        openTheSheet()
        typeOnKeypad("80.4")
        waitFor("Saves to today, $today")
        tap("Save")
        waitFor("Logged 80.4 kg")
        pollUntil { reminder() == null }
    }

    @Test
    fun theSheetSaysWhatItWillDo() {
        resetApp(seed = true)
        runBlocking {
            repo.deleteEntry(today)
            // From a day when the clock was wrong. It is nobody's last weight.
            repo.saveManualEntry(today.plusYears(3), 60f)
        }
        val yesterday = stored(today.minusDays(1))!!
        launchApp()
        waitForHome()
        openTheSheet()
        assertFigure(shown(yesterday.kg))
        waitFor("Yesterday you were ${shown(yesterday.kg)} kg")

        // Far off is said, and may still be right.
        val slip = yesterday.kg - 18f
        typeOnKeypad(shown(slip))
        waitFor("18.0 kg less than yesterday")
        saveButton().assertIsEnabled()
        screenshot("far-from-yesterday")

        typeOnKeypad("\u232b\u232b\u232b\u232b")
        for (figure in listOf("7", "19.9", "400", "794")) {
            typeOnKeypad(figure)
            assertFigure(figure)
            saveButton().assertIsNotEnabled()
            typeOnKeypad("\u232b".repeat(figure.length))
        }
        logWeightViaKeypad("79.2")
        waitFor("Logged 79.2 kg")
        assertNotVisible("widgets updated")

        openTheSheet()
        assertNotVisible("Logged 79.2 kg")
        assertFigure("79.2")
        waitFor("Today is 79.2 kg. Saving replaces it.")
        screenshot("today-has-one")
    }
}
