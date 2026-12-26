package tech.idct.weighttracker.e2e

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.uiautomator.By
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.StartWeightNeed
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.HealthState
import tech.idct.weighttracker.ui.PlanDraft
import tech.idct.weighttracker.ui.SyncState
import tech.idct.weighttracker.ui.chart.WeightChart
import tech.idct.weighttracker.ui.screens.BottomSheetScaffold
import tech.idct.weighttracker.ui.screens.CalendarPanel
import tech.idct.weighttracker.ui.screens.DialogScaffold
import tech.idct.weighttracker.ui.screens.MissedScreen
import tech.idct.weighttracker.ui.screens.OnboardingScreen
import tech.idct.weighttracker.ui.screens.PaywallSheet
import tech.idct.weighttracker.ui.screens.PlanScreen
import tech.idct.weighttracker.ui.screens.ReminderScreen
import tech.idct.weighttracker.ui.screens.RemoveGoalDialog
import tech.idct.weighttracker.ui.screens.SettingsScreen
import tech.idct.weighttracker.ui.screens.StartWeightDialog
import tech.idct.weighttracker.ui.screens.SuccessScreen
import tech.idct.weighttracker.ui.startFrom
import java.time.LocalDate

/**
 * What has to fit where there is little room for it, and what must not stretch where there is
 * much: the smallest phone still sold at one and a half times and twice the text size, and a
 * tablet on its side.
 *
 * `e2e/screens.py` photographs the same for somebody to look at. This holds what a picture shows
 * and nobody looks for: a button that is not there, a label cut off, a word or a figure broken
 * in two.
 */
class LayoutTest : E2eTestBase() {

    private val smallest = 320.dp to 569.dp
    private val largeText = listOf(1.5f, 2f)
    private val today = LocalDate.now()

    private fun small(fontScale: Float) = showApp(smallest.first, smallest.second, fontScale)

    // ---- what is checked ---------------------------------------------------

    private fun nodes(matcher: SemanticsMatcher, merged: Boolean = true): List<SemanticsNode> =
        compose.onAllNodes(matcher, useUnmergedTree = !merged).fetchSemanticsNodes()

    private fun layoutOf(node: SemanticsNode): TextLayoutResult? {
        val layouts = mutableListOf<TextLayoutResult>()
        instrumentation.runOnMainSync {
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        }
        return layouts.firstOrNull()
    }

    /** A date, a figure or a word: broken in two it is not read as one. */
    private val whole = Regex("""\d{4}-\d{2}-\d{2}|\d+\.\d+|\p{L}+""")

    /** A figure with its unit and nothing else, which belong on one line. */
    private val weight = Regex("""[\d.]+ (kg|lb)""")

    /** Not `hasVisualOverflow`, which is true of every text that is narrower than it might have been. */
    private fun isCut(layout: TextLayoutResult): Boolean {
        val lines = 0 until layout.lineCount
        return layout.multiParagraph.height > layout.size.height + 1.5f ||
            layout.didOverflowHeight ||
            lines.any { layout.isLineEllipsized(it) } ||
            lines.any { layout.getLineRight(it) - layout.getLineLeft(it) > layout.size.width + 1.5f }
    }

    private fun faults(layout: TextLayoutResult): List<String> {
        val text = layout.layoutInput.text.text
        fun broken(part: IntRange) = layout.getLineForOffset(part.first) != layout.getLineForOffset(part.last)
        return buildList {
            if (isCut(layout)) add("\"$text\" is cut")
            // An address has no spaces to break at.
            if ('@' !in text) whole.findAll(text).filter { broken(it.range) }.forEach { add("\"${it.value}\" is broken in two") }
            if (weight.matches(text) && layout.lineCount > 1) add("\"$text\" is on ${layout.lineCount} lines")
        }
    }

    private fun inAPreview(node: SemanticsNode): Boolean =
        generateSequence(node) { it.parent }
            .any { it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("widget-") == true }

