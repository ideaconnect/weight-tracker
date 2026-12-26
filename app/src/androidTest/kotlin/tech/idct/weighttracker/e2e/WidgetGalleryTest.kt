package tech.idct.weighttracker.e2e

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.domain.AppSettings
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.Unlock
import tech.idct.weighttracker.ui.AppUiState
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.screens.WidgetsScreen
import tech.idct.weighttracker.widget.SamplePlan
import tech.idct.weighttracker.widget.WidgetData
import tech.idct.weighttracker.widget.WidgetKind
import tech.idct.weighttracker.widget.WidgetUpdater
import java.util.concurrent.ConcurrentHashMap

/** The gallery in the app: what it shows of each plan, and where it leads. */
class WidgetGalleryTest : E2eTestBase() {

    private fun stateOf(data: WidgetData, unlocked: Boolean = true) = AppUiState(
        loading = false,
        entries = data.entries,
        plan = data.plan,
        settings = AppSettings(unit = data.unit, onboardingComplete = true),
        unlock = Unlock(unlocked = unlocked),
        today = data.today,
    )

    /** The texts of each picture, in the gallery's order. */
    private fun written(): List<List<String>> = galleryPictures().map { picture ->
        WidgetViews.texts(picture).map { it.text.toString() }
    }

    /**
     * The gallery had drawings of its own, and they drifted from the widgets. It shows the
     * widgets now: of the reader's plan where that has something to draw, and else of the
     * suggested plan or of a sample, which it says.
     */
    @Test
    fun theGalleryShowsTheWidgetsOfEveryPlan() {
        val states = WidgetStates.kilograms
        var state by mutableStateOf(stateOf(states.running))
        show { WidgetsScreen(state = state, onTapWidget = {}, onUnlock = {}, onSetGoal = {}) }

        fun shows(own: WidgetData, drawn: WidgetData, samples: Int, name: String) {
            state = stateOf(own)
            compose.waitForIdle()
            val expected = WidgetKind.entries.map { it to widgetTexts(it, drawn) }
            pollUntil(timeoutMs = 15_000, intervalMs = 200) { written() == expected.map { (_, texts) -> texts } }
            assertEquals(name, samples, compose.onAllNodesWithText("Sample").fetchSemanticsNodes().size)
            compose.onNodeWithTag("widget-CHART").performScrollTo()
            screenshot("gallery-$name")
        }

        val own = setOf("running", "behind", "out-of-reach", "reached", "undated", "gain", "no-reading")
        states.all.filterKeys { it in own }.forEach { (name, data) -> shows(data, data, samples = 0, name) }
        shows(WidgetStates.pounds.running, WidgetStates.pounds.running, samples = 0, "pounds")

        val suggested = states.stopped.stats!!.suggestion!!.plan
        shows(
            states.stopped,
            states.stopped.copy(
                plan = suggested, stats = PlanMath.stats(suggested, states.stopped.entries, states.stopped.today),
            ),
            samples = 0, "stopped",
        )
        assertTrue(shows("These show the suggested one.", substring = true))

        val sample = SamplePlan.data(WidgetStates.TODAY)
        shows(states.missed, sample, samples = 6, "missed")
        assertTrue(shows("These show a sample plan.", substring = true))
        shows(states.noPlan, sample, samples = 6, "no-plan")
        assertTrue(shows("The ones below show a sample plan.", substring = true))
    }

    private fun widgetTexts(kind: WidgetKind, data: WidgetData): List<String> {
        val picture = galleryPictures()[kind.ordinal]
        val density = app.resources.displayMetrics.density
        val cell = (picture.width / density).toInt() to (picture.height / density).toInt()
        return WidgetViews.texts(WidgetViews.inflate(WidgetViews.Shot(kind, cell, data))).map { it.text.toString() }
    }

    /**
     * Glance tells Compose of its changes on the thread it composes on, and there the screen's
     * own animations are read as well. Off the main thread that met an animation that was just
     * being changed, and ended the app. It is far too rare to wait for, so what is held here is
     * the thread.
     */
    @Test
    fun theWidgetsAreComposedOnTheMainThread() {
        val glance = ConcurrentHashMap.newKeySet<String>()
        val watching = Snapshot.registerApplyObserver { _, _ ->
            val thread = Thread.currentThread()
            if (thread.stackTrace.any { it.className.startsWith("androidx.glance.") }) glance += thread.name
        }
        try {
            show { WidgetsScreen(stateOf(WidgetStates.kilograms.running), onTapWidget = {}, onUnlock = {}, onSetGoal = {}) }
            galleryPictures()
        } finally {
            watching.dispose()
        }
        assertEquals(setOf("main"), glance.toSet())
    }

