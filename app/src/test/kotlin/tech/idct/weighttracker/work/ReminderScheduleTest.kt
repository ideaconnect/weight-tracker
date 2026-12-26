package tech.idct.weighttracker.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** Section 9: one reminder a day — and the day's reminder is not dropped by a process start. */
class ReminderScheduleTest {

    private val eight = LocalTime.of(8, 0)
    private val today = LocalDate.of(2026, 8, 29)
    private val todayAtEight = LocalDateTime.of(today, eight)

    @Test
    fun `before the time, today`() {
        val now = LocalDateTime.of(today, LocalTime.of(7, 30))
        assertEquals(todayAtEight, ReminderSchedule.nextTrigger(now, eight))
    }

    @Test
    fun `at the time exactly, tomorrow`() {
        assertEquals(todayAtEight.plusDays(1), ReminderSchedule.nextTrigger(todayAtEight, eight))
    }

    @Test
    fun `after the time with nothing armed, tomorrow`() {
        val now = LocalDateTime.of(today, LocalTime.of(8, 20))
        assertEquals(todayAtEight.plusDays(1), ReminderSchedule.nextTrigger(now, eight))
    }

    @Test
    fun `armed for today and never delivered, still today`() {
        // The inexact alarm was pending at 08:20 when the app was opened: keep it.
        val now = LocalDateTime.of(today, LocalTime.of(8, 20))
        assertEquals(
            todayAtEight,
            ReminderSchedule.nextTrigger(now, eight, armedAt = todayAtEight, deliveredAt = todayAtEight.minusDays(1)),
        )
    }

    @Test
    fun `armed for today and already delivered, tomorrow`() {
        // The 08:00 alarm reached the receiver; the reschedule inside it must not re-fire.
        val now = LocalDateTime.of(today, LocalTime.of(8, 0, 1))
        assertEquals(
            todayAtEight.plusDays(1),
            ReminderSchedule.nextTrigger(now, eight, armedAt = todayAtEight, deliveredAt = todayAtEight),
        )
    }

    @Test
    fun `missed by more than the grace, tomorrow`() {
        // The phone was off until 10:30: that day's reminder is gone, not late.
        val now = LocalDateTime.of(today, LocalTime.of(10, 30))
        assertEquals(
            todayAtEight.plusDays(1),
            ReminderSchedule.nextTrigger(now, eight, armedAt = todayAtEight, deliveredAt = null),
        )
    }

    @Test
    fun `armed for a different time today, the new time tomorrow`() {
        // The user moved the reminder from 09:00 to 08:00 at 08:20: nothing was
        // missed, so it must not fire right away.
        val now = LocalDateTime.of(today, LocalTime.of(8, 20))
        val armedForNine = LocalDateTime.of(today, LocalTime.of(9, 0))
        assertEquals(
            todayAtEight.plusDays(1),
            ReminderSchedule.nextTrigger(now, eight, armedAt = armedForNine, deliveredAt = null),
        )
    }

    @Test
    fun `a late-evening reminder missed by an hour is still delivered after midnight`() {
        // 23:30 reminder, phone off from 23:00, back at 00:30: yesterday's is due.
        val halfPastEleven = LocalTime.of(23, 30)
        val yesterdayAt = LocalDateTime.of(today.minusDays(1), halfPastEleven)
        val now = LocalDateTime.of(today, LocalTime.of(0, 30))
        assertEquals(
            yesterdayAt,
            ReminderSchedule.nextTrigger(now, halfPastEleven, armedAt = yesterdayAt, deliveredAt = yesterdayAt.minusDays(1)),
        )
        // ...but not once it was delivered, and not after the grace has run out.
        assertEquals(
            LocalDateTime.of(today, halfPastEleven),
            ReminderSchedule.nextTrigger(now, halfPastEleven, armedAt = yesterdayAt, deliveredAt = yesterdayAt),
        )
        assertEquals(
            LocalDateTime.of(today, halfPastEleven),
            ReminderSchedule.nextTrigger(
                LocalDateTime.of(today, LocalTime.of(1, 45)), halfPastEleven, armedAt = yesterdayAt, deliveredAt = null,
            ),
        )
    }

    @Test
    fun `armed for yesterday, tomorrow`() {
        val now = LocalDateTime.of(today, LocalTime.of(8, 20))
        assertEquals(
            todayAtEight.plusDays(1),
            ReminderSchedule.nextTrigger(now, eight, armedAt = todayAtEight.minusDays(1), deliveredAt = null),
        )
    }

    // ---- the chain: armed, delivered, written down and armed again ------------------

    /** The alarm and its mirror, kept exactly as the receiver and a process start keep them. */
    private class Chain(private var time: LocalTime) {
        var armedAt: LocalDateTime? = null
        private var deliveredAt: LocalDateTime? = null

        /** What a process start, a restart of the phone and a change of the time all do. */
        fun arm(now: LocalDateTime): LocalDateTime =
            ReminderSchedule.nextTrigger(now, time, armedAt, deliveredAt).also { armedAt = it }

        fun changeTime(now: LocalDateTime, to: LocalTime): LocalDateTime {
            time = to
            return arm(now)
        }

        fun deliver(now: LocalDateTime): LocalDateTime {
            ReminderSchedule.delivered(now, armedAt)?.let { deliveredAt = it }
            return arm(now)
        }
    }