    private fun assertTextsAreWhole(where: String) {
        val faults = nodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), merged = false)
            // What a preview draws is the widget's own layout, and the widgets have their own tests.
            .filterNot(::inAPreview)
            .mapNotNull(::layoutOf)
            .flatMap(::faults)
        assertTrue("$where: ${faults.joinToString("; ")}", faults.isEmpty())
    }

    private fun SemanticsNode.name(): String =
        config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
            ?: "a control without a name"

    /** All of the control is in sight, and §12's 44 dp of it. */
    private fun assertInReach(where: String, node: SemanticsNode) {
        val name = "$where: \"${node.name()}\""
        val height = node.size.height / density
        assertTrue("$name is $height dp high", height >= TOUCH_DP)
        assertEquals("$name is cut off by the window", node.size.height.toFloat(), node.boundsInRoot.height, 1.5f)
    }

    /** A screen: its texts are whole, and every control on it can be scrolled into sight. */
    private fun assertScreen(where: String) {
        compose.waitForIdle()
        assertTextsAreWhole(where)
        val controls = compose.onAllNodes(hasClickAction())
        // A list draws its rows as they come into sight, so there is none to scroll to.
        val list = nodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollToIndex)).isNotEmpty()
        repeat(controls.fetchSemanticsNodes().size) { i ->
            if (!list) runCatching { controls[i].performScrollTo() }
            val node = controls[i].fetchSemanticsNode()
            if (!list || node.boundsInRoot.height == node.size.height.toFloat()) assertInReach(where, node)
        }
    }

    /** A sheet or a dialog: its texts are whole, and [buttons] are in sight without scrolling. */
    private fun assertPanel(where: String, vararg buttons: String) {
        compose.waitForIdle()
        assertTextsAreWhole(where)
        buttons.forEach { label ->
            // By its text first: the dark area behind a panel is called "Close" as well.
            val button = nodes(hasText(label) and hasClickAction())
                .ifEmpty { nodes(hasContentDescription(label) and hasClickAction()) }.singleOrNull()
            assertTrue("$where: \"$label\" is not there", button != null)
            assertInReach(where, button!!)
        }
    }

    private fun back() {
        device.pressBack()
        compose.waitForIdle()
    }

    // ---- the smallest phone ------------------------------------------------

    @Test
    fun sheetsAndDialogsKeepTheirButtons() = largeText.forEach { scale ->
        val at = "at ${scale}x"
        resetApp(seed = true)
        small(scale)
        waitForHome()
        tapByDescription("Log weight")
        waitFor("Save")
        assertPanel("the log sheet $at", "Save")
        assertInReach("the log sheet $at", compose.onNodeWithTag("log-day").fetchSemanticsNode())
        compose.onNodeWithTag("key-7").performScrollTo().performClick()
        assertPanel("the log sheet $at with a digit", "Save")
        back()

        tapTab("History")
        tap(today.format(Format.monthDay))
        waitFor("Edit entry")
        assertPanel("the edit sheet $at", "Save changes", "Delete entry", "Lower by 0.1", "Raise by 0.1")
        tapByDescription("Delete entry")
        waitFor("Keep it")
        assertPanel("the question before a day is deleted $at", "Delete this entry", "Keep it")
        back()
        back()

        tapTab("Settings")
        tapInScroll("Delete all data")
        waitFor("Delete everything")
        assertPanel("the question before everything is deleted $at", "Delete everything", "Keep my data")
        screenshot("delete-all-$scale")
        back()

        tapInScroll("Widgets & no ads")
        waitFor("Preview · unlock to place them")
        compose.onNodeWithTag("widget-CHART").performScrollTo().performClick()
        waitFor("Not now")
        assertPanel("a locked widget $at", "Unlock widgets", "Not now")
        screenshot("widget-locked-$scale")
        back()

        // The gallery follows the unlock as it comes.
        runBlocking { repo.setUnlocked(true) }
        waitFor("Unlocked · ads off")
        compose.onNodeWithTag("widget-CHART").performScrollTo().performClick()
        waitFor("Add to home screen")
        assertPanel("an unlocked widget $at", "Add to home screen", "Close")
    }

    @Test
    fun theQuestionsOfTheAccountKeepTheirButtons() {
        standInAccount()
        largeText.forEach { scale ->
            val at = "at ${scale}x"
            val address = testEmail("layout-$scale")
            resetApp(seed = true)
            small(scale)
            openAccount()
            waitFor("Create an account")
            assertScreen("the sign-in form $at")
            signUp(address, "layout-pass-1")
            assertScreen("the code from the email $at")
            typeInto("CODE", waitForCode(address, "signup"))
            tap("Verify")
            waitFor("Not now")
            assertPanel("the offer to back up $at", "Back up", "Not now")
            screenshot("backup-question-$scale")
            tap("Not now")
            waitFor("Verified")
            assertScreen("the account $at")
            mapOf(
                "Restore from the backup" to "Restore everything",
                "Clear backed-up data" to "Delete the backup",
                "Delete account" to "Delete my account",
            ).forEach { (row, button) ->
                tapInScroll(row)
                waitFor(button)
                assertPanel("\"$row\" $at", button, "Cancel")
                tap("Cancel")
                waitUntilGone(button)
            }
            server.holdsAnotherDevicesCopy(address)
            compose.onNodeWithTag("backupSwitch").performScrollTo().performClick()
            waitFor("Decide later")
            assertPanel("two copies $at", "Keep the backup", "Keep this phone's data", "Decide later")
            screenshot("two-copies-$scale")
        }
    }

    /** The states that take a while to get into, drawn as they are. */
    @Test
    fun theRarerQuestionsKeepTheirButtons() = largeText.forEach { scale ->
        val at = "at ${scale}x"
        fun drawn(content: @Composable () -> Unit) =
            show(smallest.first, scale, smallest.second, content = content)

        fun startWeight(
            need: StartWeightNeed,
            synced: Float?,
            draft: PlanDraft = PlanDraft(100f, PlanMode.BY_DATE, today.plusYears(3), null, fromKg = 142.4f),
        ) = drawn {
            DialogScaffold(visible = true, onDismiss = {}) {
                StartWeightDialog(
                    need = need, syncedKg = synced, lastKnownKg = 142.4f, unit = WeightUnit.LB, today = today,
                    healthConnected = true, syncing = false,
                    startFrom = { draft.startFrom(it, null, emptyList(), today) },
                    onSyncNow = {}, onConfirm = {}, onDismiss = {},
                )
            }
        }

        fun lb(kg: Float) = Units.formatWithUnit(Units.asShown(kg, WeightUnit.LB), WeightUnit.LB)
        startWeight(StartWeightNeed.ASK, synced = null)
        assertPanel("today's weight $at", "Start from ${lb(142.4f)}", "Cancel")
        screenshot("start-weight-$scale")
        // The keypad opens below what is in sight, and comes into it down to its last row.
        compose.onNodeWithTag("start-weight").performScrollTo().performClick()
        compose.waitForIdle()
        assertInReach("the keypad $at", nodes(hasTestTag("key-0")).single())
        typeOnKeypad("30")
        assertPanel("today's weight being typed $at", "Start this plan", "Cancel")
        screenshot("start-weight-typed-$scale")

        startWeight(StartWeightNeed.CONFIRM_SYNCED, synced = 141.7f)
        assertPanel("a synced weight $at", "Start from ${lb(141.7f)}", "Enter a different weight")
        startWeight(StartWeightNeed.ASK, synced = null, PlanDraft(150f, PlanMode.NO_DEADLINE, null, null, fromKg = 151f))
        assertPanel("a plan turned round $at", "Start " + Format.planAim(142.4f, 150f, WeightUnit.LB), "Cancel")
        startWeight(
            StartWeightNeed.ASK, synced = null,
            PlanDraft(100f, PlanMode.BY_DATE, today.plusDays(9), null, fromKg = 101f),
        )
        assertPanel("a plan refused $at", "Cancel")
        assertInReach("why it is refused $at", nodes(hasText("The soonest date that would work", substring = true)).single())
        compose.onNodeWithTag("start-weight").performScrollTo()
        assertInReach("the weight that can be changed $at", nodes(hasTestTag("start-weight")).single())
        screenshot("start-weight-refused-$scale")

        drawn {
            DialogScaffold(visible = true, onDismiss = {}) {
                RemoveGoalDialog(141.7f, WeightUnit.LB, onConfirm = {}, onDismiss = {})
            }
        }
        assertPanel("removing the goal $at", "Remove goal", "Keep it")
        screenshot("remove-goal-$scale")

        drawn {
            BottomSheetScaffold(open = Unit, onDismiss = {}) {
                PaywallSheet(
                    price = "PLN 1,249.99", unreachable = false, takenBack = true,
                    message = "The purchase did not go through. Nothing was charged.", onBuy = {}, onDismiss = {},
                )
            }
        }
        assertPanel("the paywall $at", "Unlock for PLN 1,249.99", "Keep using the free version")
        screenshot("paywall-$scale")

        val october = LocalDate.of(2026, 10, 1)..LocalDate.of(2026, 10, 31)
        drawn { CalendarPanel(october.endInclusive, october, onPick = {}, onDismiss = {}) }
        assertPanel("the calendar $at", "Cancel", "Choose")
        // From the first day of its week to the last.
        val month = nodes(hasClickAction()).filter { Regex("""October \d+, 2026""") in it.name() }
        assertEquals("days in the calendar $at", 31, month.count { it.boundsInRoot.width > it.size.width - 1.5f })
        screenshot("calendar-$scale")
    }

    @Test
    fun everyScreenCanBeRead() = largeText.forEach { scale ->
        val at = "at ${scale}x"
        resetApp(seed = true, unlock = true)
        small(scale)
        waitForHome()
        assertScreen("Home $at")
        val chart = compose.onNodeWithTag("chart")
        chart.performScrollTo()
        screenshot("home-$scale")
        chart.performTouchInput { down(center) }
        compose.waitUntil(5_000) { nodes(hasTestTag("scrub")).isNotEmpty() }
        assertTextsAreWhole("Home with a day held $at")
        screenshot("home-held-$scale")
        chart.performTouchInput { up() }
        tapTab("History")
        assertScreen("History $at")
        tapTab("Settings")
        assertScreen("Settings $at")
        tapInScroll("Widgets unlocked")
        waitFor("Unlocked", substring = true)
        assertScreen("the gallery $at")
        tapTab("Plan")
        assertScreen("Plan $at")
        tap("Edit")
        listOf("By a date", "At a pace", "No deadline").forEach { mode ->
            tapInScroll(mode)
            assertScreen("the editor, ${mode.lowercase()}, $at")
        }

        resetApp(seed = true, missed = true)
        small(scale)
        waitFor("Time is up")
        assertScreen("a missed plan $at")
        tapInScroll("Keep tracking")
        waitForHome()
        assertScreen("Home after a missed plan $at")

        resetApp(seed = true, stopped = true)
        small(scale)
        waitFor("Suggested plan")
        assertScreen("Home with a stopped plan $at")

        resetApp()
        small(scale)
        waitFor("Log first weight")
        assertScreen("the first day $at")

        val drawn = mapOf<String, @Composable () -> Unit>(
            "the welcome" to { OnboardingScreen(onSignIn = {}, onContinueOffline = {}) },
            "Health Connect" to { ConnectionPage(SyncState.OFF, nothingAllowed, refused = true, inWelcome = true) },
            "background sync" to { BackgroundPage(SyncState.OFF, refused = true, inWelcome = true) },
            "the reminder" to {
                ReminderScreen(
                    AppUiState(loading = false, settings = AppSettings(reminderEnabled = true)),
                    notificationsBlocked = true, exactAlarmsDenied = true,
                    onBack = {}, onToggle = {}, onTime = {}, onQuickLog = {}, onPreview = {},
                    onOpenNotificationSettings = {}, onAllowExactAlarms = {},
                )
            },
        )
        drawn.forEach { (name, screen) ->
            show(smallest.first, scale, smallest.second, content = screen)
            assertScreen("$name $at")
        }
    }

    /**
     * The chart's card and the hint under it, with weights as wide as they get. The card was as
     * wide as the usual text needs, so at larger text the figure it is there for had gone.
     */
    @Test
    fun theChartIsReadUnderAFinger() {
        val heavy = planInPounds(nowKg = 141.7f)
        for (width in listOf(320.dp, 360.dp)) for (scale in listOf(1f, 1.3f, 1.5f, 2f)) {
            val at = "on $width at ${scale}x"
            show(width, scale, behind = heavy.stats?.behind == true) {
                WeightChart(heavy.entries, heavy.stats, heavy.settings.unit, heavy.today)
            }
            assertTextsAreWhole("the chart $at")
            val chart = compose.onNodeWithTag("chart")
            for (across in listOf(0.15f, 0.55f, 0.95f)) {
                chart.performTouchInput { down(Offset(this.width * across, height * 0.5f)) }
                compose.waitUntil(5_000) { nodes(hasTestTag("scrub")).isNotEmpty() }
                assertTextsAreWhole("the card at $across $at")
                val card = nodes(hasTestTag("scrub")).single().boundsInRoot
                val whole = chart.fetchSemanticsNode().boundsInRoot
                assertTrue("the card at $across $at: $card in $whole", card.left >= whole.left && card.right <= whole.right)
                assertTrue("the card at $across $at: $card in $whole", card.top >= whole.top && card.bottom <= whole.bottom)
                if (across == 0.95f) screenshot("scrub-${width.value.toInt()}-$scale")
                chart.performTouchInput { up() }
                compose.waitUntil(5_000) { nodes(hasTestTag("scrub")).isEmpty() }
            }
            val before = compose.onNodeWithTag("legend").fetchSemanticsNode().boundsInRoot.top
            chart.performTouchInput {
                pinch(
                    start0 = Offset(this.width * 0.5f, height * 0.5f), end0 = Offset(this.width * 0.2f, height * 0.5f),
                    start1 = Offset(this.width * 0.6f, height * 0.5f), end1 = Offset(this.width * 0.9f, height * 0.5f),
                )
            }
            compose.waitUntil(5_000) { nodes(hasText("tap a range to reset", substring = true)).isNotEmpty() }
            assertTextsAreWhole("the pinched chart $at")
            assertEquals("a pinch moves nothing $at", before, compose.onNodeWithTag("legend").fetchSemanticsNode().boundsInRoot.top, 0.5f)
        }
    }

    /** The three points of a plan stand beside each other where they can. */
    @Test
    fun datesAndPoundsStayOnOneLine() {
        val heavy = planInPounds(nowKg = 141.7f)
        val phones = listOf(320.dp, 360.dp, 393.dp)
        for (width in phones) for (scale in listOf(1f, 1.3f, 2f)) {
            val at = "on $width at ${scale}x"
            show(width, scale) { PlanScreen(heavy, onEdit = {}, onNewPlan = {}, onStartSuggested = {}, onLog = {}) }
            assertTextsAreWhole("the plan $at")
            if (scale == 1f) {
                val tops = listOf("Start", "Target").map { nodes(hasText(it)).first().boundsInRoot.top }
                assertEquals("Start and Target $at", tops[0], tops[1], 1f)
            }
            show(width, scale) { MissedScreen(heavy, onDismiss = {}, onNewPlan = {}) }
            assertTextsAreWhole("a missed plan $at")
            show(width, scale) { SuccessScreen(planInPounds(nowKg = 120f), onDismiss = {}, onNewGoal = {}) }
            assertTextsAreWhole("a reached goal $at")
        }
    }

    /** An address is one word, and one longer than its place takes a line of the row for itself. */
    @Test
    fun aLongAddressStaysBesideItsIcon() = largeText.forEach { scale ->
        val signedIn = AppSettings(signedInEmail = "a.reader.with.a.long.name@example.com", backupEnabled = true)
        show(320.dp, scale) {
            SettingsScreen(
                AppUiState(loading = false, settings = signedIn), HealthState(),
                onUnit = {}, onTheme = {}, onHealthConnect = {}, onBackgroundSync = {}, onReminder = {},
                onAccount = {}, onExportCsv = {}, onWidgets = {}, onDeleteAll = {},
            )
        }
        val (account, export) = listOf("Account & backup", "Export CSV").map {
            compose.onNodeWithText(it, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.left
        }
        assertEquals("both start beside their icon at ${scale}x", export, account, 1f)
        screenshot("long-address-$scale")
    }

    // ---- half a screen, and a whole tablet ---------------------------------

    /**
     * The upper half of a 411x914 dp phone. The system's lower bar is not in it, but it is in what
     * the test draws, so there is that much more of it.
     */
    @Test
    fun theLogSheetFitsHalfAScreen() {
        resetApp(seed = true)
        showApp(411.dp, 457.dp + GESTURE_BAR, 1f)
        waitForHome()
        tapByDescription("Log weight")
        waitFor("Save")
        val keys = "123456789.0".map(Char::toString).map { if (it == ".") "decimal point" else it }
        assertPanel("the log sheet in half a screen", "Save", "delete the last digit", *keys.toTypedArray())
        screenshot("log-half-screen")
        logWeightViaKeypad("79.4")
        waitUntilGone("Save")
    }

    /** Text at the top of a tab, which must not jump on the way from one to the next. */
    @Test
    fun theTitlesOfTheTabsStandAtOneHeight() {
        resetApp(seed = true)
        launchApp()
        val heights = listOf("History", "Plan", "Settings").associateWith { tab ->
            tapTab(tab)
            // The bar has the word as well, further down.
            nodes(hasText(tab), merged = false).minOf { it.boundsInRoot.top }
        }
        // To the pixel that rounding can make.
        assertTrue("$heights", heights.values.max() - heights.values.min() < 1.5f)
    }

    private fun assertNarrow(where: String, limit: Dp = 600.dp) {
        compose.waitForIdle()
        val wide = nodes(hasClickAction() or SemanticsMatcher.keyIsDefined(SemanticsProperties.Text))
            // The dark area behind a panel is as wide as the window, and has to be.
            .filterNot { it.name() == "Close" }
            .filter { it.size.width / density > limit.value + 0.5f }
        assertTrue("$where: ${wide.joinToString { "\"${it.name()}\" is ${it.size.width / density} dp" }}", wide.isEmpty())
    }

    /** From Android 16 a tablet on its side gives the app all of its width, whatever the app asks for. */
    @Test
    fun aTabletIsNotStretched() {
        resetApp(seed = true)
        showApp(1280.dp, 800.dp, 1f)
        waitForHome()
        assertNarrow("Home", limit = 568.dp)
        assertTheChartIsInSight()
        screenshot("tablet-home")
        tapByDescription("Log weight")
        waitFor("Save")
        assertNarrow("the log sheet")
        screenshot("tablet-log-sheet")
        back()
        tapTab("History")
        assertNarrow("History", limit = 568.dp)
        tapTab("Plan")
        assertNarrow("Plan", limit = 568.dp)
        tap("Edit")
        waitFor("Target weight")
        assertNarrow("the editor")
        back()
        tapTab("Settings")
        assertNarrow("Settings", limit = 568.dp)
        tapInScroll("Delete all data")
        waitFor("Delete everything")
        assertNarrow("a dialog")
        screenshot("tablet-dialog")
        back()
        openAccount()
        waitFor("Create an account")
        assertNarrow("the account")

        show(1280.dp, 1f, 800.dp) { ConnectionPage(SyncState.OFF, nothingAllowed, inWelcome = true) }
        assertNarrow("the welcome", limit = 480.dp)
        screenshot("tablet-health-connect")

        // One of two apps above each other: the window is wide and low.
        showApp(640.dp, 480.dp, 1f)
        waitForHome()
        assertTheChartIsInSight()
        screenshot("tablet-half-home")
    }

    private fun assertTheChartIsInSight() {
        val chart = compose.onNodeWithTag("chart").performScrollTo().fetchSemanticsNode()
        assertEquals("all of the chart is in sight", chart.size.height.toFloat(), chart.boundsInRoot.height, 1.5f)
    }

    /** With three buttons at the bottom of the screen the system's bar is twice as high. */
    @Test
    fun theEndingsStandAboveTheSystemsButtons() = withThreeButtons {
        resetApp(seed = true, missed = true)
        launchApp()
        waitFor("Time is up")
        assertAboveTheBar("Keep tracking")
        screenshot("missed-three-buttons")
        tapInScroll("Keep tracking")
        waitForHome()

        val reached = planInPounds(nowKg = 120f)
        resetApp()
        runBlocking {
            reached.entries.forEach { repo.saveManualEntry(it.date, it.kg) }
            repo.savePlan(checkNotNull(reached.plan))
        }
        launchApp()
        waitFor("You did it")
        assertAboveTheBar("Keep tracking")
        screenshot("reached-three-buttons")
    }

    private fun assertAboveTheBar(label: String) {
        val button = compose.onNode(hasText(label) and hasClickAction()).performScrollTo().fetchSemanticsNode()
        val (window, bar) = onActivity { activity ->
            val view = activity.window.decorView
            val insets = checkNotNull(ViewCompat.getRootWindowInsets(view))
            view.height to insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
        }
        assertTrue("the bar is only ${bar / density} dp high", bar / density > 40f)
        val end = button.positionInWindow.y + button.size.height
        assertTrue("\"$label\" ends at $end, and the bar begins at ${window - bar}", end <= window - bar)
    }

    private fun withThreeButtons(test: () -> Unit) {
        val bars = "com.android.internal.systemui.navbar"
        val before = Regex("""\[x] ($bars\.\w+)""").find(device.executeShellCommand("cmd overlay list"))?.groupValues?.get(1)
        fun use(overlay: String) {
            device.executeShellCommand("cmd overlay enable-exclusive --category $overlay")
            // The system's own windows are built again.
            SystemClock.sleep(3_000)
        }
        use("$bars.threebutton")
        try {
            test()
        } finally {
            use(before ?: "$bars.gestural")
        }
    }

    private companion object {
        /** WtDimens.touchTarget. */
        const val TOUCH_DP = 44f
        val GESTURE_BAR = 24.dp
    }
}
