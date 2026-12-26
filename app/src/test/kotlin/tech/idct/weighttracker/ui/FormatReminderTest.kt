package tech.idct.weighttracker.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tech.idct.weighttracker.domain.EntrySource
import tech.idct.weighttracker.domain.Plan
import tech.idct.weighttracker.domain.PlanMode
import tech.idct.weighttracker.domain.WeightEntry
import tech.idct.weighttracker.domain.WeightUnit
import java.time.LocalDate

/**
 * Section 9 body, state by state. The plan is §5's worked example: 82.4 kg on
 * 2026-07-01 → 75.0 by 2026-11-30; on day 57 the plan line is at 79.6 kg.
 */
class FormatReminderTest {

    private val start = LocalDate.of(2026, 7, 1)
    private val today = LocalDate.of(2026, 8, 27)
    private val kg = WeightUnit.KG

    private val plan = Plan(
        startDate = start,
        startKg = 82.4f,
        targetKg = 75.0f,
        mode = PlanMode.BY_DATE,
        targetDate = LocalDate.of(2026, 11, 30),
        ratePerWeek = null,
    )

    private fun entry(date: LocalDate, weight: Float) = WeightEntry(date, weight, EntrySource.MANUAL)

    /** The only weight a card can meet for today: one typed by hand means no card. */
    private fun synced(weight: Float) = WeightEntry(today, weight, EntrySource.HEALTH_CONNECT)

    private fun body(entries: List<WeightEntry>, plan: Plan? = this.plan) =
        Format.reminderBody(entries, plan, kg, today)

    @Test
    fun `no entries at all`() {
        assertEquals("Log today's weight to start the chart.", body(emptyList()))
        assertEquals("Log today's weight to start the chart.", body(emptyList(), plan = null))
    }

