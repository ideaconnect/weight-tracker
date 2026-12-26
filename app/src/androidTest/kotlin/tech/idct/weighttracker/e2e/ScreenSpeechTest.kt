package tech.idct.weighttracker.e2e

import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.data.ads.AdConsent
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.HealthState
import tech.idct.weighttracker.ui.SyncState
import tech.idct.weighttracker.ui.screens.BackgroundSyncScreen
import tech.idct.weighttracker.ui.screens.HealthConnectScreen
import tech.idct.weighttracker.ui.screens.HomeScreen
import tech.idct.weighttracker.ui.screens.NotificationPreview
import tech.idct.weighttracker.ui.screens.OnboardingScreen
import tech.idct.weighttracker.ui.screens.ReminderScreen
import tech.idct.weighttracker.ui.screens.SettingsScreen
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

    private val density get() = app.resources.displayMetrics.density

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

        // Settings has one more row for somebody who sees the banner in Europe.
        google.answer = AdConsent.State(adsAllowed = true, choicesOffered = true)
        resetApp(seed = true)
        launchApp()
        tapTab("Settings")
        waitFor("Ad privacy choices")
        check("Settings with the ad choices", spoken())

        withTheReminderOn(check)
        healthPages(check)
    }

    /**
     * The two pages about Health Connect in every state they have, and Home and Settings
     * beside them. Most of these need a permission that is missing, which a test cannot take
     * away from its own app.
     */
    private fun healthPages(check: (String, List<Spoken>) -> Unit) {
        val allowed = HealthState(
            available = true, readGranted = true, writeGranted = true,
            backgroundGranted = true, backgroundSupported = true, answered = true,
        )
        val nothingAllowed = allowed.copy(readGranted = false, writeGranted = false, backgroundGranted = false)

        @Composable
        fun Connection(sync: SyncState, health: HealthState, refused: Boolean = false, inWelcome: Boolean = false) =
            HealthConnectScreen(
                health, sync, refused, onConnect = {}, onOpenHealthConnect = {}, onDecline = {},
                onBack = {}.takeUnless { inWelcome },
            )

        @Composable
        fun Background(sync: SyncState, refused: Boolean = false, inWelcome: Boolean = false) =
            BackgroundSyncScreen(
                sync, refused, onAllow = {}, onOpenHealthConnect = {}, onDecline = {},
                onBack = {}.takeUnless { inWelcome },
            )

        fun page(name: String, lastButton: String, content: @Composable () -> Unit) {
            show(content = content)
            waitFor(lastButton)
            check(name, spoken())
            node(lastButton).performScrollTo()
            screenshot(name.replace(' ', '-'))
        }

        page("Health Connect in the welcome", "Not now, I'll log by hand") {
            Connection(SyncState.OFF, nothingAllowed, inWelcome = true)
        }
        page("Health Connect refused in the welcome", "Open Health Connect") {
            Connection(SyncState.OFF, nothingAllowed, refused = true, inWelcome = true)
        }
        page("Health Connect connected", "Turn Health Connect off") { Connection(SyncState.ON, allowed) }
        page("Health Connect without its permission", "Turn Health Connect off") {
            Connection(SyncState.NEEDS_PERMISSION, nothingAllowed)
        }
        page("Background sync in the welcome", "Only sync when I open the app") {
            Background(SyncState.OFF, inWelcome = true)
        }
        page("Background sync refused", "Open Health Connect") { Background(SyncState.OFF, refused = true) }
        page("Background sync on", "Turn background sync off") { Background(SyncState.ON) }
        page("Background sync not possible", "Only sync when I open the app") { Background(SyncState.UNSUPPORTED) }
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
        home(allowed)
        waitFor("Sync now")
        check("Home with a background sync", spoken())
        home(nothingAllowed)
        waitFor("Health Connect needs permission")
        check("Home without the permission", spoken())

        show {
            SettingsScreen(
                synced, allowed.copy(backgroundSupported = false), reminderBlocked = false,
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
    }

    private companion object {
        /** WtDimens.touchTarget, and WCAG 2.1 success criterion 2.5.5. */
        const val TARGET_DP = 44f
    }
}