    /** On a narrow screen at twice the text size, and nothing of the gallery's own is cut. */
    @Test
    fun theGalleryFitsANarrowScreenAtLargeText() {
        show(width = 320.dp, fontScale = 2f) {
            WidgetsScreen(
                state = stateOf(WidgetStates.pounds.noPlan, unlocked = false),
                onTapWidget = {}, onUnlock = {}, onSetGoal = {},
            )
        }
        galleryPictures().forEachIndexed { i, picture ->
            val kind = WidgetKind.entries[i]
            val screen = 320 * app.resources.displayMetrics.density
            assertTrue("$kind is ${picture.width} px wide", picture.width in 1..screen.toInt())
            val card = compose.onNodeWithTag("widget-${kind.name}").fetchSemanticsNode().size.width
            assertEquals("the card of $kind is as wide as the widget on it", picture.width, card)
        }
        screenshot("gallery-narrow")
        val unlock = compose.onNode(hasText("Unlock")).fetchSemanticsNode().boundsInRoot
        assertTrue("the button beside the title: $unlock", unlock.width >= 44 * app.resources.displayMetrics.density)
        val badges = listOf("Sample", "Locked").map {
            compose.onAllNodesWithText(it).fetchSemanticsNodes().first().size.height
        }
        assertEquals("each on one line", badges.first(), badges.last())
        listOf("Set a goal", "4×1 · Glance", "2×1 · Glance").forEach { text ->
            compose.onNode(hasText(text)).performScrollTo().assertIsDisplayed()
        }
        screenshot("gallery-narrow-end")
    }

    /** It said to set a goal first, and had no way to. */
    @Test
    fun withoutAPlanTheGalleryLeadsToTheEditor() {
        resetApp(unlock = true)
        launchApp()
        openWidgetGallery()
        waitFor("Set a goal first")
        screenshot("gallery-without-a-plan")
        tapInScroll("Set a goal")
        waitFor("Target weight")
        screenshot("the-editor")
        device.pressBack()
        waitFor("Set a goal first")
    }

    /** The way back from placing one, which the launcher takes when it is done. */
    @Test
    fun afterPlacingAWidgetTheAppIsBackAtTheGallery() {
        resetApp(seed = true, unlock = true)
        startAppByIntent()
        waitForHome()
        app.startActivity(
            Intent(app, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_ROUTE, MainActivity.ROUTE_WIDGETS),
        )
        waitFor("Unlocked · ads off")
        assertEquals("and with every size to choose from", WidgetKind.entries.size, galleryPictures().size)
        device.pressBack()
        waitForHome()
    }

    /** Before the unlock a preview leads to what it is for, and after it to the launcher. */
    @Test
    fun aLockedPreviewLeadsToTheUnlock() {
        resetApp(seed = true)
        launchApp()
        tapTab("Settings")
        tapInScroll("Widgets & no ads")
        waitFor("Preview · unlock to place them")
        assertTrue(shows(Format.LOCK_SCREEN_NOTE, substring = true))
        galleryPictures()
        compose.onNodeWithTag("widget-GLANCE").performScrollTo().performClick()
        waitFor("Widgets are part of the unlock")
        assertTrue(shows("The 4×1 glance needs the one-time unlock", substring = true))
        screenshot("what-the-unlock-is-for")
        tap("Unlock widgets")
        waitFor("Keep using the free version")
        assertTrue("the lock screen is not promised to everybody", shows(Format.LOCK_SCREEN_OFFER))
        screenshot("paywall")
        device.pressBack()

        runBlocking { repo.setUnlocked(true) }
        waitFor("Unlocked · ads off")
        compose.onNodeWithTag("widget-GLANCE").performScrollTo().performClick()
        waitFor("Add the 4×1 glance")
        assertTrue(shows("Add to home screen"))
    }

    /** Some launchers take no widget from an app, and a button that does nothing would not say so. */
    @Test
    fun aLauncherThatTakesNoWidgetsIsNamed() {
        WidgetUpdater.pinsForTests = false
        resetApp(seed = true, unlock = true)
        launchApp()
        openWidgetGallery()
        compose.onNodeWithTag("widget-RING").performScrollTo().performClick()
        waitFor("Add to home screen")
        tap("Add to home screen")
        waitFor("Your launcher doesn't support adding widgets from apps")
        waitUntilGone("Add to home screen")
        screenshot("a-launcher-without-widgets")
    }
}
