package tech.idct.weighttracker.e2e

import android.annotation.SuppressLint
import android.os.SystemClock
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.room.withTransaction
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.db.AppDatabase
import tech.idct.weighttracker.data.repo.ThemePrefs
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.PlanPace
import tech.idct.weighttracker.domain.PlanState
import tech.idct.weighttracker.domain.ThemeChoice
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppViewModel
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.theme.DarkWtColors
import java.time.LocalDate
import java.time.LocalTime

/** Setting a plan up, starting it over and taking it away. */
class PlanSetupTest : E2eTestBase() {

    private val today: LocalDate get() = LocalDate.now()

    private fun weigh(vararg weights: Pair<Long, Float>) = runBlocking {
        weights.forEach { (daysAgo, kg) -> repo.saveManualEntry(today.minusDays(daysAgo), kg) }
    }

    private fun storedPlan(): Plan? = runBlocking { repo.plan() }

    private fun plan(): Plan = checkNotNull(storedPlan()) { "no plan" }

    private fun openEditor() {
        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
    }

    /** Types [figure] over the weight [tag] stands for, which opens the keypad by itself. */
    private fun typeOver(tag: String, figure: String) {
        // A tap opens the keypad, or closes one that is open and keeps what it says.
        do {
            compose.onNodeWithTag(tag).performScrollTo().performClick()
            compose.waitForIdle()
        } while (compose.onAllNodesWithTag("key-0").fetchSemanticsNodes().isEmpty())
        typeOnKeypad(figure)
    }

    private fun button(text: String) = compose.onAllNodes(hasText(text) and hasClickAction()).onFirst()

    /** The date the list has marked, as text: the row that is the chosen one of its group. */
    private fun chosenDate(): String {
        val chosen = SemanticsMatcher.expectValue(SemanticsProperties.Selected, true) and hasText("20", substring = true)
        return compose.onNode(chosen).fetchSemanticsNode().config[SemanticsProperties.Text].first().text
    }

    // ---- the first goal ------------------------------------------------------------

    /** From the card on Home, with a weight that ends in .4. */
    @Test
    fun aRoundGoalIsReachedFromAnyWeight() {
        resetApp()
        weigh(0L to 82.4f)
        launchApp()
        waitFor("No goal yet")
        tapInScroll("Set a goal")
        waitFor("77.5")
        // A goal typed between two halves goes on to the next one, not by a half.
        typeOver("target-weight", "77.4")
        repeat(5) { tapByDescription("Lower by 0.5") }
        waitFor("75.0")
        waitFor("A plan to lose 7.4 kg. Starts today, from the 82.4 kg you logged.")

        // Each date with its pace, and another than the one that was offered.
        val offered = PlanMath.dateOptions(today, 82.4f, 82.4f, 75f, today)
        assertEquals("half a kilo a week is offered", offered[1].toString(), chosenDate())
        offered.forEach { date ->
            val row = compose.onNode(hasText(date.toString())).fetchSemanticsNode().config[SemanticsProperties.Text]
            val pace = PlanMath.draftStats(today, 82.4f, 75f, PlanMode.BY_DATE, date, null).planRatePerDay * 7
            assertEquals("%.2f kg/wk".format(pace), row.last().text)
        }
        tapInScroll(offered[2].toString())
        assertEquals(offered[2].toString(), chosenDate())
        screenshot("a-round-goal")
        tapInScroll("Start this plan")
        waitFor("Plan started from 82.4 kg today")
        waitFor("Lost so far")
        assertEquals(PlanMath.newPlan(today, 82.4f, 75f, PlanMode.BY_DATE, offered[2], null), plan())
    }

