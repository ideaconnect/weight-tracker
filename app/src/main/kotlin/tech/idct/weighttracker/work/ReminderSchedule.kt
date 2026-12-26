package tech.idct.weighttracker.work

import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * When the daily reminder should next fire — pure, so it can be pinned in a JVM
 * test. Section 9: one notification a day at the user's time.
 *
 * The decision needs two facts besides the clock, because the clock alone
 * dropped reminders: an inexact alarm that Android was still holding at 08:20
 * was moved to tomorrow by whatever started the process next, and a phone that
 * was off at 08:00 never got that day's reminder at all.
 *
 * - armedAt is the trigger the alarm was last set for.
 * - deliveredAt is the last trigger that reached the receiver. The trigger and not the
 *   day it arrived on: Android may hold a 23:30 alarm until 00:20, and by then the day
 *   is another one.
 *
 * If the most recently due occurrence was armed and never delivered, and the time
 * is still within the grace of it, the answer is that occurrence again — in the
 * past, which makes AlarmManager fire it at once. Otherwise the next one. "Most
 * recently due" is yesterday's when the time has not come round yet today, so a
 * 23:30 reminder missed by an hour is still delivered at 00:30.
 */
object ReminderSchedule {

    val defaultGrace: Duration = Duration.ofHours(2)

    fun nextTrigger(
        now: LocalDateTime,
        time: LocalTime,
        armedAt: LocalDateTime? = null,
        deliveredAt: LocalDateTime? = null,
        grace: Duration = defaultGrace,
    ): LocalDateTime {
        val todayAt = LocalDateTime.of(now.toLocalDate(), time)
        val lastDue = if (now.isBefore(todayAt)) todayAt.minusDays(1) else todayAt
        val missed = armedAt == lastDue && deliveredAt != lastDue && now.isBefore(lastDue.plus(grace))
        if (missed) return lastDue
        val next = if (now.isBefore(todayAt)) todayAt else todayAt.plusDays(1)
        // Delivered already and still ahead: the clock was put back a little since. Put back
        // by a day, it is a morning that nobody has been reminded on yet.
        val again = next == deliveredAt && next.isBefore(now.plus(grace))
        return if (again) next.plusDays(1) else next
    }

    /**
     * Which trigger an alarm reaching the receiver at [now] was for: the one it was armed at.
     * Null where that is still to come, because then something else sent the broadcast, or
     * the alarm was moved on while this one was on its way.
     */
    fun delivered(now: LocalDateTime, armedAt: LocalDateTime?): LocalDateTime? =
        armedAt?.takeIf { !it.isAfter(now) }

    /**
     * When a snoozed card is due again. Android drops every alarm on a restart, so this is
     * asked each time the alarms are put in order. One whose hour ended while the phone was
     * off still comes, within the same [grace] as the daily one; after that the morning it
     * was about is over.
     */
    fun snoozeTrigger(
        now: LocalDateTime,
        snoozedUntil: LocalDateTime?,
        grace: Duration = defaultGrace,
    ): LocalDateTime? = snoozedUntil?.takeIf { now.isBefore(it.plus(grace)) }

    /** The day of the next reminder that will really come: none comes on a day already answered. */
    fun nextCardDay(now: LocalDateTime, time: LocalTime, answeredToday: Boolean): LocalDate {
        val next = nextTrigger(now, time).toLocalDate()
        return if (answeredToday && next == now.toLocalDate()) next.plusDays(1) else next
    }
}
