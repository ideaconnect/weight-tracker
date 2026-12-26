package tech.idct.weighttracker.e2e

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.MainActivity
import tech.idct.weighttracker.domain.Units
import tech.idct.weighttracker.domain.WeightUnit
import tech.idct.weighttracker.ui.Format
import tech.idct.weighttracker.ui.screens.BottomSheetScaffold
import tech.idct.weighttracker.ui.screens.DialogScaffold
import java.time.LocalDate

/** Sheets, dialogs and the message at the bottom: how they go, and what is left of them. */
class OverlayTest : E2eTestBase() {

    private val today: LocalDate = LocalDate.now()

    /** On the dark area above whatever is open. */
    private fun tapBesideIt() {
        compose.onNode(hasContentDescription("Close") and hasClickAction())
            .performTouchInput { click(Offset(width / 2f, 48.dp.toPx())) }
        compose.waitForIdle()
    }

    private fun openEntry(day: LocalDate) {
        tapInScroll(day.format(Format.monthDay))
        waitFor("Edit entry")
    }

    private fun assertFigure(figure: String) {
        compose.onNodeWithTag("edited-weight").assertTextContains(figure)
    }

    /** "No" to the question gives back the sheet as it was left, however it is said. */
    @Test
    fun theDarkAreaIsAWayBack() {
        resetApp(seed = true)
        launchApp()
        waitForHome()
        tapByDescription("Log weight")
        waitFor("Save")
        tapBesideIt()
        waitUntilGone("Save")

        tapTab("History")
        openEntry(today)
        tapByDescription("Lower by 0.1")
        assertFigure("79.1")
        listOf({ tap("Keep it") }, ::tapBesideIt).forEach { no ->
            tapByDescription("Delete entry")
            waitFor("Delete $today?")
            no()
            waitUntilGone("Delete $today?")
            waitFor("Edit entry")
            assertFigure("79.1")
        }
        tap("Save changes")
        waitUntilGone("Edit entry")
        assertEquals(79.1f, runBlocking { repo.entry(today)!!.kg })

        // The message lies where the next sheet has its buttons.
        waitFor("Entry saved")
        openEntry(today.minusDays(1))
        assertNotVisible("Entry saved")
        tapBesideIt()
        waitUntilGone("Edit entry")
        assertNotVisible("Entry saved")
    }

    /**
     * A tap on a widget brings another screen, and the sheet goes. The process ends, and what was
     * stepped in the sheet of one day is not on the sheet of another.
     */
    @Test
    fun aSheetEndsWithWhatItWasOpenedOn() {
        resetApp(seed = true, unlock = true)
        val yesterday = runBlocking { repo.entry(today.minusDays(1))!!.kg }
        launchApp()
        waitForHome()
        tapByDescription("Log weight")
        waitFor("Save")
        onActivity {
            it.startActivity(
                Intent(it, MainActivity::class.java).putExtra(MainActivity.EXTRA_ROUTE, MainActivity.ROUTE_WIDGETS),
            )
        }
        waitFor("Unlocked · ads off")
        waitUntilGone("Save")

        tapTab("History")
        openEntry(today)
        repeat(3) { tapByDescription("Lower by 0.1") }
        assertFigure("78.9")
        // What is left of a killed process is what Android saved for it.
        onActivity { it.viewModelStore.clear() }
        rebuildScreen()
        waitUntilGone("Edit entry")
        openEntry(today.minusDays(1))
        assertFigure(Units.format(yesterday, WeightUnit.KG))
    }

    /** What closes keeps its size and its words until it is gone, and answers nobody any more. */
    @Test
    fun aClosingPanelIsOnlyAPicture() {
        val scaffolds = listOf<@Composable (String?, @Composable (String) -> Unit) -> Unit>(
            { open, panel -> BottomSheetScaffold(open, onDismiss = {}, panel) },
            { open, panel -> DialogScaffold(open, onDismiss = {}, panel) },
        )
        for (scaffold in scaffolds) {
            var open by mutableStateOf<String?>("2026-12-26")
            var drawn: String? = null
            var place = Rect.Zero
            var taps = 0
            fun tapIt() = compose.onRoot().performTouchInput { click(place.center) }
            show {
                scaffold(open) { words ->
                    SideEffect { drawn = words }
                    DisposableEffect(Unit) { onDispose { drawn = null } }
                    Box(
                        Modifier
                            .size(200.dp)
                            .onGloballyPositioned { place = it.boundsInRoot() }
                            .clickable { taps++ },
                    )
                }
            }
            tapIt()
            compose.waitForIdle()
            assertEquals(1, taps)

            compose.mainClock.autoAdvance = false
            compose.runOnUiThread { open = null }
            compose.mainClock.advanceTimeBy(100)
            assertEquals("the words of what is closing", "2026-12-26", drawn)
            assertTrue("it has not shrunk: $place", place.width > 0f && place.height > 0f)
            tapIt()
            compose.mainClock.advanceTimeBy(50)
            assertEquals("a tap on what is closing", 1, taps)

            compose.mainClock.autoAdvance = true
            compose.waitForIdle()
            assertEquals("gone", null, drawn)
        }
    }
}