    /**
     * Without the exact-alarm grant Android may deliver a 23:30 alarm at 00:20. Written down
     * as the day it arrived on, it counted as missed and was armed in the past, which fires
     * at once: again every few seconds until the grace ran out.
     */
    @Test
    fun `an evening reminder delivered after midnight comes once`() {
        val halfPastEleven = LocalTime.of(23, 30)
        val chain = Chain(halfPastEleven)
        chain.arm(LocalDateTime.of(today.minusDays(1), LocalTime.of(20, 0)))
        assertEquals(LocalDateTime.of(today.minusDays(1), halfPastEleven), chain.armedAt)

        var now = LocalDateTime.of(today, LocalTime.of(0, 20))
        assertEquals(LocalDateTime.of(today, halfPastEleven), chain.deliver(now))
        // And whatever starts the process in the next two hours leaves it there.
        repeat(24) {
            now = now.plusMinutes(5)
            assertEquals(LocalDateTime.of(today, halfPastEleven), chain.arm(now))
        }
        // The evening's own one is not taken for the one that came at night.
        assertEquals(
            LocalDateTime.of(today.plusDays(1), halfPastEleven),
            chain.deliver(LocalDateTime.of(today, LocalTime.of(23, 45))),
        )
    }

    /** The 08:00 card has come. The one at 21:00 is another one, and a process start keeps it. */
    @Test
    fun `a time moved from the morning to the evening still comes tonight`() {
        val nine = LocalTime.of(21, 0)
        val tonight = LocalDateTime.of(today, nine)
        val chain = Chain(eight)
        chain.arm(LocalDateTime.of(today, LocalTime.of(7, 0)))
        chain.deliver(todayAtEight.plusSeconds(1))

        assertEquals(tonight, chain.changeTime(LocalDateTime.of(today, LocalTime.of(10, 0)), nine))
        // Android is still holding the inexact alarm when the app is opened at 21:10.
        assertEquals(tonight, chain.arm(tonight.plusMinutes(10)))
        assertEquals(tonight.plusDays(1), chain.deliver(tonight.plusMinutes(20)))
    }

    /** A phone switched on again at 10:30: the alarm moved on first, and tomorrow's is not used up. */
    @Test
    fun `an alarm that was moved on while it was on its way records nothing`() {
        val chain = Chain(eight)
        chain.arm(LocalDateTime.of(today, LocalTime.of(7, 0)))
        val late = LocalDateTime.of(today, LocalTime.of(10, 30))
        assertEquals(todayAtEight.plusDays(1), chain.arm(late))
        assertEquals(todayAtEight.plusDays(1), chain.deliver(late))
        // Tomorrow the inexact alarm is late, and a process start must not drop it.
        assertEquals(todayAtEight.plusDays(1), chain.arm(todayAtEight.plusDays(1).plusMinutes(20)))
    }

    /** The phone's clock was two minutes fast and the network puts it right just after 08:00. */
    @Test
    fun `a clock put back over the reminder does not bring it twice`() {
        val chain = Chain(eight)
        chain.arm(LocalDateTime.of(today, LocalTime.of(7, 0)))
        chain.deliver(todayAtEight)
        assertEquals(todayAtEight.plusDays(1), chain.arm(todayAtEight.minusMinutes(2)))
    }

    /** The phone was a day ahead, and is put right after that day's card came. */
    @Test
    fun `a date put back leaves the real morning its reminder`() {
        val chain = Chain(eight)
        val tomorrowAtEight = todayAtEight.plusDays(1)
        chain.arm(tomorrowAtEight.minusHours(1))
        chain.deliver(tomorrowAtEight)
        assertEquals(tomorrowAtEight, chain.arm(todayAtEight.plusMinutes(30)))
    }

    // ---- the snooze -----------------------------------------------------------------

    @Test
    fun `a snooze survives a restart for as long as its card would make sense`() {
        val nine = LocalDateTime.of(today, LocalTime.of(9, 0))
        // Snoozed at 08:00, restarted at 08:30, or switched on again at 10:15.
        assertEquals(nine, ReminderSchedule.snoozeTrigger(nine.minusMinutes(30), nine))
        assertEquals(nine, ReminderSchedule.snoozeTrigger(nine.plusMinutes(75), nine))
        assertNull(ReminderSchedule.snoozeTrigger(nine.plusHours(2), nine))
        assertNull(ReminderSchedule.snoozeTrigger(nine, null))
    }

    // ---- what the preview is of ----------------------------------------------------

    @Test
    fun `the next card is tomorrow's once today is answered`() {
        val nine = LocalTime.of(21, 0)
        val noon = LocalDateTime.of(today, LocalTime.of(12, 0))
        assertEquals(today, ReminderSchedule.nextCardDay(noon, nine, answeredToday = false))
        assertEquals(today.plusDays(1), ReminderSchedule.nextCardDay(noon, nine, answeredToday = true))
        // Past this morning's already, answered or not.
        assertEquals(today.plusDays(1), ReminderSchedule.nextCardDay(noon, eight, answeredToday = false))
        assertEquals(today.plusDays(1), ReminderSchedule.nextCardDay(noon, eight, answeredToday = true))
    }

    /** Section 9: a 21:00 reminder is not a morning weigh-in. */
    @Test
    fun `the title follows the reminder's own time`() {
        assertEquals("Morning weigh-in", Reminder.title(LocalTime.of(0, 0)))
        assertEquals("Morning weigh-in", Reminder.title(LocalTime.of(11, 59)))
        assertEquals("Afternoon weigh-in", Reminder.title(LocalTime.of(12, 0)))
        assertEquals("Afternoon weigh-in", Reminder.title(LocalTime.of(17, 59)))
        assertEquals("Evening weigh-in", Reminder.title(LocalTime.of(18, 0)))
        assertEquals("Evening weigh-in", Reminder.title(LocalTime.of(23, 59)))
    }
}
