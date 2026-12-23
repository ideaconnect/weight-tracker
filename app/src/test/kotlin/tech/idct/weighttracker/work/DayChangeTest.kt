package tech.idct.weighttracker.work

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

/**
 * What day it is, as one answer.
 *
 * PLAN/01: the view model used to keep a date flow of its own, ticking at midnight,
 * with a comment saying "re-subscription on resume restarts the flow, so a return
 * from the background also picks up the current day". It does not. `ui` is shared
 * with `WhileSubscribed(5_000)`, so a return inside five seconds never unsubscribes
 * and never re-subscribes — a person switching apps for a moment across midnight
 * kept yesterday's plan line, and so did a phone correcting its clock while the app
 * sat in the recents.
 *
 * `LocalDate.now()` cannot be faked here — the app deliberately tests dates by moving
 * a real emulator's clock (`TemporalTest`), not by injecting one — so what is pinned
 * is the wiring: several people now say what day it is, and saying it twice on the
 * same day has to cost nothing, or every resume would redraw the world.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class DayChangeTest {

    /**
     * The conflation the whole design leans on. [DayChange.markToday] is called on
     * every resume and on every tick of the view model's midnight loop; if a repeat
     * emitted, each of those would push a new [tech.idct.weighttracker.ui.AppUiState]
     * through the combine and recompose the screen for nothing.
     */
    @Test
    fun `saying the same day twice emits once`() = runTest {
        val seen = mutableListOf<LocalDate>()
        val collector = launch { DayChange.today.toList(seen) }
        testScheduler.runCurrent()

        repeat(5) { DayChange.markToday() }
        testScheduler.runCurrent()
        collector.cancel()

        assertEquals("one day, one emission", 1, seen.size)
        assertEquals(LocalDate.now(), seen.single())
    }

    /**
     * And it is a StateFlow, so a subscriber that arrives late is told the day
     * immediately rather than waiting for the next midnight. That is what makes
     * reading it from the view model safe: the screen has a date before anything
     * has happened.
     */
    @Test
    fun `a late subscriber is told the day at once`() = runTest {
        DayChange.markToday()
        assertEquals(LocalDate.now(), DayChange.today.value)

        val seen = mutableListOf<LocalDate>()
        val collector = launch { DayChange.today.toList(seen) }
        testScheduler.runCurrent()
        collector.cancel()

        assertEquals(listOf(LocalDate.now()), seen)
    }
}
