package tech.idct.weighttracker.e2e

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsConfiguration
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.uiautomator.By
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.ads.AdConsent
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.ChartRange
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.HealthState
import tech.idct.weighttracker.ui.SyncState
import tech.idct.weighttracker.ui.screens.HomeScreen
import tech.idct.weighttracker.ui.screens.MissedScreen
import tech.idct.weighttracker.ui.screens.NotificationPreview
import tech.idct.weighttracker.ui.screens.OnboardingScreen
import tech.idct.weighttracker.ui.screens.ReminderScreen
import tech.idct.weighttracker.ui.screens.SettingsScreen
import tech.idct.weighttracker.ui.screens.SuccessScreen
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * The one rule, in one place, for both speech tests.
 *
 * A screen reader says what is written. These are the characters it spells out
 * or swallows rather than reads: the true minus the app uses for a fall, the
 * approximation sign, the separator dot, the tolerance's plus-or-minus, the
 * multiplication sign in a zoom factor, the backspace glyph, and a spaced slash.
 * A bare percentage is the odd one out — grammatical, and still a percentage of
 * nothing.
 */
internal object Speech {
    fun readsAsSymbols(text: String): Boolean =
        text.any { it in "−≈·±×⌫" } ||
            text.contains(" / ") ||
            Regex("""^\d+%$""").matches(text)
}

/**
 * What the app says when it is read out rather than looked at, and whether its
 * controls can be hit.
 *
 * The widgets got this first (WidgetSpeechTest) and the app's own screens were
 * written the same way: tight, with the figures placed rather than labelled. Read
 * out, a history row was "09-08, 79.2, minus 0.2, Manual" — a date with no year,
 * a weight with no unit, a delta as a symbol and a source word with nothing to
 * attach to — and the backspace key on the log sheet's keypad was a control that
 * announced nothing at all.
 *
 * This walks the merged semantics tree, which is the tree an accessibility
 * service walks, over every screen the app has: the four the bottom bar reaches,
 * the log sheet, the three Settings leads to, the plan editor, and onboarding,
 * which is the one screen a first-time user cannot avoid.
 */
class ScreenSpeechTest : E2eTestBase() {

    private data class Spoken(
        val said: String,
        val fromDescription: Boolean,
        val clickable: Boolean,
        val widthDp: Float,
        val heightDp: Float,
    )

    /** Every node of the merged tree that has something to say or something to do. */
    private fun spoken(): List<Spoken> {
        val out = mutableListOf<Spoken>()
        walk(compose.onRoot().fetchSemanticsNode(), out)
        return out
    }

    private fun walk(node: SemanticsNode, out: MutableList<Spoken>) {
        val description = node.config.getOrNull(SemanticsProperties.ContentDescription)
            ?.joinToString(", ")?.takeIf { it.isNotBlank() }
        val text = node.config.getOrNull(SemanticsProperties.Text)
            ?.joinToString(" ") { it.text }?.takeIf { it.isNotBlank() }
        val clickable = node.config.getOrNull(SemanticsActions.OnClick) != null
        val said = description ?: text
        if (said != null || clickable) {
            // The node's own laid-out size, not `boundsInRoot`, which is clipped to
            // what is on screen. §12's 44 dp is a question about how big a control
            // was built, and a scrolling list always has one row straddling its edge:
            // History's did, at 395x0.4 dp, on a day when the seeded dates happened
            // to put a row there. Measuring the clipped box makes the rule fail or
            // pass on scroll offset — and it under-reports, so it could as easily
            // have hidden a row that really was too small.
            out += Spoken(
                said = said ?: "",
                fromDescription = description != null,
                clickable = clickable,
                widthDp = node.size.width / density,
                heightDp = node.size.height / density,
            )
        }
        node.children.forEach { walk(it, out) }
    }

    /**
     * Every screen in the app, each left in a state a person really meets. The
     * plan is seeded and the widgets unlocked, so the gallery and the editor have
     * something to show; onboarding needs the opposite and gets its own pass.
     */
    private fun eachScreen(check: (String, List<Spoken>) -> Unit) {
        resetApp(seed = true, unlock = true)
        launchApp()
        waitFor("Today's target")
        check("Home", spoken())

        compose.onNodeWithTag("chart").performTouchInput { down(center) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasTestTag("scrub")).fetchSemanticsNodes().isNotEmpty() }
        check("a day held on the chart", spoken())
        compose.onNodeWithTag("chart").performTouchInput { up() }