    /** Nothing was ever logged: no figure is made up, and both weights are typed. */
    @Test
    fun aFarGoalIsSetByTypingBothWeights() {
        resetApp()
        launchApp()
        waitFor("Log first weight")
        tap("Set a goal")
        waitFor("Starts today. You will be asked what you weigh.")
        waitFor("The date follows from what you weigh")
        listOf("kg/wk", "per day from today", "0.00", "kcal").forEach(::assertNotVisible)
        screenshot("nothing-logged-yet")
        typeOver("target-weight", "90")
        button("Start this plan").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("key-.").performScrollTo()
        typeOnKeypad(".7")
        screenshot("a-typed-goal")
        tapInScroll("Start this plan")

        waitFor("What do you weigh today?")
        typeOver("start-weight", "1")
        button("Start this plan").assertIsNotEnabled()
        typeOnKeypad("41")
        rebuildScreen()
        waitFor("141")
        typeOnKeypad(".7")
        val named = compose.onNode(hasText("A plan to lose 51.0 kg by ", substring = true))
            .fetchSemanticsNode().config[SemanticsProperties.Text].single().text
        screenshot("a-typed-weight")

        // Neither way out of the question writes anything.
        tap("Cancel")
        waitUntilGone("What do you weigh today?")
        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        device.pressBack()
        waitUntilGone("What do you weigh today?")
        waitFor("Target weight")
        assertNull(storedPlan())
        assertEquals(emptyList<WeightEntry>(), runBlocking { repo.entries() })

        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        typeOver("start-weight", "141.7")
        tap("Start from 141.7 kg")
        waitFor("Lost so far")
        assertEquals(141.7f to 90.7f, plan().startKg to plan().targetKg)
        assertTrue("$named, and the plan is by ${plan().targetDate}", named.endsWith("by ${plan().targetDate}."))
        assertEquals("the plan is one that can be kept", PlanPace.STEADY, PlanMath.asked(plan()).pace)
        assertEquals(141.7f, runBlocking { repo.entry(today)!!.kg })
    }

    /** The reason, and the date that would work, are read in the dialog and not in a message. */
    @Test
    fun aRefusalStaysInTheDialog() {
        resetApp()
        weigh(1L to 77f)
        launchApp()
        tapTab("Plan")
        tap("Set")
        waitFor("72.0")
        typeOver("target-weight", "75")
        val soonest = PlanMath.dateOptions(today, 77f, 77f, 75f, today).first()
        tapInScroll(soonest.toString())
        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        typeOver("start-weight", "85")
        waitFor("The soonest date that would work is", substring = true)
        button("Start from 85.0 kg").assertIsNotEnabled()
        screenshot("refused-in-the-dialog")
        SystemClock.sleep(5_000)
        waitFor("The soonest date that would work is", substring = true)

        // Corrected where it was refused, it starts.
        typeOver("start-weight", "77.4")
        waitUntilGone("The soonest date that would work is", substring = true)
        tap("Start from 77.4 kg")
        waitFor("Lost so far")
        assertEquals(77.4f, plan().startKg, 0f)
        assertEquals(soonest, plan().targetDate)
    }

    /** Health Connect's figure for today is not the reader's, and they put their own in its place. */
    @Test
    fun aSyncedWeightCanBeCorrected() {
        resetApp()
        runBlocking {
            repo.mergeHealthConnectEntries(listOf(WeightEntry(today, 79.2f, EntrySource.HEALTH_CONNECT, recordedAt = 1L)))
        }
        launchApp()
        tapTab("Plan")
        tap("Set a goal")
        waitFor("Target weight")
        tapInScroll("Start this plan")
        waitFor("Health Connect has 79.2 kg for today", substring = true)
        tap("Enter a different weight")
        waitFor("79.2")
        typeOver("start-weight", "78")
        tap("Start from 78.0 kg")
        waitFor("Lost so far")
        assertEquals(78f, plan().startKg, 0f)
        assertEquals(EntrySource.MANUAL to 78f, runBlocking { repo.entry(today)!! }.let { it.source to it.kg })
    }

    // ---- after an ending --------------------------------------------------------------

