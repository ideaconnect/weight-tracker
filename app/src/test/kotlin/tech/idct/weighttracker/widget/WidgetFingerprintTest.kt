package tech.idct.weighttracker.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMath
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/**
 * [WidgetData.fingerprint] is what lets [WidgetUpdater] decline to repaint, so what
 * it leaves out is what a widget can be caught showing. §8's triggers overlap — a
 * save syncs, a sync backs up, each asks for a repaint — and one run of the widget
 * scenarios drew the same six pictures six times in twelve seconds.
 *
 * The rule is only ever trusted for ten seconds and never across a process, so the
 * cost of a miss is bounded; even so, everything the pictures are drawn from has to
 * be in here, and the day above all. A widget that does not notice midnight is the
 * fault this repository has been bitten by most (CLAUDE.md, "Redrawing a widget does
 * not move it on to a new day"), and a fingerprint without the date would put it
 * back with the whole ten seconds' worth of a skip.
 */
class WidgetFingerprintTest {

    private val start = LocalDate.of(2026, 7, 1)
    private val today = LocalDate.of(2026, 8, 27)

    private val plan = Plan(
        startDate = start,
        startKg = 82.4f,
        targetKg = 75.0f,
        mode = PlanMode.BY_DATE,
        targetDate = LocalDate.of(2026, 11, 30),
        ratePerWeek = null,
    )

    private val history = listOf(
        WeightEntry(start, 82.4f, EntrySource.MANUAL),
        WeightEntry(today, 79.2f, EntrySource.MANUAL),
    )

    private fun data(
        entries: List<WeightEntry> = history,
        plan: Plan? = this.plan,
        today: LocalDate = this.today,
        unit: WeightUnit = WeightUnit.KG,
        dark: Boolean = true,
        unlocked: Boolean = true,
        followsSystem: Boolean = false,
        fontScale: Float = 1f,
    ) = WidgetData(
        unlocked = unlocked,
        unit = unit,
        dark = dark,
        followsSystem = followsSystem,
        fontScale = fontScale,
        plan = plan,
        stats = plan?.let { PlanMath.stats(it, entries, today) },
        entries = entries,
        today = today,
    )

    /** The same snapshot twice is the same string, or nothing is ever skipped. */
    @Test
    fun `an unchanged snapshot fingerprints the same`() {
        assertEquals(data().fingerprint(), data().fingerprint())
    }

    /**
     * The one that matters. Nothing in the database changes at midnight and every
     * number on a widget does.
     */
    @Test
    fun `tomorrow is a different fingerprint, with nothing else changed`() {
        assertNotEquals(data().fingerprint(), data(today = today.plusDays(1)).fingerprint())
    }

    /** A weigh-in, which is the trigger §8 names first. */
    @Test
    fun `a new reading changes it`() {
        val logged = history + WeightEntry(today.plusDays(1), 79.0f, EntrySource.MANUAL)
        assertNotEquals(data().fingerprint(), data(entries = logged).fingerprint())
        // And correcting today's, which changes no count and no date.
        val corrected = history.dropLast(1) + WeightEntry(today, 79.9f, EntrySource.MANUAL)
        assertNotEquals(data().fingerprint(), data(entries = corrected).fingerprint())
        // Including where it only changes where the reading came from: §4's rule is
        // that a manual entry outranks a synced one, and the reminder's card says so.
        val synced = history.dropLast(1) + WeightEntry(today, 79.2f, EntrySource.HEALTH_CONNECT)
        assertNotEquals(data().fingerprint(), data(entries = synced).fingerprint())
    }

    /** The plan itself, and the three settings a widget is drawn from. */
    @Test
    fun `the plan, the unit, the theme and the entitlement all change it`() {
        val base = data().fingerprint()
        assertNotEquals(base, data(plan = plan.copy(targetKg = 74.0f)).fingerprint())
        assertNotEquals(base, data(plan = plan.copy(targetDate = LocalDate.of(2026, 12, 31))).fingerprint())
        assertNotEquals(base, data(plan = null).fingerprint())
        assertNotEquals(base, data(unit = WeightUnit.LB).fingerprint())
        assertNotEquals(base, data(dark = false).fingerprint())
        assertNotEquals(base, data(unlocked = false).fingerprint())
    }

    /** The phone's own two settings, which no table of the app knows about. */
    @Test
    fun `the phone's text size and its dark mode change it`() {
        val base = data(followsSystem = true)
        assertNotEquals(base.fingerprint(), base.copy(fontScale = 1.3f).fingerprint())
        assertNotEquals(base.fingerprint(), base.copy(dark = false).fingerprint())
        assertNotEquals("Dark, chosen, is not System in the dark", data().fingerprint(), base.fingerprint())
    }

    /**
     * The status colour is §6's whole message, and it turns without anything being
     * logged — the plan line crosses the reader while they stand still. It is a
     * derived field, so it has to be named here rather than inferred from the rows.
     */
    @Test
    fun `crossing the plan line changes it`() {
        val ahead = data(today = start.plusDays(57))
        val behind = data(today = start.plusDays(92))
        assertNotEquals(ahead.fingerprint(), behind.fingerprint())
        assertEquals(false, ahead.behind)
        assertEquals(true, behind.behind)
    }
}