    /**
     * PLAN/02: before the weigh-in the card states the two numbers and passes no
     * verdict. Both of these used to carry one — "0.4 kg ahead", "0.7 kg behind" —
     * against a target the reader has not had a chance to hit yet.
     */
    @Test
    fun `the morning card states the target, and judges nothing`() {
        assertEquals(
            "Today's target is 79.6 kg. Yesterday you were 79.2 kg.",
            body(listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.2f))),
        )
        // The same sentence whichever side of the line yesterday fell: the reader
        // has both numbers and the difference is theirs to read.
        assertEquals(
            "Today's target is 79.6 kg. Yesterday you were 80.1 kg.",
            body(listOf(entry(start, 82.4f), entry(today.minusDays(1), 80.1f))),
        )
    }

    /**
     * The case the ticket was written from. A seven-day plan at 0.14 kg a day read
     * "You're 0.1 kg behind plan." on all seven mornings — including the ones after
     * a day that ended exactly on the line — because today's target is always one
     * day's step below yesterday's weight. §12: the app never scolds, and a plan
     * followed to the gram must never be told it is behind before the scale.
     */
    @Test
    fun `a steep plan is not scolded every morning`() {
        val steep = Plan(
            startDate = start,
            startKg = 82.0f,
            targetKg = 81.0f,
            mode = PlanMode.BY_DATE,
            targetDate = start.plusDays(7),
            ratePerWeek = null,
        )
        // Every morning of a week walked exactly down the line, 0.14 kg at a time.
        (1..6).forEach { day ->
            val on = start.plusDays(day.toLong())
            val entries = (0..day).map { entry(start.plusDays(it.toLong()), 82.0f - 0.142857f * it) }
            val card = Format.reminderBody(entries, steep, kg, on.plusDays(1))
            assertTrue(card, card.startsWith("Today's target is "))
            assertFalse("day $day scolded: $card", card.contains("behind"))
        }
    }

    /**
     * Within the 0.05 kg that decides "behind", on either side of the line, the
     * margin is not a verdict. The line is at 79.6 kg on day 57; a hair under it
     * used to read "You're 0.0 kg behind plan." — the wrong word over a number
     * that says nothing, on most mornings of a plan going exactly to plan.
     */
    @Test
    fun `on the line is on plan, not zero behind`() {
        // The rule still governs every card that does carry a verdict — which, since
        // PLAN/02, means the ones built on a reading older than yesterday and the
        // ones built on today's own.
        val onTheLine = listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.6f), synced(79.6f))
        assertEquals("Health Connect has 79.6 kg for today. You're on plan.", body(onTheLine))
        val hairUnder = listOf(entry(start, 82.4f), synced(79.66f))
        assertEquals("Health Connect has 79.7 kg for today. You're on plan.", body(hairUnder))
        // And past the threshold the words come back, with the number.
        val past = listOf(entry(start, 82.4f), synced(79.7f))
        assertEquals("Health Connect has 79.7 kg for today. You're 0.1 kg behind plan.", body(past))
    }

    /**
     * And a reading older than yesterday keeps its verdict, because then the drift
     * is the news rather than the calendar. `temporal-reminder` pins the same thing
     * on a real clock: a card on day 71 off a reading from day 56 says "behind".
     */
    @Test
    fun `a week-old entry is not yesterday, and still gets a verdict`() {
        val entries = listOf(entry(start, 82.4f), entry(LocalDate.of(2026, 8, 20), 80.3f))
        assertEquals("You're 0.7 kg behind plan. Last logged 80.3 kg on 2026-08-20.", body(entries))
    }

    /** A plan a week outside its band has stopped, and has no target for today. */
    @Test
    fun `a stopped plan offers the next one instead of a margin`() {
        val entries = listOf(entry(start, 82.4f), entry(LocalDate.of(2026, 8, 20), 81.0f))
        assertEquals(
            "Your plan has stopped. A new one is ready in the app. Last logged 81.0 kg on 2026-08-20.",
            body(entries),
        )
    }

    /**
     * The reported bug: the reminder said the weight had already been provided on a
     * morning when it had not been. What it had was a Health Connect record for
     * today — sync fills the gaps (§4), and the reminder syncs before it posts — so
     * the app was reporting somebody else's figure as the user's own answer. The
     * record is still worth stating; it is stated as what it is.
     */
    @Test
    fun `a synced weight for today is attributed, not claimed as the users own`() {
        val entries = listOf(
            entry(start, 82.4f),
            WeightEntry(today, 79.2f, EntrySource.HEALTH_CONNECT),
        )
        assertEquals(
            "Health Connect has 79.2 kg for today. You're 0.4 kg ahead of plan.",
            body(entries),
        )
    }

    /** And the inline Log field stays, so the real number can go in over it. */
    @Test
    fun `only an entry made by hand counts as having logged today`() {
        assertFalse(Format.loggedByHandToday(emptyList(), today))
        assertFalse(
            Format.loggedByHandToday(
                listOf(WeightEntry(today, 79.2f, EntrySource.HEALTH_CONNECT)), today,
            )
        )
        assertFalse(
            "yesterday is not today",
            Format.loggedByHandToday(listOf(entry(today.minusDays(1), 79.2f)), today),
        )
        assertTrue(Format.loggedByHandToday(listOf(entry(today, 79.2f)), today))
    }

    @Test
    fun `day zero of a plan is not zero ahead`() {
        val fresh = plan.copy(startDate = today, targetDate = today.plusDays(152))
        assertEquals("Your plan starts from today. Yesterday you were 82.4 kg.", body(listOf(entry(today.minusDays(1), 82.4f)), fresh))
    }

    @Test
    fun `no deadline`() {
        val open = plan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.2f))
        assertEquals("4.2 kg to your goal. Yesterday you were 79.2 kg.", body(entries, open))
    }

    @Test
    fun `target date passed`() {
        val lapsed = plan.copy(targetDate = LocalDate.of(2026, 8, 1))
        val entries = listOf(
            entry(start, 82.4f), entry(LocalDate.of(2026, 7, 30), 75.6f), entry(today.minusDays(1), 75.5f),
        )
        assertEquals(
            "The target date has passed — 0.5 kg to your goal. Yesterday you were 75.5 kg.",
            body(entries, lapsed),
        )
    }

    @Test
    fun `goal reached`() {
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 75.0f))
        assertEquals("You're holding 75.0 kg. Yesterday you were 75.0 kg.", body(entries))
    }

    /**
     * PLAN/04: §9's card follows the plan's state, and a reached plan's state is a
     * level being held. Drift back over it and the card says so, in the same words
     * and at the same threshold the rest of the app uses.
     */
    @Test
    fun `over the goal after reaching it`() {
        val entries = listOf(
            entry(start, 82.4f),
            entry(today.minusDays(2), 74.9f),
            entry(today.minusDays(1), 75.6f),
        )
        assertEquals(
            "You're 0.6 kg over your goal of 75.0 kg. Yesterday you were 75.6 kg.",
            body(entries),
        )
    }

    /** Home and the held-goal card say "3.0 kg under" on the same morning. */
    @Test
    fun `under the goal after reaching it`() {
        val entries = listOf(
            entry(start, 82.4f),
            entry(today.minusDays(20), 75.0f),
            entry(today.minusDays(1), 72.0f),
        )
        assertEquals(
            "You're 3.0 kg under your goal of 75.0 kg. Yesterday you were 72.0 kg.",
            body(entries),
        )
    }

    @Test
    fun `a goal reached without a deadline is held as well`() {
        val open = plan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        val entries = listOf(entry(start, 82.4f), synced(75.0f))
        assertEquals("Health Connect has 75.0 kg for today. You're holding 75.0 kg.", body(entries, open))
    }

    @Test
    fun `no plan, only the last weigh-in`() {
        assertEquals("Yesterday you were 79.2 kg.", body(listOf(entry(today.minusDays(1), 79.2f)), plan = null))
    }

    @Test
    fun `pounds`() {
        val entries = listOf(entry(start, 82.4f), entry(today.minusDays(1), 79.2f))
        assertEquals(
            "Today's target is 175.5 lb. Yesterday you were 174.6 lb.",
            Format.reminderBody(entries, plan, WeightUnit.LB, today),
        )
    }

    @Test
    fun `last weigh-in helper`() {
        assertNull(Format.lastWeighIn(emptyList(), today, kg))
        assertNull(Format.lastWeighIn(listOf(entry(today, 79.2f)), today, kg))
        assertEquals("Yesterday you were 79.2 kg", Format.lastWeighIn(listOf(entry(today.minusDays(1), 79.2f)), today, kg))
        assertEquals(
            "Last logged 79.2 kg on 2026-08-01",
            Format.lastWeighIn(listOf(entry(LocalDate.of(2026, 8, 1), 79.2f)), today, kg),
        )
    }

    @Test
    fun `rejected reply`() {
        assertEquals("Not saved — enter a weight between 20 and 400 kg.", Format.rejectedWeight(kg))
    }

    // ---- the collapsed line ----------------------------------------------------------

    private fun line(
        entries: List<WeightEntry>,
        plan: Plan? = this.plan,
        unit: WeightUnit = kg,
        on: LocalDate = today,
    ) = Format.reminderLine(entries, plan, unit, on)

    /**
     * Every state the card can be posted in, and both numbers in it wherever they fit. The
     * sentences of [Format.reminderBody] lost the second one: the shade shows one line.
     */
    @Test
    fun `the collapsed line has the plan's number and the weight beside it`() {
        val yesterday = today.minusDays(1)
        val before = LocalDate.of(2026, 8, 20)
        fun off(date: LocalDate, weight: Float) = listOf(entry(start, 82.4f), entry(date, weight))
        val gain = plan.copy(startKg = 58f, targetKg = 65f)
        val open = plan.copy(mode = PlanMode.NO_DEADLINE, targetDate = null)
        val fresh = plan.copy(startDate = today, targetDate = today.plusDays(152))
        val lapsed = plan.copy(targetDate = LocalDate.of(2026, 8, 1))
        val keptUp = listOf(entry(start, 82.4f), entry(LocalDate.of(2026, 7, 30), 75.6f))

        assertEquals("Log today's weight to start the chart.", line(emptyList()))
        assertEquals("79.2 kg yesterday", line(off(yesterday, 79.2f), plan = null))
        assertEquals("79.2 kg on 08-20", line(off(before, 79.2f), plan = null))
        val lastYear = listOf(entry(today.minusYears(1), 79.2f))
        assertEquals("a year ago the month and the day are not enough", "79.2 kg on 2025-08-27", line(lastYear, plan = null))

        assertEquals("Target 79.6 kg, 79.2 kg yesterday", line(off(yesterday, 79.2f)))
        assertEquals("0.7 kg behind plan, 80.3 kg on 08-20", line(off(before, 80.3f)))
        assertEquals("0.4 kg ahead of plan, 79.2 kg synced", line(listOf(entry(start, 82.4f), synced(79.2f))))
        assertEquals("On plan, 79.6 kg on 08-20", line(off(before, 79.6f)))
        assertEquals("Starting from today, 82.4 kg yesterday", line(listOf(entry(yesterday, 82.4f)), fresh))

        // Up is the good side here, and the target is a weight all the same.
        assertEquals("Target 60.6 kg, 60.1 kg yesterday", line(listOf(entry(start, 58f), entry(yesterday, 60.1f)), gain))
        assertEquals(
            "0.5 kg behind plan, 60.1 kg on 08-25",
            line(listOf(entry(start, 58f), entry(today.minusDays(2), 60.1f)), gain),
        )

        assertEquals("4.2 kg to the goal, 79.2 kg yesterday", line(off(yesterday, 79.2f), open))
        // Where the two are too long, the day of the weight goes and not the weight.
        val far = open.copy(startKg = 135f, targetKg = 84f)
        assertEquals("101.4 lb to the goal, 286.6 lb", line(listOf(entry(start, 135f), entry(yesterday, 130f)), far, WeightUnit.LB))
        assertEquals("Plan stopped, 81.0 kg on 08-20", line(off(before, 81.0f)))
        // The goal is the level to hold, so it is what the weight is read against.
        assertEquals("Goal 75.0 kg, 74.9 kg yesterday", line(off(yesterday, 74.9f)))
        assertEquals(
            "Goal 75.0 kg, 75.6 kg yesterday",
            line(listOf(entry(start, 82.4f), entry(today.minusDays(2), 74.9f), entry(yesterday, 75.6f))),
        )
        // Two numbers of its own already, so the weight waits for the whole card.
        assertEquals("Target date passed, 0.5 kg to go", line(keptUp + entry(yesterday, 75.5f), lapsed))
    }

    /** A line that is cut is the fault, so its length is a promise, in both units. */
    @Test
    fun `the collapsed line always fits`() {
        val heavy = plan.copy(startKg = 142f, targetKg = 130f)
        val gain = plan.copy(startKg = 58f, targetKg = 65f)
        val plans = listOf(plan, heavy, gain).flatMap {
            listOf(it, it.copy(mode = PlanMode.NO_DEADLINE, targetDate = null), it.copy(targetDate = today.minusDays(9)))
        } + null
        val lines = plans.flatMap { plan ->
            val from = plan?.startKg ?: 82.4f
            val to = plan?.targetKg ?: 75f
            listOf(0L, 1L, 6L, 40L).flatMap { daysAgo ->
                (-2..12).flatMap { step ->
                    val last = WeightEntry(
                        today.minusDays(daysAgo), from + (to - from) * step / 10f,
                        if (daysAgo == 0L) EntrySource.HEALTH_CONNECT else EntrySource.MANUAL,
                    )
                    WeightUnit.entries.map { line(listOf(entry(start, from), last), plan, it) }
                }
            }
        }
        val tooLong = lines.filter { it.length > Format.REMINDER_LINE_CHARS }
        assertEquals("too long for one line", emptyList<String>(), tooLong)
        // The rest is a plan that is over or not begun, or the weight alone without a plan.
        val oneNumber = lines.filter { Regex("""\d+\.\d (kg|lb)""").findAll(it).count() < 2 }
        val words = listOf("On plan", "Plan stopped", "Target date passed", "Starting from today")
        assertEquals(
            "a number is missing", emptyList<String>(),
            oneNumber.filterNot { line -> words.any(line::startsWith) || Regex("""^\d+\.\d (kg|lb) (yesterday|synced|on \S+)$""").matches(line) },
        )

        // On a phone 360 dp wide only what follows the numbers may be cut.
        val lost = lines.filter { it.substringBeforeLast(" yesterday").substringBeforeLast(" synced").substringBeforeLast(" on ").length > 31 }
        assertEquals("a number at the end of the line", setOf<String>(), lost.filterNot { it.startsWith("Target date passed") }.toSet())
    }
}