        listOf("History", "Plan", "Settings").forEach { tab ->
            tapTab(tab)
            compose.waitForIdle()
            check(tab, spoken())
        }

        // The three screens Settings leads to, each returned from by the back key.
        listOf(
            "Daily reminder" to "the reminder screen",
            "Account & backup" to "the account screen",
            "Widgets unlocked" to "the widget gallery",
        ).forEach { (row, screen) ->
            tapTab("Settings")
            tapInScroll(row)
            compose.waitForIdle()
            check(screen, spoken())
            device.pressBack()
            compose.waitForIdle()
        }

        // The plan editor, reached the way somebody changes a goal.
        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        check("the plan editor", spoken())
        device.pressBack()
        compose.waitForIdle()

        // And the log sheet, over whichever screen it opens on.
        tapTab("Home")
        tapByDescription("Log weight")
        waitFor("Log weight")
        check("the log sheet", spoken())
        compose.waitForIdle()

        // A stopped plan replaces the chart on Home and heads the Plan screen.
        resetApp(seed = true, stopped = true, unlock = true)
        launchApp()
        waitFor("Suggested plan")
        check("Home with a stopped plan", spoken())
        tapTab("Plan")
        waitFor("Suggested plan")
        check("Plan with a stopped plan", spoken())

        // Weights without a goal have a chart, and a card that offers one.
        resetApp()
        runBlocking { repo.saveManualEntry(LocalDate.now(), 82.4f) }
        launchApp()
        waitFor("No goal yet")
        check("Home without a goal", spoken())

        // Settings has one more row for somebody who sees the banner in Europe.
        google.answer = AdConsent.State(adsAllowed = true, choicesOffered = true)
        resetApp(seed = true)
        launchApp()
        tapTab("Settings")
        waitFor("Ad privacy choices")
        check("Settings with the ad choices", spoken())

        // The gallery before it is paid for has a button of its own, and a dialog for each widget.
        tapInScroll("Widgets & no ads")
        waitFor("Preview · unlock to place them")
        check("the locked gallery", spoken())
        compose.onNodeWithTag("widget-CHART").performScrollTo().performClick()
        waitFor("Not now")
        check("the dialog about a locked widget", spoken())

        withTheReminderOn(check)
        healthPages(check)