    /** The goal just met is no plan any more, and from a weight past it one the other way. */
    @Test
    fun theNextGoalGoesOnTheSameWay() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        tapByDescription("Log weight")
        logWeightViaKeypad("74.8")
        waitFor("You did it")
        compose.onNodeWithTag("success-new-goal").performClick()
        waitFor("A new plan")
        waitFor("73.0")
        waitFor("A plan to lose 1.8 kg. Starts today, from the 74.8 kg you logged.")
        // What the ending kept back is not said now, over the button of this screen.
        assertNotVisible("Logged 74.8 kg")
        screenshot("the-next-goal")
        tapInScroll("Start this plan")
        waitFor("Lost so far")
        assertEquals(74.8f to 73f, plan().startKg to plan().targetKg)
        assertEquals(PlanState.RUNNING, runBlocking { PlanMath.stats(plan(), repo.entries(), today).state })

        // Two weeks after a goal of the other kind, from the card on Home.
        resetApp()
        val start = today.minusDays(60)
        runBlocking {
            val gain = Plan(start, 57f, 62f, PlanMode.BY_DATE, today.minusDays(10), null)
            repo.savePlan(gain)
            repo.updateSettings { it.copy(celebratedPlanKey = gain.key) }
        }
        weigh(60L to 57f, 20L to 62f, 0L to 62.1f)
        launchApp()
        tapInScroll("Set a new goal")
        waitFor("64.0")
        waitFor("A plan to gain 1.9 kg. Starts today, from the 62.1 kg you logged.")
        tapInScroll("Start this plan")
        waitFor("Gained so far")
        assertEquals(62.1f to 64f, plan().startKg to plan().targetKg)
    }

    /** Android's back on an ending is "Keep tracking": it is closed for good, and nothing else changes. */
    @Test
    fun backOnAnEndingKeepsTracking() {
        resetApp(seed = true, missed = true)
        launchApp()
        waitFor("Time is up")
        val missed = plan()
        device.pressBack()
        waitFor("New plan for 75.0 kg")
        assertEquals(missed, plan())
        launchApp()
        waitForHome()
        assertNotVisible("Time is up")

        tapByDescription("Log weight")
        logWeightViaKeypad("75.0")
        waitFor("You did it")
        device.pressBack()
        waitFor("Holding")
        assertEquals(missed, plan())
        launchApp()
        waitForHome()
        assertNotVisible("You did it")
    }

    /**
     * The plan suggested for a stopped one was worked out from the last weight there was. Today's
     * works it out again, or puts the old plan back in its band, and then there is nothing to start.
     */
    @Test
    fun theSuggestionFollowsTheWeightConfirmed() {
        fun stoppedAndNotWeighedToday(): Plan {
            resetApp(seed = true, stopped = true)
            runBlocking {
                repo.deleteEntry(today)
                repo.deleteEntry(today.minusDays(1))
            }
            launchApp()
            waitFor("Suggested plan")
            tapInScroll("Start this plan")
            waitFor("What do you weigh today?")
            return plan()
        }

        val old = stoppedAndNotWeighedToday()
        typeOver("start-weight", "84.6")
        val next = runBlocking { PlanMath.statsWith(84.6f, old, repo.entries(), today).suggestion!! }
        waitFor(Format.suggestedGoal(next, WeightUnit.KG), substring = true)
        screenshot("suggested-from-a-heavier-weight")
        tap("Start from 84.6 kg")
        waitUntilGone("Suggested plan")
        assertEquals(next.plan, plan())

        assertEquals(old, stoppedAndNotWeighedToday())
        typeOver("start-weight", "79.9")
        waitFor("At 79.9 kg you are back within 0.6 kg of your plan's line, so that plan goes on.")
        screenshot("the-old-plan-goes-on")
        tap("Save 79.9 kg")
        waitFor("Logged 79.9 kg", substring = true)
        waitUntilGone("Suggested plan")
        compose.onNodeWithTag("chart").assertExists()
        assertEquals(old, plan())
        assertEquals(79.9f, runBlocking { repo.entry(today)!!.kg })
    }

    // ---- a plan that is running --------------------------------------------------------

    @Test
    fun aRunningPlanIsStartedAgainFromToday() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        val before = plan()
        openEditor()
        waitFor("A plan to lose 7.4 kg. Starting from 82.4 kg on ${before.startDate}.")
        tapInScroll("Start again from today")
        waitFor("A new plan")
        waitFor("A plan to lose 4.2 kg. Starts today, from the 79.2 kg you logged.")
        rebuildScreen()
        waitFor("A new plan")
        assertNotVisible("Start again from today")
        screenshot("starts-again")
        assertEquals("nothing is saved yet", before, plan())
        tapInScroll("Start this plan")
        waitFor("Plan started from 79.2 kg today")
        assertEquals(before.copy(startDate = today, startKg = 79.2f), plan())
    }

    /** What hangs on the plan goes with it: the copy in the account, and what was shown for it. */
    @Test
    fun theGoalIsRemovedAndTheWeightsStay() {
        standInAccount()
        val email = "remove-goal@example.com"
        createConfirmedUser(email, "a password")
        resetApp(seed = true, signedIn = email to "a password")
        val key = plan().key
        val weights = runBlocking {
            repo.updateSettings { it.copy(backupEnabled = true, celebratedPlanKey = key, missedPlanKey = key) }
            repo.entries()
        }
        launchApp()
        waitForHome()
        openEditor()
        tapInScroll("Remove goal")
        waitFor("Remove your goal of 75.0 kg?")
        screenshot("remove-goal")
        tap("Keep it")
        waitUntilGone("Remove your goal of 75.0 kg?")
        waitFor("Target weight")
        tapInScroll("Remove goal")
        waitFor("Remove your goal of 75.0 kg?")
        compose.onAllNodes(hasText("Remove goal") and hasClickAction())
            .let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        waitFor("No plan yet")
        waitFor("Goal removed · your weights are kept")
        screenshot("goal-removed")
        runBlocking {
            assertNull(repo.plan())
            assertEquals(weights, repo.entries())
            assertEquals(null to null, repo.settings().let { it.celebratedPlanKey to it.missedPlanKey })
        }
        tapTab("Home")
        waitFor("No goal yet")
        pollUntil(timeoutMs = 60_000) {
            serverBackup(email)?.getJSONObject("payload")?.let { it.isNull("plan") && it.getJSONArray("entries").length() == weights.size } == true
        }
        // The word at the top of the Plan tab leads to a first goal again.
        tapTab("Plan")
        tap("Set")
        waitFor("Your goal")
        assertNotVisible("Remove goal")
    }

    /** 97.2 typed for 79.2 on the first morning, and found the day after. */
    @Test
    fun aCorrectedFirstDayMovesTheStart() {
        resetApp()
        val first = today.minusDays(1)
        runBlocking { repo.startPlan(Plan(first, 97.2f, 75f, PlanMode.BY_DATE, today.plusDays(200), null)) }
        weigh(0L to 79f)
        launchApp()
        tapTab("Plan")
        waitFor("18.2 kg")
        tapTab("History")
        tap(first.format(Format.monthDay))
        waitFor("Edit entry")
        typeOver("edited-weight", "79.2")
        tap("Save changes")
        waitUntilGone("Edit entry")
        tapTab("Plan")
        waitFor("0.2 kg")
        assertEquals(79.2f, plan().startKg, 0f)
        screenshot("the-start-was-corrected")

        // Any other day is a weight on the way, and a goal below the first weight is not the start.
        weigh(0L to 78f)
        assertEquals(79.2f, plan().startKg, 0f)
        runBlocking { repo.saveManualEntry(first, 74f) }
        assertEquals("not a plan to gain", 79.2f, plan().startKg, 0f)
    }

    /** Date, pace and no date: each is saved as it was chosen, and survives the screen being built again. */
    @Test
    fun everyWayToFixAPlanIsSaved() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        openEditor()
        val other = PlanMath.dateOptions(plan().startDate, 82.4f, 79.2f, 75f, today).last { it != plan().targetDate }
        tapInScroll(other.toString())
        rebuildScreen()
        waitFor("Target weight")
        assertEquals(other.toString(), chosenDate())
        tapInScroll("Save plan")
        // The widgets are locked here, so the message does not speak of them.
        waitFor("Plan saved · chart updated")
        assertEquals(other, plan().targetDate)

        openEditor()
        tapInScroll("At a pace")
        tapInScroll("0.50")
        rebuildScreen()
        waitFor("Pace per week")
        val pace = plan().edited(75f, PlanMode.AT_PACE, null, 0.5f)
        val end = PlanMath.targetDate(pace)!!
        // Half a kilo from the first day on would have been over by now, or not, and either is said.
        if (PlanMath.overOnceSaved(pace, plan(), runBlocking { repo.entries() }, today)) {
            waitFor("already be over", substring = true)
        } else {
            waitFor("Target reached around $end")
        }
        screenshot("at-a-pace")
        tapInScroll("0.25")
        val slower = plan().edited(75f, PlanMode.AT_PACE, null, 0.25f)
        waitFor("Target reached around ${PlanMath.targetDate(slower)}")
        tapInScroll("Save plan")
        waitFor("Lost so far")
        pollUntil { plan() == slower }

        openEditor()
        tapInScroll("No deadline")
        waitFor("No daily rate, no plan line")
        tapInScroll("Save plan")
        waitFor("no date")
        pollUntil { plan() == slower.edited(75f, PlanMode.NO_DEADLINE, null, null) }

        openEditor()
        tapInScroll("By a date")
        val date = chosenDate()
        tapInScroll("Save plan")
        waitFor(date)
        pollUntil { plan().targetDate.toString() == date }
        assertEquals("the first day has stayed", slower.startDate to 82.4f, plan().startDate to plan().startKg)
    }

    // ---- the calendar -------------------------------------------------------------------

    /** On the 26th, the 5th of the same month is no day to reach a goal by. */
    @Test
    fun theCalendarTakesOnlyADayToCome() {
        clock.travelTo(LocalDate.of(2026, 12, 26))
        resetApp()
        weigh(0L to 82f)
        for (theme in listOf(ThemeChoice.LIGHT, ThemeChoice.DARK)) {
            runBlocking { repo.updateSettings { it.copy(theme = theme) } }
            launchApp()
            tapTab("Plan")
            tap("Set a goal")
            waitFor("Target weight")
            tapInScroll("Pick a date")
            waitFor("Choose")
            screenshot("calendar-${theme.name.lowercase()}")
            tap("Cancel")
            waitUntilGone("Choose")
            tapByDescription("Back")
        }
        tap("Set a goal")
        waitFor("Target weight")
        tapInScroll("Pick a date")
        waitFor("Choose")
        // By the name of the month: the days of the one beside it are there before it is shown.
        while (!shows("December 2026")) tapByDescription("Change to previous month")
        listOf("December 5, 2026", "December 26, 2026").forEach { compose.onNode(day(it)).assertIsNotEnabled() }
        compose.onNode(day("December 27, 2026")).assertIsEnabled()
        // Tapped all the same, it changes nothing.
        compose.onNode(day("December 5, 2026")).performClick()
        tapByDescription("Change to next month")
        waitFor("January 2027")
        compose.onNode(day("January 5, 2027")).performClick()
        screenshot("a-day-to-come")
        tap("Choose")
        waitUntilGone("Choose")
        assertEquals("2027-01-05", chosenDate())
        repeat(8) { tapByDescription("Raise by 0.5") }
        waitFor("81.0")
        tapInScroll("Start this plan")
        waitFor("Lost so far")
        assertEquals(LocalDate.of(2027, 1, 5), plan().targetDate)
    }

    private fun day(date: String) = hasContentDescription(date, substring = true) or hasText(date, substring = true)

    // ---- while the phone goes on ----------------------------------------------------------

    /** The dates belong to a day that is over by the time the button is tapped. */
    @Test
    fun theEditorIsLeftOpenOverMidnight() {
        clock.travelTo(LocalDate.of(2026, 8, 27), LocalTime.of(22, 0))
        resetApp()
        weigh(0L to 82f)
        startAppByIntent()
        tapTab("Plan")
        tap("Set a goal")
        waitFor("A plan to lose 5.0 kg. Starts today, from the 82.0 kg you logged.")
        clock.travelTo(LocalDate.of(2026, 8, 28))
        waitFor("A plan to lose 5.0 kg. Starts today. You will be asked what you weigh.")
        assertEquals(PlanMath.dateOptions(today, 82f, 82f, 77f, today)[1].toString(), chosenDate())
        screenshot("the-next-morning")
        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        tap("Start from 82.0 kg")
        waitFor("Lost so far")
        assertEquals(LocalDate.of(2026, 8, 28), plan().startDate)
        assertEquals(82f, runBlocking { repo.entry(today)!!.kg })
    }

    /**
     * Android ends the app in the background and brings the screen back before the database has
     * answered. Until then nothing is said about the plan or the weights, in the theme of the app.
     */
    @Test
    fun aRestoredScreenWaitsForTheData() {
        resetApp(seed = true)
        val theme = ThemeChoice.entries.first { it != ThemeChoice.SYSTEM && it.name != systemTheme() }
        runBlocking { repo.updateSettings { it.copy(theme = theme) } }
        ThemePrefs.write(app, theme)
        launchApp()
        waitForHome()
        try {
            openEditor()
            tapByDescription("Lower by 0.5")
            restoredWithoutData(theme) { listOf("Target weight", "Set a goal").forEach(::assertNotVisible) }
            waitFor("74.5")
            waitFor("Starting from 82.4 kg", substring = true)
            tapByDescription("Back")
            restoredWithoutData(theme) { assertNotVisible("No plan yet") }
            waitFor("Lost so far")
            tapTab("History")
            restoredWithoutData(theme) { assertNotVisible("Nothing logged yet") }
            waitFor("79.2", substring = true)
        } finally {
            ThemePrefs.write(app, ThemeChoice.SYSTEM)
        }
    }

    private fun systemTheme() = if (colours == DarkWtColors) "DARK" else "LIGHT"

    /**
     * The process is another one, as far as the view model can tell, and the database is kept
     * waiting. Only that one is new: with the whole store, what the screens have saved goes too.
     */
    @SuppressLint("RestrictedApi")
    private fun restoredWithoutData(theme: ThemeChoice, look: () -> Unit) = runBlocking {
        coroutineScope {
            val held = CompletableDeferred<Unit>()
            val answered = CompletableDeferred<Unit>()
            val database = async(Dispatchers.IO) {
                AppDatabase.get(app).withTransaction {
                    held.complete(Unit)
                    answered.await()
                }
            }
            held.await()
            try {
                onActivity { activity ->
                    val store = activity.viewModelStore
                    val key = store.keys().single { store[it] is AppViewModel }
                    store.put(key, AppViewModel(activity.application))
                }
                rebuildScreen()
                val state = onActivity { ViewModelProvider(it)[AppViewModel::class.java].ui.value }
                assertTrue("the database has not answered", state.loading)
                assertEquals(theme, state.settings.theme)
                look()
                val corner = compose.onRoot().captureToImage().toPixelMap()[8, 300]
                val background = if (theme == ThemeChoice.DARK) Color.Black else Color.White
                assertEquals("the first frame", background, corner)
            } finally {
                answered.complete(Unit)
                database.await()
            }
        }
    }

    // ---- messages ------------------------------------------------------------------------

    /** The dot says how it went, and the time on screen goes with the length. */
    @Test
    fun aMessageLooksLikeWhatItSaysAndStays() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        fun say(message: AppViewModel.() -> Unit) = onActivity { ViewModelProvider(it)[AppViewModel::class.java].message() }

        say { showToast("CSV saved") }
        waitFor("CSV saved")
        assertEquals(colours.onTrack, dotBefore("CSV saved"))
        waitUntilGone("CSV saved")

        val long = "Your ad choices could not be opened. Try again in a moment, or later today from Settings."
        say { showFailure(long) }
        waitFor(long)
        assertEquals(colours.behind, dotBefore(long))
        screenshot("a-failure")
        SystemClock.sleep(4_000)
        waitFor(long, timeoutMs = 500)
        waitUntilGone(long, timeoutMs = 10_000)
    }

    /** 15 dp from the edge of the message stands a dot of 7. */
    private fun dotBefore(text: String): Color {
        val message = compose.onNode(hasText(text)).captureToImage()
        return message.toPixelMap()[(18.5f * density).toInt(), message.height / 2]
    }
}
