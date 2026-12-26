package tech.idct.weighttracker.e2e

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.runBlocking
import org.junit.Test
import tech.idct.weighttracker.data.ads.AdConsent
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.StartWeightNeed
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.PlanDraft
import tech.idct.weighttracker.ui.SyncState
import tech.idct.weighttracker.ui.screens.DialogScaffold
import tech.idct.weighttracker.ui.screens.MissedScreen
import tech.idct.weighttracker.ui.screens.StartWeightDialog
import tech.idct.weighttracker.ui.screens.SuccessScreen
import tech.idct.weighttracker.ui.startFrom
import java.time.LocalDate
import kotlin.math.sin

/**
 * Every screen, sheet and dialog, from its top to its end, photographed at whatever text
 * size, screen size and theme the device is set to.
 *
 * `e2e/screens.py` drives it through the settings a reader might have and lays the pictures
 * side by side. A row that is cut or an overlapping pair of texts is invisible to a test,
 * because a node reports its whole text whether or not it was drawn. What this asserts by
 * itself is only that each screen arrives, which is not nothing at twice the text size.
 */
class ScreensTest : E2eTestBase() {

    private val today = LocalDate.now()

    /** The screen, and then the rest of it for as long as there is something below. */
    private fun page(name: String) {
        screenshot(name)
        val scrolls = SemanticsMatcher("has more below") { node ->
            node.config.getOrElseNullable(SemanticsProperties.VerticalScrollAxisRange) { null }
                ?.let { it.maxValue() > it.value() + 1f } == true
        }
        repeat(3) { part ->
            val more = compose.onAllNodes(scrolls)
            if (more.fetchSemanticsNodes().isEmpty()) return
            val height = more.fetchSemanticsNodes().last().size.height
            more[more.fetchSemanticsNodes().lastIndex]
                .performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, height * 0.85f) }
            screenshot("$name-${part + 2}")
        }
    }

    private fun back() {
        device.pressBack()
        compose.waitForIdle()
    }

    private fun plan(
        startKg: Float,
        targetKg: Float,
        startedDaysAgo: Long,
        days: Long?,
        readings: Int,
        unit: WeightUnit = WeightUnit.KG,
        now: Float? = null,
    ) = runBlocking {
        resetApp(unlock = true)
        val start = today.minusDays(startedDaysAgo)
        repo.savePlan(
            Plan(
                startDate = start, startKg = startKg, targetKg = targetKg,
                mode = if (days == null) PlanMode.NO_DEADLINE else PlanMode.BY_DATE,
                targetDate = days?.let(start::plusDays), ratePerWeek = null,
            )
        )
        val end = now ?: targetKg
        repeat(readings) { i ->
            val part = if (readings == 1) 0f else i / (readings - 1f)
            repo.saveManualEntry(
                today.minusDays((readings - 1 - i).toLong()),
                startKg + (end - startKg) * part + if (i == readings - 1) 0f else 0.3f * sin(i * 1.7f),
            )
        }
        repo.updateSettings { it.copy(unit = unit, celebratedPlanKey = null) }
        launchApp()
    }

    @Test
    fun theFourTabs() {
        resetApp(seed = true, unlock = true)
        launchApp()
        waitFor("Today's target")
        page("home")
        // With a finger on the chart.
        compose.onNodeWithTag("chart").performScrollTo().performTouchInput { down(Offset(width * 0.3f, height * 0.5f)) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("scrub")).fetchSemanticsNodes().isNotEmpty() }
        screenshot("home-chart-held")
        compose.onNodeWithTag("chart").performTouchInput { up() }
        tapTab("History")
        waitFor("History")
        screenshot("history")
        tapTab("Plan")
        waitFor("Left to go")
        page("plan")
        tapTab("Settings")
        waitFor("UNITS")
        page("settings")
        tapTab("Settings")
        tapInScroll("Widgets unlocked")
        waitFor("Unlocked", substring = true)
        galleryPictures()
        page("widget-gallery")
        compose.onNodeWithTag("widget-CHART").performScrollTo().performClick()
        waitFor("Add to home screen")
        screenshot("widget-info")
    }

    @Test
    fun theSheetsAndDialogs() {
        resetApp(seed = true)
        launchApp()
        tapByDescription("Log weight")
        waitFor("Log weight")
        screenshot("log-sheet")
        back()

        tapTab("History")
        tap(today.format(Format.monthDay))
        waitFor("Edit entry")
        screenshot("edit-sheet")
        tapByDescription("Delete entry")
        waitFor("Keep it")
        screenshot("delete-day")
        back()
        back()

        tapTab("Settings")
        tapInScroll("Delete all data")
        waitFor("Delete everything")
        screenshot("delete-all")
        back()

        tapInScroll("Widgets & no ads")
        waitFor("Preview · unlock to place them")
        galleryPictures()
        page("widget-gallery-locked")
        tapInScroll("Unlock")
        waitFor("Keep using the free version")
        screenshot("paywall")
    }

    @Test
    fun thePlanEditor() {
        resetApp(seed = true)
        launchApp()
        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        page("editor-by-date")
        tapInScroll("Pick a date")
        waitFor("Choose")
        screenshot("editor-calendar")
        tap("Cancel")
        tapInScroll("At a pace")
        page("editor-at-a-pace")
        tapInScroll("No deadline")
        page("editor-no-deadline")

        // A first plan, from a phone with nothing logged today.
        resetApp()
        launchApp()
        waitFor("Log first weight")
        page("day-one")
        tapInScroll("Set a goal", substring = true)
        waitFor("Target weight")
        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        screenshot("start-weight")
        show {
            DialogScaffold(visible = true, onDismiss = {}) {
                StartWeightDialog(
                    need = StartWeightNeed.CONFIRM_SYNCED, syncedKg = 141.7f, lastKnownKg = 142.4f,
                    unit = WeightUnit.LB, today = today, healthConnected = true, syncing = false,
                    startFrom = {
                        PlanDraft(150f, PlanMode.NO_DEADLINE, null, null, fromKg = 151f)
                            .startFrom(it, null, emptyList(), today)
                    },
                    onSyncNow = {}, onConfirm = {}, onDismiss = {},
                )
            }
        }
        screenshot("start-weight-synced")
    }

    @Test
    fun reminderAndHealth() {
        grantHealthPermissions()
        resetApp(seed = true, reminder = true)
        launchApp()
        tapTab("Settings")
        tapInScroll("Daily reminder")
        waitFor("Remind me to weigh in")
        page("reminder")
        compose.onNodeWithTag("reminderTime").performScrollTo().performClick()
        waitFor("Cancel")
        screenshot("reminder-clock")
        tap("Cancel")
        tapInScroll("Preview the notification")
        screenshot("reminder-preview")
        back()
        back()
        if (compose.onAllNodes(androidx.compose.ui.test.hasText("Health Connect")).fetchSemanticsNodes().isEmpty()) return
        tapInScroll("Health Connect")
        waitFor("Sync with Health Connect")
        page("health-connect")
        tapInScroll("Connect Health Connect")
        waitFor("Sync while the app is closed?")
        page("background-sync")
        back()
        tapInScroll("Health Connect")
        waitFor("Review permissions")
        page("health-connect-connected")
    }

    @Test
    fun theAccount() {
        val address = "delivered+e2e.screens.a-long-address@resend.dev"
        standInAccount()
        resetApp(seed = true)
        launchApp()
        tapTab("Settings")
        tapInScroll("Account & backup")
        waitFor("Create an account")
        page("account-signed-out")
        tap("Create an account")
        page("account-create")
        typeInto("EMAIL", address)
        typeInto("PASSWORD · AT LEAST 6 CHARACTERS", "screens-pass-1")
        tap("Create account")
        waitFor("Check your email")
        page("account-code")
        typeInto("CODE", waitForCode(address, "signup"))
        tap("Verify")
        waitFor("Back up your weights to this account?")
        screenshot("account-question")
        answerBackupQuestion(yes = false)
        waitFor("Verified")
        page("account-signed-in")
        // A copy this phone does not know, and the question which of the two to keep.
        server.holdsAnotherDevicesCopy(address)
        compose.onNodeWithTag("backupSwitch").performScrollTo().performClick()
        waitFor("The backup and this phone differ")
        screenshot("account-two-copies")
    }

    @Test
    fun whatAPlanCanComeTo() {
        resetApp(seed = true, behind = true, unlock = true)
        launchApp()
        waitForHome()
        screenshot("home-behind")

        resetApp(seed = true, missed = true, unlock = true)
        launchApp()
        waitFor("Time is up")
        page("missed")
        tapInScroll("Keep tracking")
        waitForHome()
        page("home-missed")

        // A plan that has stopped, whose card stands where the chart was.
        resetApp(seed = true, stopped = true, unlock = true)
        launchApp()
        waitFor("Suggested plan")
        page("home-stopped")
        tapTab("Plan")
        page("plan-stopped")

        plan(82f, 78f, startedDaysAgo = 40, days = 60, readings = 41)
        waitFor("You did it")
        page("reached")
        tapInScroll("Keep tracking")
        waitForHome()
        page("home-reached")
        tapTab("Plan")
        page("plan-reached")

        // The same two endings with three digits before the point.
        show { SuccessScreen(planInPounds(nowKg = 120f), onDismiss = {}, onNewGoal = {}) }
        page("reached-pounds")
        show { MissedScreen(planInPounds(nowKg = 141.7f), onDismiss = {}, onNewPlan = {}) }
        page("missed-pounds")
    }

    @Test
    fun otherPeople() {
        // Far from the goal, in pounds with three digits.
        plan(150f, 95f, startedDaysAgo = 60, days = 600, readings = 61, unit = WeightUnit.LB, now = 144.2f)
        waitForHome()
        page("home-pounds")
        tapTab("Plan")
        page("plan-pounds")
        tapTab("History")
        screenshot("history-pounds")
        // Putting weight on.
        plan(58f, 65f, startedDaysAgo = 50, days = 180, readings = 51, now = 60.1f)
        waitForHome()
        page("home-gaining")
        // No deadline.
        plan(82f, 78f, startedDaysAgo = 50, days = null, readings = 51, now = 80.3f)
        waitForHome()
        page("home-no-deadline")
        tapTab("Plan")
        page("plan-no-deadline")
        // The first morning.
        plan(82f, 78f, startedDaysAgo = 0, days = 90, readings = 1, now = 82f)
        waitForHome()
        page("home-first-day")
        // Weights and no goal, one of them and then many.
        runBlocking {
            resetApp()
            repo.saveManualEntry(today, 82.4f)
        }
        launchApp()
        waitFor("No goal yet")
        page("home-one-weight")
        runBlocking {
            resetApp()
            repeat(20) {
                repo.mergeHealthConnectEntries(listOf(WeightEntry(today.minusDays(it * 2L), 82f - it * 0.1f, EntrySource.HEALTH_CONNECT)))
            }
        }
        launchApp()
        page("home-no-plan")
        tapTab("Plan")
        page("plan-none")
        tapTab("Settings")
        tapInScroll("Widgets & no ads")
        waitFor("Set a goal first")
        galleryPictures()
        page("widget-gallery-no-plan")
    }

    @Test
    fun theWelcomeAndTheAds() {
        // Settings as somebody sees it who has not paid and lives in Europe.
        google.answer = AdConsent.State(adsAllowed = true, choicesOffered = true)
        resetApp(seed = true)
        launchApp()
        waitForHome()
        page("home-with-ad")
        tapTab("Settings")
        waitFor("Ad privacy choices")
        node("Ad privacy choices").performScrollTo()
        screenshot("settings-ads")

        resetApp()
        runBlocking { repo.updateSettings { it.copy(onboardingComplete = false) } }
        launchApp()
        page("welcome")
        // The two steps after it, which only a phone with Health Connect is taken through.
        show { ConnectionPage(SyncState.OFF, nothingAllowed, refused = true, inWelcome = true) }
        page("welcome-health-connect")
        show { BackgroundPage(SyncState.OFF, refused = true, inWelcome = true) }
        page("welcome-background-sync")
    }
}