        show { MissedScreen(planInPounds(nowKg = 141.7f), onDismiss = {}, onNewPlan = {}) }
        check("a missed plan", spoken())
        show { SuccessScreen(planInPounds(nowKg = 120f), onDismiss = {}, onNewGoal = {}) }
        check("a reached goal", spoken())
    }

    /** The two pages about Health Connect in every state they have, and Home and Settings beside them. */
    private fun healthPages(check: (String, List<Spoken>) -> Unit) {
        fun page(name: String, lastButton: String, content: @Composable () -> Unit) {
            show(content = content)
            waitFor(lastButton)
            check(name, spoken())
            node(lastButton).performScrollTo()
            screenshot(name.replace(' ', '-'))
        }

        page("Health Connect in the welcome", "Not now, I'll log by hand") {
            ConnectionPage(SyncState.OFF, nothingAllowed, inWelcome = true)
        }
        page("Health Connect refused in the welcome", "Open Health Connect") {
            ConnectionPage(SyncState.OFF, nothingAllowed, refused = true, inWelcome = true)
        }
        page("Health Connect connected", "Turn Health Connect off") { ConnectionPage(SyncState.ON, healthAllowed) }
        page("Health Connect without its permission", "Turn Health Connect off") {
            ConnectionPage(SyncState.NEEDS_PERMISSION, nothingAllowed)
        }
        page("Background sync in the welcome", "Only sync when I open the app") {
            BackgroundPage(SyncState.OFF, inWelcome = true)
        }
        page("Background sync refused", "Open Health Connect") { BackgroundPage(SyncState.OFF, refused = true) }
        page("Background sync on", "Turn background sync off") { BackgroundPage(SyncState.ON) }
        page("Background sync not possible", "Only sync when I open the app") { BackgroundPage(SyncState.UNSUPPORTED) }
        waitFor("This phone can't read health data in the background")
        assertNotVisible("Allow background sync")

        val synced = AppUiState(
            loading = false, today = LocalDate.of(2026, 12, 26),
            entries = listOf(WeightEntry(LocalDate.of(2026, 12, 26), 79.2f, EntrySource.MANUAL)),
            settings = AppSettings(
                onboardingComplete = true, healthConnectEnabled = true, backgroundSyncEnabled = true, lastSyncAt = 0L,
            ),
        )
        fun home(health: HealthState) = show {
            HomeScreen(
                synced, syncing = false, health = health, onSettings = {}, onPlan = {}, onPlanEdit = {},
                onNewPlan = {}, onStartSuggested = {}, onHealthConnect = {}, onLog = {}, onSyncNow = {}, adSlot = {},
            )
        }
        home(healthAllowed)
        waitFor("Sync now")
        check("Home with a background sync", spoken())
        home(nothingAllowed)
        waitFor("Health Connect needs permission")
        check("Home without the permission", spoken())

        show {
            SettingsScreen(
                synced, healthAllowed.copy(backgroundSupported = false), reminderBlocked = false,
                onUnit = {}, onTheme = {}, onHealthConnect = {}, onBackgroundSync = {}, onReminder = {},
                onAccount = {}, onExportCsv = {}, onWidgets = {}, onDeleteAll = {},
            )
        }
        waitFor("Health Connect here can't read in the background")
        check("Settings on a phone that cannot read in the background", spoken())
    }

    private val reminderOn =
        AppUiState(loading = false, settings = AppSettings(onboardingComplete = true, reminderEnabled = true))

    @Composable
    private fun ReminderWithNotes() = ReminderScreen(
        reminderOn, notificationsBlocked = true, exactAlarmsDenied = true,
        onBack = {}, onToggle = {}, onTime = {}, onQuickLog = {}, onPreview = {},
        onOpenNotificationSettings = {}, onAllowExactAlarms = {},
    )

    /**
     * With the reminder on there is more to say, and more still where Android withholds
     * something, which a test cannot take back from its own app.
     */
    private fun withTheReminderOn(check: (String, List<Spoken>) -> Unit) {
        show { ReminderWithNotes() }
        waitFor("Open settings")
        waitFor("Allow exact alarms")
        check("the reminder screen with both notes", spoken())
        screenshot("reminder-with-both-notes")

        show {
            SettingsScreen(
                reminderOn, HealthState(), reminderBlocked = true,
                onUnit = {}, onTheme = {}, onHealthConnect = {}, onBackgroundSync = {}, onReminder = {},
                onAccount = {}, onExportCsv = {}, onWidgets = {}, onDeleteAll = {},
            )
        }
        waitFor("Daily reminder")
        check("Settings with the reminder blocked", spoken())

        show {
            NotificationPreview(
                at = LocalDateTime.of(2026, 8, 28, 8, 0), title = "Morning weigh-in",
                body = "Today's target is 79.6 kg. Yesterday you were 79.2 kg.",
                lastKnownKg = 79.2f, unit = WeightUnit.KG, quickLog = true, onDismiss = {},
            )
        }
        waitFor("Morning weigh-in", substring = true)
        check("the preview of the reminder", spoken())
    }

    /** Onboarding is the one screen a first-time user cannot avoid. */
    private fun onboarding(check: (String, List<Spoken>) -> Unit) {
        resetApp(seed = false)
        runBlocking { repo.updateSettings { it.copy(onboardingComplete = false) } }
        launchApp()
        compose.waitForIdle()
        check("onboarding", spoken())
    }

    /**
     * Nothing written as symbols is left to be read as symbols. The figures stay
     * as they are — they are what a sighted reader is there for — so what this
     * asks is that each one also carries the fact beside it in words.
     */
    @Test
    fun noScreenIsLeftReadingOutItsPunctuation() {
        val rule = { screen: String, nodes: List<Spoken> ->
            nodes.forEach { node ->
                if (!node.fromDescription && node.said.isNotBlank()) {
                    assertTrue(
                        "$screen: \"${node.said}\" would be read out as written, with no " +
                            "description to say it in words",
                        !Speech.readsAsSymbols(node.said),
                    )
                }
            }
        }
        eachScreen(rule)
        onboarding(rule)
    }

    /**
     * And every control says what it is. A button that announces nothing is the
     * one failure of this kind that stops somebody using the app rather than
     * merely puzzling them — the keypad's backspace key was exactly that.
     */
    @Test
    fun noControlIsLeftWithNothingToSay() {
        val rule = { screen: String, nodes: List<Spoken> ->
            val mute = nodes.filter { it.clickable && it.said.isBlank() && it.widthDp > 0f }
            assertTrue("$screen: ${mute.size} control(s) announce nothing", mute.isEmpty())
        }
        eachScreen(rule)
        onboarding(rule)
    }

    /**
     * §12 asks for 44 dp touch targets, which is also WCAG 2.1's enhanced target
     * size. A control smaller than that is hard to hit for anybody whose aim is
     * not exact, and it is measured here rather than trusted to the components,
     * because the ones that go wrong are the hand-built rows and chips.
     */
    @Test
    fun everyControlIsBigEnoughToHit() {
        val rule = { screen: String, nodes: List<Spoken> ->
            val small = nodes.filter {
                it.clickable && it.widthDp > 0f && it.heightDp > 0f &&
                    (it.widthDp < TARGET_DP || it.heightDp < TARGET_DP)
            }
            assertTrue(
                "$screen: " + small.joinToString("; ") {
                    "\"${it.said.take(30)}\" is %.0f×%.0f dp".format(it.widthDp, it.heightDp)
                },
                small.isEmpty(),
            )
        }
        eachScreen(rule)
        onboarding(rule)
    }

    // ---- which one is chosen ------------------------------------------------

    /** [options] are all there, in [role], and [chosen] is the only one of them that is selected. */
    private fun assertChosen(role: Role, chosen: String, vararg options: String) {
        val group = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, role))
            .fetchSemanticsNodes().map { it.config }
        fun nameOf(node: SemanticsConfiguration) =
            node.getOrNull(SemanticsProperties.ContentDescription)?.first()
                ?: node[SemanticsProperties.Text].first().text
        val found = group.filter { nameOf(it) in options }
        assertEquals("the choices", options.toSet(), found.map(::nameOf).toSet())
        assertEquals("chosen of ${options.toList()}", listOf(chosen), found.filter { it[SemanticsProperties.Selected] }.map(::nameOf))
    }

    /** The chosen one is a colour on screen, and a screen reader has to be told. */
    @Test
    fun everyChoiceSaysWhichOneIsChosen() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        val tabs = arrayOf("Home", "History", "Plan", "Settings")
        assertChosen(Role.Tab, "Home", *tabs)
        val ranges = ChartRange.entries.map { it.spoken }.toTypedArray()
        compose.onNodeWithTag("range-D30").performScrollTo().performClick()
        assertChosen(Role.RadioButton, ChartRange.D30.spoken, *ranges)

        tapTab("Settings")
        assertChosen(Role.Tab, "Settings", *tabs)
        assertChosen(Role.RadioButton, "Kilograms", "Kilograms", "Pounds")
        assertChosen(Role.RadioButton, "System", "Dark", "Light", "System")

        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        val modes = arrayOf("By a date", "At a pace", "No deadline")
        assertChosen(Role.RadioButton, "By a date", *modes)
        val dates = compose.onAllNodes(hasText("kg/wk", substring = true) and hasClickAction()).fetchSemanticsNodes()
        assertEquals("one date is chosen", 1, dates.count { it.config[SemanticsProperties.Selected] })
        // It opens the calendar, and is not one of the dates.
        val calendar = compose.onNode(hasText("Pick a date")).fetchSemanticsNode().config
        assertEquals(Role.Button, calendar[SemanticsProperties.Role])
        tapInScroll("At a pace")
        assertChosen(Role.RadioButton, "At a pace", *modes)
        tapInScroll("0.50")
        assertChosen(Role.RadioButton, "0.50", "0.25", "0.34", "0.50", "0.70")

        show { ReminderWithNotes() }
        assertChosen(Role.RadioButton, "08:00", "06:30", "07:00", "08:00", "21:00")
    }

    // ---- a panel over the screen --------------------------------------------

    /**
     * [pane] is announced, and neither [behind] nor anything else of the screen under it can be
     * reached. Its title is a text and not the name of a button around all of it.
     */
    private fun assertAlone(pane: String, vararg behind: String) {
        compose.waitForIdle()
        val panes = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
            .fetchSemanticsNodes().map { it.config[SemanticsProperties.PaneTitle] }
        assertEquals("what is announced", listOf(pane), panes)
        behind.forEach { assertTrue("\"$it\" can be reached behind \"$pane\"", !shows(it, substring = true)) }
        val around = compose.onAllNodes(hasText(pane) and hasClickAction()).fetchSemanticsNodes()
        assertTrue("\"$pane\" is inside a button", around.isEmpty())
    }

    @Test
    fun aPanelIsAllThereIsToReadWhileItIsOpen() {
        standInAccount()
        val address = testEmail("speech")
        createConfirmedUser(address, "speech-pass-1")
        resetApp(seed = true, signedIn = address to "speech-pass-1")
        launchApp()
        waitForHome()
        tapByDescription("Log weight")
        waitFor("Save")
        assertAlone("Log weight", Format.VS_LAST_WEEK, "History", "Settings")
        device.pressBack()
        waitForHome()

        tapTab("Settings")
        tapInScroll("Delete all data")
        val question = "Delete every entry and your plan?"
        waitFor(question)
        assertAlone(question, "UNITS", "History")
        // A tap on the panel is not one on the dark area around it.
        node(question).performClick()
        assertAlone(question)
        compose.onNode(hasContentDescription("Close")).performTouchInput { click(Offset(5f, 5f)) }
        waitUntilGone(question)
        assertTrue("the screen is back", shows("Delete all data"))

        tapInScroll("Account & backup")
        waitFor("Verified")
        tapInScroll("Delete account")
        waitFor("Delete my account")
        assertAlone("Delete this account?", "Verified", "Sign out")

        resetApp(seed = true, missed = true)
        launchApp()
        waitFor("Time is up")
        assertAlone("Time is up", Format.VS_LAST_WEEK, "History")
        tapInScroll("Keep tracking")
        waitForHome()
    }

    // ---- what changes while somebody listens --------------------------------

    /** [opensKeypad]: a figure that a tap opens the keypad for says so, and is no button otherwise. */
    private fun assertSaidWhenItChanges(what: SemanticsMatcher, opensKeypad: Boolean = false) {
        val node = compose.onNode(what).fetchSemanticsNode().config
        assertEquals("${what.description} is said when it changes", LiveRegionMode.Polite, node.getOrNull(SemanticsProperties.LiveRegion))
        val tap = node.getOrNull(SemanticsActions.OnClick)?.label
        assertEquals("what a tap on ${what.description} does", "type it".takeIf { opensKeypad }, tap)
        assertEquals("${what.description} is a button", opensKeypad, SemanticsActions.OnClick in node)
        val said = node.getOrNull(SemanticsProperties.ContentDescription)
            ?: node.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        assertTrue("$said is read as symbols", said.none(Speech::readsAsSymbols))
    }

    @Test
    fun whatChangesIsSaid() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        tapByDescription("Log weight")
        waitFor("Save")
        // An example of what to type is not said to be what was typed.
        assertSaidWhenItChanges(hasTestTag("typed-weight") and hasContentDescription("No weight typed yet"))
        "792".forEach { compose.onNodeWithTag("key-$it").performClick() }
        assertSaidWhenItChanges(hasTestTag("typed-weight") and hasText("792"))
        assertSaidWhenItChanges(hasText("Enter a weight between 20 and 400 kg"))
        compose.onNodeWithTag("key-⌫").performClick()
        logWeightViaKeypad(".2")
        waitFor("Logged 79.2 kg", substring = true)
        assertSaidWhenItChanges(hasText("Logged 79.2 kg", substring = true))

        tapTab("Plan")
        tap("Edit")
        waitFor("Target weight")
        tapByDescription("Lower by 0.5")
        assertSaidWhenItChanges(hasText("74.5") and hasText("kg"), opensKeypad = true)
    }

    /** The stepper of the start dialog is between a button that lowers and one that raises. */
    @Test
    fun theWeightAPlanStartsFromIsSaidAsItIsStepped() {
        resetApp()
        runBlocking { repo.saveManualEntry(LocalDate.now().minusDays(1), 82f) }
        launchApp()
        tapTab("Plan")
        tap("Set")
        waitFor("Target weight")
        tapInScroll("Start this plan")
        waitFor("What do you weigh today?")
        assertAlone("What do you weigh today?", "Target weight")
        tapByDescription("Raise by 1.0")
        assertSaidWhenItChanges(hasTestTag("start-weight") and hasText("83.0"), opensKeypad = true)
        // A step is not a choice.
        val step = compose.onNode(hasContentDescription("Raise by 1.0")).fetchSemanticsNode().config
        assertEquals(Role.Button, step[SemanticsProperties.Role])
        assertTrue("a step is never chosen", SemanticsProperties.Selected !in step)
    }

    /** In Android's own tree, where a description of the field would stand in the place of its text. */
    @Test
    fun aFieldSaysItsNameAndWhatWasTyped() {
        standInAccount()
        resetApp(seed = true)
        launchApp()
        openAccount()
        tap("Create an account")
        typeInto("EMAIL", "somebody@example.com")
        val fields = device.findObjects(By.clazz("android.widget.EditText"))
        assertEquals("fields", 2, fields.size)
        val (email, password) = fields
        assertEquals("somebody@example.com", email.text)
        assertTrue("the first field has its label", email.hasObject(By.text("EMAIL")))
        assertTrue("the second field has its label", password.hasObject(By.desc("PASSWORD, AT LEAST 6 CHARACTERS")))
        fields.forEach { assertEquals("a description of the field", null, it.contentDescription) }
        val own = compose.onNodeWithTag("EMAIL", useUnmergedTree = true).fetchSemanticsNode().config
        assertTrue("the field is described over its text", SemanticsProperties.ContentDescription !in own)
    }

    /** The large time is three texts and a tap on them opens a clock, which none of them says. */
    @Test
    fun theReminderTimeSaysThatItCanBeChanged() {
        show { ReminderWithNotes() }
        val time = compose.onNode(hasContentDescription("Reminder time, 08:00")).fetchSemanticsNode().config
        assertEquals("Change the time", time[SemanticsActions.OnClick].label)
        assertEquals(Role.Button, time[SemanticsProperties.Role])
        listOf("Open settings", "Allow exact alarms").forEach { link ->
            val node = compose.onNode(hasText(link) and hasClickAction()).fetchSemanticsNode().config
            assertEquals(link, Role.Button, node[SemanticsProperties.Role])
        }
    }

    /** The words beside a switch wrap, and the switch keeps its width. */
    @Test
    fun theReminderSwitchIsThereAtTheLargestTextOnTheNarrowestPhone() {
        show(width = 320.dp, fontScale = 2f) { ReminderWithNotes() }
        listOf("reminderSwitch", "quickLogSwitch").forEach { tag ->
            val width = compose.onNodeWithTag(tag).fetchSemanticsNode().size.width / density
            assertTrue("$tag is $width dp wide", width >= TARGET_DP)
        }
        screenshot("reminder-320dp-text-200")
    }

    /** The way out of the first screen is at its end, below everything the largest text pushes down. */
    @Test
    fun theWelcomeCanBeLeftAtTheLargestTextOnTheNarrowestPhone() {
        show(width = 320.dp, fontScale = 2f) { OnboardingScreen(onSignIn = {}, onContinueOffline = {}) }
        listOf("Sign in or create account", "Continue offline").forEach { way ->
            node(way).performScrollTo().assertIsDisplayed()
        }
        screenshot("welcome-320dp-text-200")
    }

    /**
     * A history row is one sentence rather than four fragments, and it names the
     * day, the weight with its unit, the change and where the reading came from.
     */
    @Test
    fun aHistoryRowIsReadAsASentence() {
        resetApp(seed = true, unlock = true)
        launchApp()
        tapTab("History")
        compose.waitForIdle()
        val rows = spoken().map { it.said }.filter { it.contains("entered by hand") }
        assertTrue("no history row read as a sentence: ${spoken().map { it.said }}", rows.isNotEmpty())
        val shaped = Regex("""^\d{4}-\d{2}-\d{2}, [\d.]+ kg, .+, (entered by hand|from Health Connect)$""")
        rows.forEach { row ->
            assertTrue("a history row is not a sentence: \"$row\"", shaped.matches(row))
        }
        // And what a double tap does, which the pencil at its end shows to everybody else.
        val row = compose.onAllNodes(hasContentDescription(rows.first())).onFirst().fetchSemanticsNode()
        assertEquals("edit", row.config[SemanticsActions.OnClick].label)
    }

    private companion object {
        /** WtDimens.touchTarget, and WCAG 2.1 success criterion 2.5.5. */
        const val TARGET_DP = 44f
    }
}
